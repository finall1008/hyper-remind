package dev.finall.hyperremind.data

import android.content.ContentValues
import android.database.Cursor
import dev.finall.hyperremind.model.BridgeStatus
import dev.finall.hyperremind.model.CalendarBridgeRecord
import dev.finall.hyperremind.model.CalendarReminderSpec
import dev.finall.hyperremind.model.ReminderItem
import dev.finall.hyperremind.model.ReminderSource
import dev.finall.hyperremind.model.ReminderState
import dev.finall.hyperremind.model.RepeatRule
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

class ReminderRepository(private val dbHelper: ReminderDatabase) {

    private val lock = Any()
    private val json = Json { ignoreUnknownKeys = true }

    private val _remindersFlow = MutableStateFlow<List<ReminderItem>>(emptyList())
    val remindersFlow: StateFlow<List<ReminderItem>> = _remindersFlow.asStateFlow()

    private val _bridgeLogFlow = MutableStateFlow<List<CalendarBridgeRecord>>(emptyList())
    val bridgeLogFlow: StateFlow<List<CalendarBridgeRecord>> = _bridgeLogFlow.asStateFlow()

    init {
        refreshFlows()
    }

    fun refreshFlows() {
        synchronized(lock) {
            _remindersFlow.value = queryAllRemindersLocked()
            _bridgeLogFlow.value = queryAllBridgeRecordsLocked()
        }
    }

    fun getAllReminders(): List<ReminderItem> = synchronized(lock) { queryAllRemindersLocked() }

    fun getActiveReminders(): List<ReminderItem> = synchronized(lock) {
        queryRemindersLocked(
            selection = "state IN ('SCHEDULED', 'COUNTING_DOWN', 'DUE_ON_ISLAND')",
            selectionArgs = null,
            orderBy = "COALESCE(snooze_until, due_at) ASC, id ASC",
        )
    }

    fun getById(id: Long): ReminderItem? = synchronized(lock) {
        queryRemindersLocked("id = ?", arrayOf(id.toString()), null).firstOrNull()
    }

    fun insertReminder(item: ReminderItem): ReminderItem = synchronized(lock) {
        val db = dbHelper.writableDatabase
        val now = System.currentTimeMillis()
        val withTimes = item.copy(
            createdAt = if (item.createdAt > 0L) item.createdAt else now,
            updatedAt = now,
        )
        val id = db.insertOrThrow("reminders", null, toContentValues(withTimes, includeId = false))
        val saved = withTimes.copy(id = id)
        _remindersFlow.value = queryAllRemindersLocked()
        saved
    }

    fun updateReminder(item: ReminderItem): ReminderItem = synchronized(lock) {
        val db = dbHelper.writableDatabase
        val updated = item.copy(updatedAt = System.currentTimeMillis())
        db.update(
            "reminders",
            toContentValues(updated, includeId = false),
            "id = ?",
            arrayOf(updated.id.toString()),
        )
        _remindersFlow.value = queryAllRemindersLocked()
        updated
    }

    fun deleteReminder(id: Long) = synchronized(lock) {
        val db = dbHelper.writableDatabase
        db.delete("reminders", "id = ?", arrayOf(id.toString()))
        _remindersFlow.value = queryAllRemindersLocked()
    }

    fun clearCompleted() = synchronized(lock) {
        val db = dbHelper.writableDatabase
        db.delete("reminders", "state IN ('COMPLETED', 'CANCELLED')", null)
        _remindersFlow.value = queryAllRemindersLocked()
    }

    fun getBridgeRecord(calendarEventId: Long): CalendarBridgeRecord? = synchronized(lock) {
        val db = dbHelper.readableDatabase
        db.query(
            "calendar_bridge_log",
            null,
            "calendar_event_id = ?",
            arrayOf(calendarEventId.toString()),
            null,
            null,
            null,
        ).use { cursor ->
            if (cursor.moveToFirst()) readBridgeRecord(cursor) else null
        }
    }

