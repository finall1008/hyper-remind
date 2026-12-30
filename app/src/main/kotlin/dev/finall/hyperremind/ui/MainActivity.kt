package dev.finall.hyperremind.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.aritxonly.teak.common.material.LocalTeakBackdrop
import com.aritxonly.teak.common.material.TeakGlassIconButton
import com.aritxonly.teak.common.navigation.TeakFloatingTabBarDefaults
import dev.finall.hyperremind.HyperRemindApp
import dev.finall.hyperremind.model.CalendarAccountInfo
import dev.finall.hyperremind.model.ReminderItem
import dev.finall.hyperremind.ui.screens.CalendarBridgeScreen
import dev.finall.hyperremind.ui.screens.HomeScreen
import dev.finall.hyperremind.ui.screens.ReminderEditorSheet
import dev.finall.hyperremind.ui.screens.SettingsScreen
import dev.finall.hyperremind.util.PermissionAudit
import dev.finall.hyperremind.util.PermissionHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.blur.rememberLayerBackdrop
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.extended.Add
import top.yukonga.miuix.kmp.theme.MiuixTheme

private sealed interface SubRoute {
    data object Settings : SubRoute
    data object CalendarBridge : SubRoute
}

class MainActivity : ComponentActivity() {

    private val auditState = mutableStateOf<PermissionAudit?>(null)
    private val calendarsState = mutableStateOf<List<CalendarAccountInfo>>(emptyList())
    private val requestedReminderId = mutableStateOf<Long?>(null)

