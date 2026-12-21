package code.name.monkey.retromusic.db

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

val MIGRATION_23_24 = object : Migration(23, 24) {
    override fun migrate(database: SupportSQLiteDatabase) {
        database.execSQL("DROP TABLE LyricsEntity")
        database.execSQL("DROP TABLE BlackListStoreEntity")
    }
}

/**
 * Adds the `play_events` table used by the offline statistics / Wrapped feature.
 * Existing tables (HistoryEntity, PlayCountEntity, ...) are left untouched.
 */
val MIGRATION_24_25 = object : Migration(24, 25) {
    override fun migrate(database: SupportSQLiteDatabase) {
        database.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `play_events` (
                `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                `song_id` INTEGER NOT NULL,
                `title` TEXT NOT NULL,
                `artist` TEXT NOT NULL,
                `album` TEXT NOT NULL,
                `genre` TEXT NOT NULL,
                `started_at` INTEGER NOT NULL,
                `ended_at` INTEGER NOT NULL,
                `ms_played` INTEGER NOT NULL,
                `duration_ms` INTEGER NOT NULL,
                `completed` INTEGER NOT NULL,
                `skipped` INTEGER NOT NULL,
                `in_vault` INTEGER NOT NULL,
                `source` TEXT NOT NULL
            )
            """.trimIndent()
        )
        database.execSQL(
            "CREATE INDEX IF NOT EXISTS `index_play_events_started_at` ON `play_events` (`started_at`)"
        )
        database.execSQL(
            "CREATE INDEX IF NOT EXISTS `index_play_events_song_id` ON `play_events` (`song_id`)"
        )
        database.execSQL(
            "CREATE INDEX IF NOT EXISTS `index_play_events_in_vault_started_at` ON `play_events` (`in_vault`, `started_at`)"
        )
    }
}

/**
 * Adds the `vault_items` table used by the private vault feature.
 * Existing tables (play_events, HistoryEntity, PlayCountEntity, ...) are left untouched.
 */
val MIGRATION_25_26 = object : Migration(25, 26) {
    override fun migrate(database: SupportSQLiteDatabase) {
        database.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `vault_items` (
                `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                `sha256` TEXT NOT NULL,
                `blob_path` TEXT NOT NULL,
                `uri` TEXT,
                `size_bytes` INTEGER NOT NULL,
                `duration_ms` INTEGER NOT NULL,
                `added_at` INTEGER NOT NULL,
                `original_deleted` INTEGER NOT NULL,
                `custom_title` TEXT,
                `custom_artist` TEXT,
                `custom_album` TEXT,
                `mime_type` TEXT
            )
            """.trimIndent()
        )
        database.execSQL(
            "CREATE UNIQUE INDEX IF NOT EXISTS `index_vault_items_sha256` ON `vault_items` (`sha256`)"
        )
        database.execSQL(
            "CREATE INDEX IF NOT EXISTS `index_vault_items_added_at` ON `vault_items` (`added_at`)"
        )
    }
}

/**
 * DJ IA (fase 0, Plan C): tabla `dj_audio_features` con features calculadas localmente.
 * No depende de modelos descargables; si faltan valores el motor usa heurísticas.
 */
val MIGRATION_26_27 = object : Migration(26, 27) {
    override fun migrate(database: SupportSQLiteDatabase) {
        database.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `dj_audio_features` (
                `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                `song_id` INTEGER NOT NULL,
                `bpm` INTEGER NOT NULL,
                `key` TEXT NOT NULL,
                `loudness` REAL NOT NULL,
                `energy` REAL NOT NULL,
                `mood` TEXT NOT NULL,
                `genre` TEXT NOT NULL,
                `source` TEXT NOT NULL,
                `analyzed_at` INTEGER NOT NULL
            )
            """.trimIndent()
        )
        database.execSQL(
            "CREATE UNIQUE INDEX IF NOT EXISTS `index_dj_audio_features_song_id` ON `dj_audio_features` (`song_id`)"
        )
        database.execSQL(
            "CREATE INDEX IF NOT EXISTS `index_dj_audio_features_energy` ON `dj_audio_features` (`energy`)"
        )
        database.execSQL(
            "CREATE INDEX IF NOT EXISTS `index_dj_audio_features_bpm` ON `dj_audio_features` (`bpm`)"
        )
    }
}