    fun upsertBridgeRecord(record: CalendarBridgeRecord) = synchronized(lock) {
        val db = dbHelper.writableDatabase
        val cv = ContentValues().apply {
            put("calendar_event_id", record.calendarEventId)
            put("calendar_id", record.calendarId)
            put("calendar_name", record.calendarName)
            put("event_title", record.eventTitle)
            put("event_dtstart", record.eventDtStart)
            put("event_span_minutes", record.eventSpanMinutes)
            put("event_signature", record.eventSignature)
            if (record.importedReminderId != null) {
                put("imported_reminder_id", record.importedReminderId)
            } else {
                putNull("imported_reminder_id")
            }
            put("original_reminders_json", json.encodeToString(record.originalReminders))
            put("had_alarm", if (record.hadAlarm) 1 else 0)
            put("detected_countdown_minutes", record.detectedCountdownMinutes)
            put("repeat_rule", record.repeatRule.name)
            put("repeat_rrule", record.repeatRrule)
            put("status", record.status.name)
            put("handled_at", record.handledAt)
        }
        db.insertWithOnConflict(
            "calendar_bridge_log",
            null,
            cv,
            android.database.sqlite.SQLiteDatabase.CONFLICT_REPLACE,
        )
        _bridgeLogFlow.value = queryAllBridgeRecordsLocked()
    }

    fun getAllBridgeRecords(): List<CalendarBridgeRecord> = synchronized(lock) {
        queryAllBridgeRecordsLocked()
    }

    private fun queryAllRemindersLocked(): List<ReminderItem> =
        queryRemindersLocked(null, null, "COALESCE(snooze_until, due_at) ASC, id DESC")

    private fun queryRemindersLocked(
        selection: String?,
        selectionArgs: Array<String>?,
        orderBy: String?,
    ): List<ReminderItem> {
        val db = dbHelper.readableDatabase
        val out = mutableListOf<ReminderItem>()
        db.query("reminders", null, selection, selectionArgs, null, null, orderBy).use { c ->
            while (c.moveToNext()) {
                out.add(readReminder(c))
            }
        }
        return out
    }

    private fun queryAllBridgeRecordsLocked(): List<CalendarBridgeRecord> {
        val db = dbHelper.readableDatabase
        val out = mutableListOf<CalendarBridgeRecord>()
        db.query("calendar_bridge_log", null, null, null, null, null, "handled_at DESC").use { c ->
            while (c.moveToNext()) {
                out.add(readBridgeRecord(c))
            }
        }
        return out
    }

    private fun toContentValues(item: ReminderItem, includeId: Boolean): ContentValues = ContentValues().apply {
        if (includeId) put("id", item.id)
        put("title", item.title)
        put("short_title", item.shortTitle)
        put("note", item.note)
        put("due_at", item.dueAt)
        if (item.snoozeUntil != null) put("snooze_until", item.snoozeUntil) else putNull("snooze_until")
        put("countdown_lead_minutes", item.countdownLeadMinutes)
        put("countdown_dismissed", if (item.countdownDismissedForCycle) 1 else 0)
        put("repeat_rule", item.repeatRule.name)
        put("repeat_rrule", item.repeatRrule)
        put("state", item.state.name)
        put("source", item.source.name)
        if (item.sourceCalendarEventId != null) {
            put("source_calendar_event_id", item.sourceCalendarEventId)
        } else {
            putNull("source_calendar_event_id")
        }
        put("source_calendar_had_alarm", if (item.sourceCalendarHadAlarm) 1 else 0)
        put("source_calendar_name", item.sourceCalendarName)
        put("last_notified_at", item.lastNotifiedAt)
        put("created_at", item.createdAt)
        put("updated_at", item.updatedAt)
        if (item.completedAt != null) put("completed_at", item.completedAt) else putNull("completed_at")
    }

