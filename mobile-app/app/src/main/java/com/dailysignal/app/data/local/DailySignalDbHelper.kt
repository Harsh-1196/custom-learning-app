package com.dailysignal.app.data.local

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

class DailySignalDbHelper(context: Context) :
    SQLiteOpenHelper(context, DB_NAME, null, DB_VERSION) {

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS editions (
                date_key TEXT PRIMARY KEY,
                payload_json TEXT NOT NULL,
                is_revealed INTEGER NOT NULL DEFAULT 0,
                updated_at INTEGER NOT NULL
            )
            """.trimIndent(),
        )
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS learning_tracks (
                track_id TEXT PRIMARY KEY,
                payload_json TEXT NOT NULL,
                current_index INTEGER NOT NULL DEFAULT 0,
                completed_on_date TEXT,
                is_paused INTEGER NOT NULL DEFAULT 0,
                updated_at INTEGER NOT NULL
            )
            """.trimIndent(),
        )
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS saved_items (
                id TEXT PRIMARY KEY,
                type TEXT NOT NULL,
                payload_json TEXT NOT NULL,
                is_read INTEGER NOT NULL DEFAULT 0,
                saved_at INTEGER NOT NULL
            )
            """.trimIndent(),
        )
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS article_feedback (
                article_id TEXT PRIMARY KEY,
                feedback TEXT NOT NULL
            )
            """.trimIndent(),
        )
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS app_meta (
                meta_key TEXT PRIMARY KEY,
                meta_value TEXT NOT NULL
            )
            """.trimIndent(),
        )
        createV2Tables(db)
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) {
            createV2Tables(db)
        }
        if (oldVersion < 3) {
            db.delete(TABLE_EDITIONS, null, null)
            db.delete(TABLE_TRACKS, null, null)
        }
        if (oldVersion < 4) {
            db.delete(TABLE_EDITIONS, null, null)
            db.delete(
                TABLE_META,
                "meta_key IN (?, ?)",
                arrayOf(META_EDITIONS_POOL_JSON, META_POOL_INDEX),
            )
        }
    }

    private fun createV2Tables(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS opened_articles (
                article_id TEXT PRIMARY KEY,
                opened_at INTEGER NOT NULL
            )
            """.trimIndent(),
        )
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS daily_goals (
                id TEXT PRIMARY KEY,
                date_key TEXT NOT NULL,
                text TEXT NOT NULL,
                is_done INTEGER NOT NULL DEFAULT 0,
                sort_order INTEGER NOT NULL DEFAULT 0
            )
            """.trimIndent(),
        )
    }

    companion object {
        const val DB_NAME = "daily_signal.db"
        const val DB_VERSION = 4

        const val TABLE_EDITIONS = "editions"
        const val TABLE_TRACKS = "learning_tracks"
        const val TABLE_SAVED = "saved_items"
        const val TABLE_FEEDBACK = "article_feedback"
        const val TABLE_META = "app_meta"
        const val TABLE_OPENED = "opened_articles"
        const val TABLE_GOALS = "daily_goals"

        const val META_LAST_EVALUATED_DATE = "last_evaluated_date"
        const val META_THEME_MODE = "theme_mode"
        const val META_READER_FONT_SIZE = "reader_font_size"
        const val META_CURRENT_BOOK = "current_book_title"
        const val META_FEED_BASE_URL = "feed_base_url"
        const val META_LAST_SYNC_MS = "last_sync_epoch_ms"
        const val META_EDITIONS_POOL_JSON = "editions_pool_json"
        const val META_POOL_INDEX = "editions_pool_index"
    }
}
