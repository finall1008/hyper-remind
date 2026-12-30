package dev.finall.hyperremind

import android.app.Application
import android.content.Context
import dev.finall.hyperremind.calendar.CalendarBridgeManager
import dev.finall.hyperremind.data.ReminderDatabase
import dev.finall.hyperremind.data.ReminderRepository
import dev.finall.hyperremind.data.SettingsStore
import dev.finall.hyperremind.island.SuperIslandNotificationManager
import dev.finall.hyperremind.scheduler.ReminderEngine
import dev.finall.hyperremind.scheduler.ReminderScheduler

class HyperRemindApp : Application() {

    lateinit var settingsStore: SettingsStore
        private set
    lateinit var repository: ReminderRepository
        private set
    lateinit var islandManager: SuperIslandNotificationManager
        private set
    lateinit var scheduler: ReminderScheduler
        private set
    lateinit var engine: ReminderEngine
        private set
    lateinit var calendarBridge: CalendarBridgeManager
        private set

    override fun onCreate() {
        super.onCreate()
        settingsStore = SettingsStore(this)
        repository = ReminderRepository(ReminderDatabase(this))
        islandManager = SuperIslandNotificationManager(this)
        islandManager.ensureChannels()
        scheduler = ReminderScheduler(this)
        engine = ReminderEngine(this, repository, settingsStore, islandManager, scheduler)
        calendarBridge = CalendarBridgeManager(this, repository, settingsStore, engine)
        calendarBridge.ensureWatchersRegistered()
    }

    companion object {
        fun from(context: Context): HyperRemindApp =
            context.applicationContext as HyperRemindApp
    }
}
