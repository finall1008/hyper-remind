package dev.finall.hyperremind.data

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

class ReminderDatabase(context: Context) : SQLiteOpenHelper(context, DB_NAME, null, DB_VERSION) {

    override fun onConfigure(db: SQLiteDatabase) {
        super.onConfigure(db)
        db.enableWriteAheadLogging()
    }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE reminders (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                title TEXT NOT NULL,
                short_title TEXT NOT NULL DEFAULT '',
                note TEXT NOT NULL DEFAULT '',
                due_at INTEGER NOT NULL,
                snooze_until INTEGER,
                countdown_lead_minutes INTEGER NOT NULL DEFAULT 0,
                countdown_dismissed INTEGER NOT NULL DEFAULT 0,
                repeat_rule TEXT NOT NULL DEFAULT 'NONE',
                repeat_rrule TEXT NOT NULL DEFAULT '',
                state TEXT NOT NULL DEFAULT 'SCHEDULED',
                source TEXT NOT NULL DEFAULT 'MANUAL',
                source_calendar_event_id INTEGER,
                source_calendar_had_alarm INTEGER NOT NULL DEFAULT 0,
                source_calendar_name TEXT NOT NULL DEFAULT '',
                last_notified_at INTEGER NOT NULL DEFAULT 0,
                created_at INTEGER NOT NULL,
                updated_at INTEGER NOT NULL,
                completed_at INTEGER
            )
            """.trimIndent(),
        )
        db.execSQL("CREATE INDEX idx_reminders_state_due ON reminders(state, due_at)")
        db.execSQL("CREATE INDEX idx_reminders_cal_event ON reminders(source_calendar_event_id)")

        db.execSQL(
            """
            CREATE TABLE calendar_bridge_log (
                calendar_event_id INTEGER PRIMARY KEY,
                calendar_id INTEGER NOT NULL,
                calendar_name TEXT NOT NULL DEFAULT '',
                event_title TEXT NOT NULL DEFAULT '',
                event_dtstart INTEGER NOT NULL,
                event_span_minutes INTEGER NOT NULL DEFAULT 0,
                event_signature TEXT NOT NULL DEFAULT '',
                imported_reminder_id INTEGER,
                original_reminders_json TEXT NOT NULL DEFAULT '[]',
                had_alarm INTEGER NOT NULL DEFAULT 0,
                detected_countdown_minutes INTEGER NOT NULL DEFAULT 0,
                repeat_rule TEXT NOT NULL DEFAULT 'NONE',
                repeat_rrule TEXT NOT NULL DEFAULT '',
                status TEXT NOT NULL DEFAULT 'IMPORTED',
                handled_at INTEGER NOT NULL
            )
            """.trimIndent(),
        )
        db.execSQL("CREATE INDEX idx_bridge_handled ON calendar_bridge_log(handled_at DESC)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) {
            db.execSQL("ALTER TABLE reminders ADD COLUMN repeat_rrule TEXT NOT NULL DEFAULT ''")
            db.execSQL("ALTER TABLE calendar_bridge_log ADD COLUMN repeat_rule TEXT NOT NULL DEFAULT 'NONE'")
            db.execSQL("ALTER TABLE calendar_bridge_log ADD COLUMN repeat_rrule TEXT NOT NULL DEFAULT ''")
        }
    }

    companion object {
        private const val DB_NAME = "hyper_remind.db"
        private const val DB_VERSION = 2
    }
}
