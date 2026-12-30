package dev.finall.hyperremind.data

import android.content.Context
import dev.finall.hyperremind.model.AppSettings
import dev.finall.hyperremind.model.IslandProtocolMode
import dev.finall.hyperremind.model.SwipeDismissPolicy
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

class SettingsStore(context: Context) {

    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val _settingsFlow = MutableStateFlow(load())
    val settingsFlow: StateFlow<AppSettings> = _settingsFlow.asStateFlow()

    val current: AppSettings
        get() = _settingsFlow.value

    fun update(transform: (AppSettings) -> AppSettings): AppSettings {
        val next = sanitize(transform(_settingsFlow.value))
        save(next)
        _settingsFlow.value = next
        return next
    }

    fun replace(next: AppSettings): AppSettings {
        val clean = sanitize(next)
        save(clean)
        _settingsFlow.value = clean
        return clean
    }

    private fun sanitize(s: AppSettings): AppSettings = s.copy(
        snooze1Minutes = s.snooze1Minutes.coerceIn(1, 720),
        snooze2Minutes = s.snooze2Minutes.coerceIn(1, 1440),
        calendarMaxSpanMinutes = s.calendarMaxSpanMinutes.coerceIn(0, 240),
        calendarCountdownMaxLeadMinutes = s.calendarCountdownMaxLeadMinutes.coerceIn(5, 180),
        defaultCountdownLeadMinutes = s.defaultCountdownLeadMinutes.coerceIn(0, 120),
        maxConcurrentIslands = s.maxConcurrentIslands.coerceIn(1, 5),
    )

    private fun load(): AppSettings {
        val allowedIds = prefs.getStringSet(KEY_CAL_ALLOWED_IDS, emptySet())
            .orEmpty()
            .mapNotNull { it.toLongOrNull() }
            .toSet()
        return AppSettings(
            snooze1Minutes = prefs.getInt(KEY_SNOOZE_1, 5),
            snooze2Minutes = prefs.getInt(KEY_SNOOZE_2, 30),
            calendarBridgeEnabled = prefs.getBoolean(KEY_CAL_ENABLED, true),
            calendarMaxSpanMinutes = prefs.getInt(KEY_CAL_MAX_SPAN, 60),
            calendarIncludeAllDay = prefs.getBoolean(KEY_CAL_ALL_DAY, false),
            calendarAllowedIds = allowedIds,
            calendarCountdownMaxLeadMinutes = prefs.getInt(KEY_CAL_COUNTDOWN_MAX, 60),
            defaultCountdownLeadMinutes = prefs.getInt(KEY_DEFAULT_COUNTDOWN, 0),
            islandProtocolMode = runCatching {
                IslandProtocolMode.valueOf(
                    prefs.getString(KEY_ISLAND_MODE, IslandProtocolMode.AUTO_HYPEROS.name).orEmpty(),
                )
            }.getOrDefault(IslandProtocolMode.AUTO_HYPEROS),
            useAlarmClock = prefs.getBoolean(KEY_USE_ALARM_CLOCK, true),
            soundEnabled = prefs.getBoolean(KEY_SOUND, true),
            vibrationEnabled = prefs.getBoolean(KEY_VIBRATION, true),
            swipeDismissPolicy = runCatching {
                SwipeDismissPolicy.valueOf(
                    prefs.getString(KEY_SWIPE_POLICY, SwipeDismissPolicy.AUTO_RESTORE.name).orEmpty(),
                )
            }.getOrDefault(SwipeDismissPolicy.AUTO_RESTORE),
            maxConcurrentIslands = prefs.getInt(KEY_MAX_ISLANDS, 3),
        )
    }

    private fun save(s: AppSettings) {
        prefs.edit()
            .putInt(KEY_SNOOZE_1, s.snooze1Minutes)
            .putInt(KEY_SNOOZE_2, s.snooze2Minutes)
            .putBoolean(KEY_CAL_ENABLED, s.calendarBridgeEnabled)
            .putInt(KEY_CAL_MAX_SPAN, s.calendarMaxSpanMinutes)
            .putBoolean(KEY_CAL_ALL_DAY, s.calendarIncludeAllDay)
            .putStringSet(KEY_CAL_ALLOWED_IDS, s.calendarAllowedIds.map { it.toString() }.toSet())
            .putInt(KEY_CAL_COUNTDOWN_MAX, s.calendarCountdownMaxLeadMinutes)
            .putInt(KEY_DEFAULT_COUNTDOWN, s.defaultCountdownLeadMinutes)
            .putString(KEY_ISLAND_MODE, s.islandProtocolMode.name)
            .putBoolean(KEY_USE_ALARM_CLOCK, s.useAlarmClock)
            .putBoolean(KEY_SOUND, s.soundEnabled)
            .putBoolean(KEY_VIBRATION, s.vibrationEnabled)
            .putString(KEY_SWIPE_POLICY, s.swipeDismissPolicy.name)
            .putInt(KEY_MAX_ISLANDS, s.maxConcurrentIslands)
            .apply()
    }

    companion object {
        private const val PREFS_NAME = "hyper_remind_settings"
        private const val KEY_SNOOZE_1 = "snooze_1_min"
        private const val KEY_SNOOZE_2 = "snooze_2_min"
        private const val KEY_CAL_ENABLED = "cal_bridge_enabled"
        private const val KEY_CAL_MAX_SPAN = "cal_max_span_min"
        private const val KEY_CAL_ALL_DAY = "cal_include_all_day"
        private const val KEY_CAL_ALLOWED_IDS = "cal_allowed_ids"
        private const val KEY_CAL_COUNTDOWN_MAX = "cal_countdown_max_min"
        private const val KEY_DEFAULT_COUNTDOWN = "default_countdown_min"
        private const val KEY_ISLAND_MODE = "island_protocol_mode"
        private const val KEY_USE_ALARM_CLOCK = "use_alarm_clock"
        private const val KEY_SOUND = "sound_enabled"
        private const val KEY_VIBRATION = "vibration_enabled"
        private const val KEY_SWIPE_POLICY = "swipe_dismiss_policy"
        private const val KEY_MAX_ISLANDS = "max_concurrent_islands"
    }
}