    private fun readReminder(c: Cursor): ReminderItem {
        val snoozeIdx = c.getColumnIndexOrThrow("snooze_until")
        val calEvtIdx = c.getColumnIndexOrThrow("source_calendar_event_id")
        val completedIdx = c.getColumnIndexOrThrow("completed_at")
        return ReminderItem(
            id = c.getLong(c.getColumnIndexOrThrow("id")),
            title = c.getString(c.getColumnIndexOrThrow("title")),
            shortTitle = c.getString(c.getColumnIndexOrThrow("short_title")),
            note = c.getString(c.getColumnIndexOrThrow("note")),
            dueAt = c.getLong(c.getColumnIndexOrThrow("due_at")),
            snoozeUntil = if (c.isNull(snoozeIdx)) null else c.getLong(snoozeIdx),
            countdownLeadMinutes = c.getInt(c.getColumnIndexOrThrow("countdown_lead_minutes")),
            countdownDismissedForCycle = c.getInt(c.getColumnIndexOrThrow("countdown_dismissed")) != 0,
            repeatRule = runCatching { RepeatRule.valueOf(c.getString(c.getColumnIndexOrThrow("repeat_rule"))) }
                .getOrDefault(RepeatRule.NONE),
            repeatRrule = c.getColumnIndex("repeat_rrule").let { idx -> if (idx >= 0) c.getString(idx).orEmpty() else "" },
            state = runCatching { ReminderState.valueOf(c.getString(c.getColumnIndexOrThrow("state"))) }
                .getOrDefault(ReminderState.SCHEDULED),
            source = runCatching { ReminderSource.valueOf(c.getString(c.getColumnIndexOrThrow("source"))) }
                .getOrDefault(ReminderSource.MANUAL),
            sourceCalendarEventId = if (c.isNull(calEvtIdx)) null else c.getLong(calEvtIdx),
            sourceCalendarHadAlarm = c.getInt(c.getColumnIndexOrThrow("source_calendar_had_alarm")) != 0,
            sourceCalendarName = c.getString(c.getColumnIndexOrThrow("source_calendar_name")),
            lastNotifiedAt = c.getLong(c.getColumnIndexOrThrow("last_notified_at")),
            createdAt = c.getLong(c.getColumnIndexOrThrow("created_at")),
            updatedAt = c.getLong(c.getColumnIndexOrThrow("updated_at")),
            completedAt = if (c.isNull(completedIdx)) null else c.getLong(completedIdx),
        )
    }

    private fun readBridgeRecord(c: Cursor): CalendarBridgeRecord {
        val remIdx = c.getColumnIndexOrThrow("imported_reminder_id")
        val rawJson = c.getString(c.getColumnIndexOrThrow("original_reminders_json"))
        val specs = runCatching { json.decodeFromString<List<CalendarReminderSpec>>(rawJson) }
            .getOrDefault(emptyList())
        return CalendarBridgeRecord(
            calendarEventId = c.getLong(c.getColumnIndexOrThrow("calendar_event_id")),
            calendarId = c.getLong(c.getColumnIndexOrThrow("calendar_id")),
            calendarName = c.getString(c.getColumnIndexOrThrow("calendar_name")),
            eventTitle = c.getString(c.getColumnIndexOrThrow("event_title")),
            eventDtStart = c.getLong(c.getColumnIndexOrThrow("event_dtstart")),
            eventSpanMinutes = c.getInt(c.getColumnIndexOrThrow("event_span_minutes")),
            eventSignature = c.getString(c.getColumnIndexOrThrow("event_signature")),
            importedReminderId = if (c.isNull(remIdx)) null else c.getLong(remIdx),
            originalReminders = specs,
            hadAlarm = c.getInt(c.getColumnIndexOrThrow("had_alarm")) != 0,
            detectedCountdownMinutes = c.getInt(c.getColumnIndexOrThrow("detected_countdown_minutes")),
            repeatRule = c.getColumnIndex("repeat_rule").let { idx ->
                if (idx >= 0) {
                    runCatching { RepeatRule.valueOf(c.getString(idx)) }.getOrDefault(RepeatRule.NONE)
                } else {
                    RepeatRule.NONE
                }
            },
            repeatRrule = c.getColumnIndex("repeat_rrule").let { idx -> if (idx >= 0) c.getString(idx).orEmpty() else "" },
            status = runCatching { BridgeStatus.valueOf(c.getString(c.getColumnIndexOrThrow("status"))) }
                .getOrDefault(BridgeStatus.IMPORTED),
            handledAt = c.getLong(c.getColumnIndexOrThrow("handled_at")),
        )
    }
}
