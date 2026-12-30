package dev.finall.hyperremind.calendar

import android.Manifest
import android.app.job.JobInfo
import android.app.job.JobScheduler
import android.content.ComponentName
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.provider.CalendarContract
import android.util.Log
import androidx.core.content.ContextCompat
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import dev.finall.hyperremind.data.ReminderRepository
import dev.finall.hyperremind.data.SettingsStore
import dev.finall.hyperremind.model.BridgeStatus
import dev.finall.hyperremind.model.CalendarAccountInfo
import dev.finall.hyperremind.model.CalendarBridgeRecord
import dev.finall.hyperremind.model.CalendarReminderSpec
import dev.finall.hyperremind.model.ReminderItem
import dev.finall.hyperremind.model.ReminderSource
import dev.finall.hyperremind.scheduler.ReminderEngine
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class CalendarScanResult(
    val scannedEvents: Int,
    val importedCount: Int,
    val skippedCount: Int,
    val error: String? = null,
)

class CalendarBridgeManager(
    private val context: Context,
    private val repository: ReminderRepository,
    private val settingsStore: SettingsStore,
    private val engine: ReminderEngine,
) {
    private val lock = Any()
    private val bgExecutor = Executors.newSingleThreadExecutor()
    private var foregroundObserver: ContentObserver? = null

    private val _lastScanSummary = MutableStateFlow("尚未扫描")
    val lastScanSummary: StateFlow<String> = _lastScanSummary.asStateFlow()

    fun hasCalendarPermissions(): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CALENDAR) ==
            PackageManager.PERMISSION_GRANTED &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_CALENDAR) ==
            PackageManager.PERMISSION_GRANTED

    fun ensureWatchersRegistered(forceReschedule: Boolean = false) {
        val settings = settingsStore.current
        val js = context.getSystemService(JobScheduler::class.java)
        if (!settings.calendarBridgeEnabled || !hasCalendarPermissions()) {
            js.cancel(JOB_ID_CALENDAR_WATCH)
            WorkManager.getInstance(context).cancelUniqueWork(WORK_NAME_FALLBACK)
            return
        }

        if (!forceReschedule && js.getPendingJob(JOB_ID_CALENDAR_WATCH) != null) {
            return
        }

        // 1. Primary zero-FGS watcher: JobScheduler TriggerContentUri (500ms-1500ms debounce)
        // Include root CalendarContract.CONTENT_URI because CalendarProvider2 often notifies the authority root.
        val jobInfo = JobInfo.Builder(
            JOB_ID_CALENDAR_WATCH,
            ComponentName(context, CalendarBridgeJobService::class.java),
        )
            .addTriggerContentUri(
                JobInfo.TriggerContentUri(
                    CalendarContract.CONTENT_URI,
                    JobInfo.TriggerContentUri.FLAG_NOTIFY_FOR_DESCENDANTS,
                ),
            )
            .addTriggerContentUri(
                JobInfo.TriggerContentUri(
                    CalendarContract.Events.CONTENT_URI,
                    JobInfo.TriggerContentUri.FLAG_NOTIFY_FOR_DESCENDANTS,
                ),
            )
            .addTriggerContentUri(
                JobInfo.TriggerContentUri(
                    CalendarContract.Reminders.CONTENT_URI,
                    JobInfo.TriggerContentUri.FLAG_NOTIFY_FOR_DESCENDANTS,
                ),
            )
            .setTriggerContentUpdateDelay(900L)
            .setTriggerContentMaxDelay(1800L)
            .build()

        val result = js.schedule(jobInfo)
        Log.i(TAG, "Scheduled CalendarBridgeJobService TriggerContentUri -> result=$result")

        // 2. Low-frequency WorkManager reconciliation safety net
        val work = PeriodicWorkRequestBuilder<CalendarSyncWorker>(6, TimeUnit.HOURS).build()
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(
            WORK_NAME_FALLBACK,
            ExistingPeriodicWorkPolicy.KEEP,
            work,
        )
    }

    /** Instant in-memory ContentObserver only while Activity is visible in foreground (zero FGS). */
    fun registerForegroundObserver() {
        if (!hasCalendarPermissions() || foregroundObserver != null) return
        val handler = Handler(Looper.getMainLooper())
        val observer = object : ContentObserver(handler) {
            override fun onChange(selfChange: Boolean) {
                bgExecutor.execute { scanAndImportNow() }
            }
        }
        runCatching {
            context.contentResolver.registerContentObserver(CalendarContract.CONTENT_URI, true, observer)
            foregroundObserver = observer
        }
    }

    fun unregisterForegroundObserver() {
        val obs = foregroundObserver ?: return
        runCatching { context.contentResolver.unregisterContentObserver(obs) }
        foregroundObserver = null
    }

    fun queryWritableCalendars(): List<CalendarAccountInfo> {
        if (!hasCalendarPermissions()) return emptyList()
        val projection = arrayOf(
            CalendarContract.Calendars._ID,
            CalendarContract.Calendars.CALENDAR_DISPLAY_NAME,
            CalendarContract.Calendars.ACCOUNT_NAME,
            CalendarContract.Calendars.ACCOUNT_TYPE,
            CalendarContract.Calendars.CALENDAR_COLOR,
            CalendarContract.Calendars.CALENDAR_ACCESS_LEVEL,
        )
        val out = mutableListOf<CalendarAccountInfo>()
        runCatching {
            context.contentResolver.query(
                CalendarContract.Calendars.CONTENT_URI,
                projection,
                "${CalendarContract.Calendars.DELETED} = 0 AND ${CalendarContract.Calendars.CALENDAR_ACCESS_LEVEL} >= ?",
                arrayOf(CalendarContract.Calendars.CAL_ACCESS_CONTRIBUTOR.toString()),
                "${CalendarContract.Calendars._ID} ASC",
            )?.use { c ->
                while (c.moveToNext()) {
                    val rawName = c.getString(1).orEmpty()
                    val accName = c.getString(2).orEmpty()
                    val accType = c.getString(3).orEmpty()
                    val label = when {
                        rawName == "calendar_displayname_local" || accType == "LOCAL" -> "本地日历"
                        rawName.isNotBlank() -> rawName
                        accName.isNotBlank() -> accName
                        else -> "日历 #${c.getLong(0)}"
                    }
                    out.add(
                        CalendarAccountInfo(
                            id = c.getLong(0),
                            displayName = label,
                            accountName = accName,
                            accountType = accType,
                            color = c.getInt(4),
                        ),
                    )
                }
            }
        }.onFailure { Log.w(TAG, "queryWritableCalendars failed", it) }
        return out
    }

    fun scanAndImportNow(): CalendarScanResult = synchronized(lock) {
        val settings = settingsStore.current
        if (!settings.calendarBridgeEnabled) {
            return CalendarScanResult(0, 0, 0)
        }
        if (!hasCalendarPermissions()) {
            _lastScanSummary.value = "缺少日历读写权限"
            return CalendarScanResult(0, 0, 0, error = "缺少日历权限")
        }

        val nowMs = System.currentTimeMillis()
        val windowStart = nowMs - 5L * 60_000L
        val windowEnd = nowMs + 60L * 24L * 60L * 60L * 1000L

        val calendarMap = queryWritableCalendars().associateBy { it.id }
        val candidates = queryCandidateEvents(calendarMap, windowStart, windowEnd, nowMs)

        var imported = 0
        var skipped = 0

        for (rawCandidate in candidates) {
            val existing = repository.getBridgeRecord(rawCandidate.eventId)
            // If an external app inserts multi-tier reminders sequentially across two scans within 15s,
            // merge the newly inserted reminders with the previously captured ones so 2-tier countdown isn't lost.
            val raw = if (
                existing != null &&
                existing.status == BridgeStatus.IMPORTED &&
                (nowMs - existing.handledAt) in 0L..15_000L &&
                existing.originalReminders.isNotEmpty()
            ) {
                val merged = (existing.originalReminders + rawCandidate.reminders)
                    .distinctBy { it.minutes to it.method }
                rawCandidate.copy(reminders = merged)
            } else {
                rawCandidate
            }

            val classified = CalendarEventClassifier.classify(raw, settings, nowMs)
            if (classified == null) {
                skipped++
                continue
            }

            if (existing != null) {
                if (existing.status == BridgeStatus.IGNORED || existing.status == BridgeStatus.REVERTED) {
                    if (existing.eventSignature == classified.signature) {
                        skipped++
                        continue
                    }
                }
                if (existing.status == BridgeStatus.IMPORTED && existing.eventSignature == classified.signature) {
                    // Already imported; make sure reminders stay disabled in case a sync re-added them
                    disableCalendarReminders(raw.eventId)
                    skipped++
                    continue
                }
            }

            val noteText = buildString {
                if (raw.location.isNotBlank()) append("地点：${raw.location.trim()}")
                if (raw.description.isNotBlank()) {
                    if (isNotEmpty()) append('\n')
                    append(raw.description.trim().take(200))
                }
            }

            val reuseReminderId = existing?.importedReminderId?.takeIf { repository.getById(it) != null } ?: 0L
            val reminder = engine.saveReminder(
                ReminderItem(
                    id = reuseReminderId,
                    title = raw.title.ifBlank { "日历提醒" },
                    note = noteText,
                    dueAt = classified.dueAt,
                    countdownLeadMinutes = classified.countdownLeadMinutes,
                    repeatRule = classified.repeatRule,
                    repeatRrule = classified.repeatRrule,
                    source = ReminderSource.CALENDAR,
                    sourceCalendarEventId = raw.eventId,
                    sourceCalendarHadAlarm = classified.hadAlarm,
                    sourceCalendarName = raw.calendarName,
                ),
            )

            // Disable original calendar reminders (also clears Events.hasAlarm=0 and silences Xiaomi alarm klaxon)
            val deletedRows = disableCalendarReminders(raw.eventId)
            Log.i(
                TAG,
                "Bridged calendar eventId=${raw.eventId} title='${raw.title}' hadAlarm=${classified.hadAlarm} " +
                    "countdown=${classified.countdownLeadMinutes}m repeat=${classified.repeatRule} " +
                    "rrule='${classified.repeatRrule}' deletedReminders=$deletedRows -> reminderId=${reminder.id}",
            )

            repository.upsertBridgeRecord(
                CalendarBridgeRecord(
                    calendarEventId = raw.eventId,
                    calendarId = raw.calendarId,
                    calendarName = raw.calendarName,
                    eventTitle = raw.title.ifBlank { "日历提醒" },
                    eventDtStart = classified.displayStartAt,
                    eventSpanMinutes = classified.eventSpanMinutes,
                    eventSignature = classified.signature,
                    importedReminderId = reminder.id,
                    originalReminders = raw.reminders,
                    hadAlarm = classified.hadAlarm,
                    detectedCountdownMinutes = classified.countdownLeadMinutes,
                    repeatRule = classified.repeatRule,
                    repeatRrule = classified.repeatRrule,
                    status = BridgeStatus.IMPORTED,
                    handledAt = nowMs,
                ),
            )
            imported++
        }

        val summary = if (imported > 0) {
            "新接管 $imported 条日历提醒（共扫描 ${candidates.size} 条）"
        } else {
            "已扫描 ${candidates.size} 条带提醒日程，暂无新增"
        }
        _lastScanSummary.value = summary
        Log.i(TAG, summary)
        CalendarScanResult(candidates.size, imported, skipped)
    }

    /** Restores the original reminders back into Android CalendarProvider and cancels the bridged reminder. */
    fun revertBridgeRecord(calendarEventId: Long): Boolean = synchronized(lock) {
        val rec = repository.getBridgeRecord(calendarEventId) ?: return false
        if (!hasCalendarPermissions()) return false

        rec.importedReminderId?.let { engine.deleteReminder(it) }

        val cr = context.contentResolver
        var restored = 0
        for (spec in rec.originalReminders) {
            val cv = ContentValues().apply {
                put(CalendarContract.Reminders.EVENT_ID, calendarEventId)
                put(CalendarContract.Reminders.MINUTES, spec.minutes)
                put(CalendarContract.Reminders.METHOD, spec.method)
            }
            if (cr.insert(CalendarContract.Reminders.CONTENT_URI, cv) != null) {
                restored++
            }
        }
        repository.upsertBridgeRecord(
            rec.copy(
                importedReminderId = null,
                status = BridgeStatus.REVERTED,
                handledAt = System.currentTimeMillis(),
            ),
        )
        Log.i(TAG, "Reverted calendar eventId=$calendarEventId restoredReminders=$restored")
        restored > 0
    }

    fun ignoreBridgeRecord(calendarEventId: Long): Unit = synchronized(lock) {
        val rec = repository.getBridgeRecord(calendarEventId) ?: return
        repository.upsertBridgeRecord(
            rec.copy(
                status = BridgeStatus.IGNORED,
                handledAt = System.currentTimeMillis(),
            ),
        )
    }

    private fun disableCalendarReminders(eventId: Long): Int = runCatching {
        context.contentResolver.delete(
            CalendarContract.Reminders.CONTENT_URI,
            "${CalendarContract.Reminders.EVENT_ID} = ?",
            arrayOf(eventId.toString()),
        )
    }.onFailure {
        Log.e(TAG, "Failed to delete reminders for eventId=$eventId", it)
    }.getOrDefault(0)

    private fun queryCandidateEvents(
        calendarMap: Map<Long, CalendarAccountInfo>,
        windowStart: Long,
        windowEnd: Long,
        nowMs: Long,
    ): List<RawCalendarEvent> {
        val cr = context.contentResolver
        val eventProjection = arrayOf(
            CalendarContract.Events._ID,
            CalendarContract.Events.CALENDAR_ID,
            CalendarContract.Events.TITLE,
            CalendarContract.Events.DESCRIPTION,
            CalendarContract.Events.EVENT_LOCATION,
            CalendarContract.Events.DTSTART,
            CalendarContract.Events.DTEND,
            CalendarContract.Events.DURATION,
            CalendarContract.Events.ALL_DAY,
            CalendarContract.Events.RRULE,
            CalendarContract.Events.RDATE,
            CalendarContract.Events.HAS_ALARM,
        )
        val selection = "${CalendarContract.Events.DELETED} = 0 AND ${CalendarContract.Events.HAS_ALARM} = 1 " +
            "AND (${CalendarContract.Events.DTSTART} >= ? " +
            "OR (${CalendarContract.Events.RRULE} IS NOT NULL AND ${CalendarContract.Events.RRULE} != '') " +
            "OR (${CalendarContract.Events.RDATE} IS NOT NULL AND ${CalendarContract.Events.RDATE} != ''))"
        // Include 24h slack in SQL window so all-day events stored as UTC midnight for today are never missed.
        val selectionArgs = arrayOf((windowStart - 24L * 3600_000L).toString())

        data class EventRow(
            val id: Long,
            val calendarId: Long,
            val title: String,
            val desc: String,
            val loc: String,
            val dtStart: Long,
            val dtEnd: Long?,
            val duration: String?,
            val allDay: Boolean,
            val rrule: String?,
            val rdate: String?,
        )

        val rows = mutableListOf<EventRow>()
        runCatching {
            cr.query(
                CalendarContract.Events.CONTENT_URI,
                eventProjection,
                selection,
                selectionArgs,
                "${CalendarContract.Events.DTSTART} ASC",
            )?.use { c ->
                while (c.moveToNext()) {
                    val dtEnd = if (c.isNull(6)) null else c.getLong(6)
                    val dtStart = c.getLong(5)
                    val rrule = c.getString(9)
                    val rdate = c.getString(10)
                    // Skip far-future non-recurring events beyond 60 days
                    if (rrule.isNullOrBlank() && rdate.isNullOrBlank() && dtStart > windowEnd) continue
                    rows.add(
                        EventRow(
                            id = c.getLong(0),
                            calendarId = c.getLong(1),
                            title = c.getString(2).orEmpty(),
                            desc = c.getString(3).orEmpty(),
                            loc = c.getString(4).orEmpty(),
                            dtStart = dtStart,
                            dtEnd = dtEnd,
                            duration = c.getString(7),
                            allDay = c.getInt(8) != 0,
                            rrule = rrule,
                            rdate = rdate,
                        ),
                    )
                }
            }
        }.onFailure { Log.e(TAG, "queryCandidateEvents failed", it) }

        if (rows.isEmpty()) return emptyList()

        val eventIds = rows.map { it.id }
        val remindersByEvent = queryRemindersForEvents(eventIds)
        val agendaInfoByEvent = queryXiaomiAgendaInfoForEvents(eventIds)

        val todayUtcStart = Instant.ofEpochMilli(nowMs)
            .atZone(ZoneId.systemDefault())
            .toLocalDate()
            .atStartOfDay(ZoneOffset.UTC)
            .toInstant()
            .toEpochMilli()

        return rows.mapNotNull { row ->
            val reminders = remindersByEvent[row.id].orEmpty()
            if (reminders.isEmpty()) return@mapNotNull null

            val minStart = if (row.allDay) todayUtcStart else nowMs - 5L * 60_000L
            val isRecurring = !row.rrule.isNullOrBlank() || !row.rdate.isNullOrBlank()
            val nextStart = if (isRecurring && row.dtStart < minStart) {
                findNextRecurringInstanceStart(row.id, minStart, minStart + 370L * 86400_000L)
                    ?: return@mapNotNull null
            } else {
                row.dtStart
            }

            RawCalendarEvent(
                eventId = row.id,
                calendarId = row.calendarId,
                calendarName = calendarMap[row.calendarId]?.displayName ?: "系统日历",
                title = row.title,
                description = row.desc,
                location = row.loc,
                dtStart = row.dtStart,
                dtEnd = row.dtEnd,
                duration = row.duration,
                allDay = row.allDay,
                rrule = row.rrule,
                nextOccurrenceStart = nextStart,
                reminders = reminders,
                agendaInfoJson = agendaInfoByEvent[row.id],
            )
        }
    }

    private fun queryRemindersForEvents(eventIds: List<Long>): Map<Long, List<CalendarReminderSpec>> {
        val result = mutableMapOf<Long, MutableList<CalendarReminderSpec>>()
        for (chunk in eventIds.chunked(200)) {
            val placeholders = chunk.joinToString(",") { "?" }
            val args = chunk.map { it.toString() }.toTypedArray()
            runCatching {
                context.contentResolver.query(
                    CalendarContract.Reminders.CONTENT_URI,
                    arrayOf(
                        CalendarContract.Reminders.EVENT_ID,
                        CalendarContract.Reminders.MINUTES,
                        CalendarContract.Reminders.METHOD,
                    ),
                    "${CalendarContract.Reminders.EVENT_ID} IN ($placeholders)",
                    args,
                    null,
                )?.use { c ->
                    while (c.moveToNext()) {
                        val eventId = c.getLong(0)
                        val minutes = c.getInt(1)
                        val method = c.getInt(2)
                        result.getOrPut(eventId) { mutableListOf() }
                            .add(CalendarReminderSpec(minutes = minutes, method = method))
                    }
                }
            }.onFailure { Log.w(TAG, "queryRemindersForEvents failed", it) }
        }
        return result
    }

    private fun queryXiaomiAgendaInfoForEvents(eventIds: List<Long>): Map<Long, String> {
        val result = mutableMapOf<Long, String>()
        for (chunk in eventIds.chunked(200)) {
            val placeholders = chunk.joinToString(",") { "?" }
            val args = (chunk.map { it.toString() } + "agenda_info").toTypedArray()
            runCatching {
                context.contentResolver.query(
                    CalendarContract.ExtendedProperties.CONTENT_URI,
                    arrayOf(
                        CalendarContract.ExtendedProperties.EVENT_ID,
                        CalendarContract.ExtendedProperties.VALUE,
                    ),
                    "${CalendarContract.ExtendedProperties.EVENT_ID} IN ($placeholders) AND ${CalendarContract.ExtendedProperties.NAME} = ?",
                    args,
                    null,
                )?.use { c ->
                    while (c.moveToNext()) {
                        val value = c.getString(1)
                        if (!value.isNullOrBlank()) {
                            result[c.getLong(0)] = value
                        }
                    }
                }
            }.onFailure { Log.w(TAG, "queryXiaomiAgendaInfoForEvents failed", it) }
        }
        return result
    }

    private fun findNextRecurringInstanceStart(eventId: Long, rangeStart: Long, rangeEnd: Long): Long? {
        return runCatching {
            val uri = CalendarContract.Instances.CONTENT_URI.buildUpon().apply {
                android.content.ContentUris.appendId(this, rangeStart)
                android.content.ContentUris.appendId(this, rangeEnd)
            }.build()
            context.contentResolver.query(
                uri,
                arrayOf(CalendarContract.Instances.BEGIN),
                "${CalendarContract.Instances.EVENT_ID} = ? AND ${CalendarContract.Instances.BEGIN} >= ?",
                arrayOf(eventId.toString(), rangeStart.toString()),
                "${CalendarContract.Instances.BEGIN} ASC",
            )?.use { c ->
                if (c.moveToFirst()) c.getLong(0) else null
            }
        }.getOrNull()
    }

    companion object {
        private const val TAG = "CalendarBridgeManager"
        const val JOB_ID_CALENDAR_WATCH = 41201
        private const val WORK_NAME_FALLBACK = "calendar_bridge_periodic_reconcile"
    }
}