    private val notifPermLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) {
        refreshSystemState()
    }

    private val calendarPermLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) {
        refreshSystemState()
        val app = HyperRemindApp.from(this)
        if (app.calendarBridge.hasCalendarPermissions()) {
            app.calendarBridge.ensureWatchersRegistered(forceReschedule = true)
            app.calendarBridge.registerForegroundObserver()
            Thread { app.calendarBridge.scanAndImportNow() }.start()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        extractIntentReminderId(intent)
        requestNotificationPermissionIfNeeded()

        val app = HyperRemindApp.from(this)
        refreshSystemState()

        setContent {
            val reminders by app.repository.remindersFlow.collectAsState()
            val bridgeRecords by app.repository.bridgeLogFlow.collectAsState()
            val settings by app.settingsStore.settingsFlow.collectAsState()
            val lastScanSummary by app.calendarBridge.lastScanSummary.collectAsState()
            val audit = auditState.value ?: PermissionHelper.audit(this)
            val calendars = calendarsState.value
            val externalReminderId by requestedReminderId
            val scope = rememberCoroutineScope()

            HyperRemindTheme {
                val backStack = remember { mutableStateListOf<SubRoute>() }
                var navForward by remember { mutableStateOf(true) }
                var editorVisible by remember { mutableStateOf(false) }
                var editingItem by remember { mutableStateOf<ReminderItem?>(null) }

                fun push(route: SubRoute) {
                    navForward = true
                    backStack.add(route)
                }

                fun pop() {
                    if (backStack.isNotEmpty()) {
                        navForward = false
                        backStack.removeAt(backStack.lastIndex)
                    }
                }

                LaunchedEffect(externalReminderId, reminders) {
                    val rid = externalReminderId
                    if (rid != null && rid > 0L) {
                        val found = reminders.firstOrNull { it.id == rid }
                        if (found != null) {
                            backStack.clear()
                            editingItem = found
                            editorVisible = true
                        }
                        requestedReminderId.value = null
                    }
                }

                BackHandler(enabled = backStack.isNotEmpty()) {
                    pop()
                }

                val bg = MiuixTheme.colorScheme.background
                val shellBackdrop = rememberLayerBackdrop {
                    drawRect(bg)
                    drawContent()
                }

                fun updateSettings(next: dev.finall.hyperremind.model.AppSettings) {
                    app.settingsStore.replace(next)
                    scope.launch(Dispatchers.IO) {
                        app.calendarBridge.ensureWatchersRegistered()
                        app.engine.reconcileAndSchedule(forceRepostActiveIslands = true)
                    }
                }

                fun runCalendarScan() {
                    scope.launch {
                        val res = withContext(Dispatchers.IO) { app.calendarBridge.scanAndImportNow() }
                        val msg = res.error ?: if (res.importedCount > 0) {
                            "已接管 ${res.importedCount} 条日历提醒"
                        } else {
                            "扫描完成，暂无新的短日程提醒"
                        }
                        Toast.makeText(this@MainActivity, msg, Toast.LENGTH_SHORT).show()
                    }
                }

                Box(modifier = Modifier.fillMaxSize().background(bg)) {
                    Box(modifier = Modifier.fillMaxSize().layerBackdrop(shellBackdrop)) {
                        val currentPage: Any = backStack.lastOrNull() ?: "home"
                        AnimatedContent(
                            targetState = currentPage,
                            transitionSpec = {
                                if (navForward) {
                                    (slideInHorizontally(tween(300)) { it } + fadeIn(tween(200))) togetherWith
                                        (slideOutHorizontally(tween(300)) { -it / 4 } + fadeOut(tween(240)))
                                } else {
                                    (slideInHorizontally(tween(300)) { -it / 4 } + fadeIn(tween(220))) togetherWith
                                        (slideOutHorizontally(tween(300)) { it } + fadeOut(tween(180)))
                                }
                            },
                            label = "remind_nav",
                        ) { target ->
                            when (target) {
                                "home" -> CompositionLocalProvider(LocalTeakBackdrop provides shellBackdrop) {
                                    HomeScreen(
                                        reminders = reminders,
                                        settings = settings,
                                        audit = audit,
                                        onCreateNew = {
                                            editingItem = null
                                            editorVisible = true
                                        },
                                        onEditReminder = { item ->
                                            editingItem = item
                                            editorVisible = true
                                        },
                                        onComplete = { id ->
                                            scope.launch(Dispatchers.IO) { app.engine.completeReminder(id) }
                                        },
                                        onReopen = { id ->
                                            scope.launch(Dispatchers.IO) { app.engine.reopenReminder(id) }
                                        },
                                        onSnooze = { id, minutes ->
                                            scope.launch(Dispatchers.IO) { app.engine.snoozeReminder(id, minutes) }
                                            Toast.makeText(this@MainActivity, "已延后 ${minutes} 分钟", Toast.LENGTH_SHORT).show()
                                        },
                                        onCancelCountdown = { id ->
                                            scope.launch(Dispatchers.IO) { app.engine.cancelCountdownOnly(id) }
                                        },
                                        onDelete = { id ->
                                            scope.launch(Dispatchers.IO) { app.engine.deleteReminder(id) }
                                        },
                                        onClearCompleted = {
                                            scope.launch(Dispatchers.IO) { app.repository.clearCompleted() }
                                        },
                                        onScanCalendar = {
                                            if (!audit.calendarReadWriteGranted) {
                                                requestCalendarPermissions()
                                            } else {
                                                runCalendarScan()
                                            }
                                        },
                                        onOpenSettings = { push(SubRoute.Settings) },
                                    )
                                }

                                SubRoute.Settings -> SettingsScreen(
                                    settings = settings,
                                    audit = audit,
                                    bridgeRecordCount = bridgeRecords.size,
                                    onBack = ::pop,
                                    onOpenCalendarBridge = { push(SubRoute.CalendarBridge) },
                                    onUpdateSettings = ::updateSettings,
                                    onOpenNotificationSettings = {
                                        startActivity(PermissionHelper.notificationSettingsIntent(this@MainActivity))
                                    },
                                    onOpenPromotedSettings = {
                                        startActivity(PermissionHelper.promotedSettingsIntent(this@MainActivity))
                                    },
                                    onOpenExactAlarmSettings = {
                                        startActivity(PermissionHelper.exactAlarmSettingsIntent(this@MainActivity))
                                    },
                                    onRequestCalendarPermission = ::requestCalendarPermissions,
                                    onOpenBatterySettings = {
                                        runCatching {
                                            startActivity(PermissionHelper.batteryOptimizationIntent(this@MainActivity))
                                        }.onFailure {
                                            startActivity(PermissionHelper.appDetailsIntent(this@MainActivity))
                                        }
                                    },
                                    onOpenAutoStartSettings = {
                                        startActivity(PermissionHelper.miuiAutoStartIntent(this@MainActivity))
                                    },
                                    onTestDueIsland = {
                                        scope.launch(Dispatchers.IO) { app.engine.triggerTestDueReminder() }
                                        Toast.makeText(this@MainActivity, "已发送到期提醒上超级岛", Toast.LENGTH_SHORT).show()
                                    },
                                    onTestCountdownIsland = {
                                        scope.launch(Dispatchers.IO) { app.engine.triggerTestCountdownReminder(3) }
                                        Toast.makeText(this@MainActivity, "已发送 3 分钟倒计时上超级岛", Toast.LENGTH_SHORT).show()
                                    },
                                )

                                SubRoute.CalendarBridge -> CalendarBridgeScreen(
                                    records = bridgeRecords,
                                    settings = settings,
                                    calendars = calendars,
                                    hasCalendarPermission = audit.calendarReadWriteGranted,
                                    lastScanSummary = lastScanSummary,
                                    onBack = ::pop,
                                    onUpdateSettings = ::updateSettings,
                                    onRequestCalendarPermission = ::requestCalendarPermissions,
                                    onScanNow = ::runCalendarScan,
                                    onRevert = { eventId ->
                                        scope.launch {
                                            val ok = withContext(Dispatchers.IO) {
                                                app.calendarBridge.revertBridgeRecord(eventId)
                                            }
                                            Toast.makeText(
                                                this@MainActivity,
                                                if (ok) "已还原原日历提醒" else "还原失败，请检查日历权限",
                                                Toast.LENGTH_SHORT,
                                            ).show()
                                        }
                                    },
                                    onIgnore = { eventId ->
                                        scope.launch(Dispatchers.IO) {
                                            app.calendarBridge.ignoreBridgeRecord(eventId)
                                        }
                                    },
                                )
                            }
                        }
                    }

                    CompositionLocalProvider(LocalTeakBackdrop provides shellBackdrop) {
                        FloatingCreateButton(
                            visible = backStack.isEmpty() && !editorVisible,
                            onClick = {
                                editingItem = null
                                editorVisible = true
                            },
                            modifier = Modifier.align(Alignment.BottomEnd),
                        )

                        ReminderEditorSheet(
                            visible = editorVisible,
                            editing = editingItem,
                            settings = settings,
                            onDismiss = { editorVisible = false },
                            onSave = { item ->
                                scope.launch(Dispatchers.IO) { app.engine.saveReminder(item) }
                            },
                            onDelete = { id ->
                                scope.launch(Dispatchers.IO) { app.engine.deleteReminder(id) }
                            },
                        )
                    }
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        HyperRemindApp.from(this).calendarBridge.registerForegroundObserver()
    }

    override fun onResume() {
        super.onResume()
        refreshSystemState()
        val app = HyperRemindApp.from(this)
        Thread {
            app.calendarBridge.ensureWatchersRegistered()
            if (app.calendarBridge.hasCalendarPermissions()) {
                app.calendarBridge.scanAndImportNow()
            }
            app.engine.reconcileAndSchedule()
        }.start()
    }

    override fun onStop() {
        super.onStop()
        HyperRemindApp.from(this).calendarBridge.unregisterForegroundObserver()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        extractIntentReminderId(intent)
    }

    private fun extractIntentReminderId(intent: Intent?) {
        val id = intent?.getLongExtra(EXTRA_REMINDER_ID, -1L) ?: -1L
        if (id > 0L) {
            requestedReminderId.value = id
        }
    }

    private fun refreshSystemState() {
        auditState.value = PermissionHelper.audit(this)
        val app = HyperRemindApp.from(this)
        if (app.calendarBridge.hasCalendarPermissions()) {
            Thread {
                val cals = app.calendarBridge.queryWritableCalendars()
                runOnUiThread { calendarsState.value = cals }
            }.start()
        }
    }

    private fun requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) ==
                PackageManager.PERMISSION_GRANTED
            if (!granted) {
                notifPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }

    private fun requestCalendarPermissions() {
        calendarPermLauncher.launch(
            arrayOf(
                Manifest.permission.READ_CALENDAR,
                Manifest.permission.WRITE_CALENDAR,
            ),
        )
    }

    companion object {
        const val EXTRA_REMINDER_ID = "extra_reminder_id"
    }
}

@Composable
private fun FloatingCreateButton(
    visible: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MiuixTheme.colorScheme
    AnimatedVisibility(
        visible = visible,
        modifier = modifier
            .navigationBarsPadding()
            .padding(end = 20.dp, bottom = 18.dp),
        enter = scaleIn(initialScale = 0.7f) + fadeIn(tween(180)),
        exit = scaleOut(targetScale = 0.7f) + fadeOut(tween(140)),
    ) {
        TeakGlassIconButton(
            onClick = onClick,
            size = TeakFloatingTabBarDefaults.CurrentHeight,
        ) {
            Icon(
                imageVector = MiuixIcons.Add,
                contentDescription = "新建提醒",
                tint = colors.onSurface,
                modifier = Modifier.size(TeakFloatingTabBarDefaults.DetachedIconSize),
            )
        }
    }
}
