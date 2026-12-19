package com.moviro.app.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.moviro.app.data.cloudstream.CsIdentity

@Database(
    entities = [WatchProgressEntity::class, FavoriteEntity::class, MovieCacheEntity::class],
    version = 2,
    exportSchema = false,
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun watchProgressDao(): WatchProgressDao
    abstract fun favoriteDao(): FavoriteDao
    abstract fun movieCacheDao(): MovieCacheDao

    companion object {
        internal val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE watch_progress_new (
                        id TEXT NOT NULL PRIMARY KEY, downloadId TEXT, seriesSlug TEXT, season INTEGER, episode INTEGER,
                        title TEXT NOT NULL, poster TEXT, positionMs INTEGER NOT NULL, durationMs INTEGER NOT NULL,
                        completed INTEGER NOT NULL, updatedAt INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    INSERT INTO watch_progress_new (id, title, poster, positionMs, durationMs, completed, updatedAt)
                    SELECT slug, title, poster, positionMs, durationMs, completed, updatedAt FROM watch_progress
                    """.trimIndent()
                )
                db.query("SELECT slug FROM watch_progress WHERE slug LIKE 'cs1:%'").use { rows ->
                    while (rows.moveToNext()) {
                        val slug = rows.getString(0)
                        val identity = CsIdentity.parseSafe(slug)?.takeIf { it.isEpisode } ?: continue
                        db.execSQL(
                            "UPDATE watch_progress_new SET seriesSlug = ?, season = ?, episode = ? WHERE id = ?",
                            arrayOf(identity.hubSlug(), identity.season, identity.episode, slug),
                        )
                    }
                }
                db.execSQL("DROP TABLE watch_progress")
                db.execSQL("ALTER TABLE watch_progress_new RENAME TO watch_progress")
                db.execSQL("CREATE INDEX index_watch_progress_downloadId ON watch_progress (downloadId)")
                db.execSQL("CREATE INDEX index_watch_progress_seriesSlug ON watch_progress (seriesSlug)")
            }
        }

        @Volatile
        private var instance: AppDatabase? = null

        fun get(context: Context): AppDatabase = instance ?: synchronized(this) {
            instance ?: Room.databaseBuilder(
                context.applicationContext,
                AppDatabase::class.java,
                "moviro_stream.db"
            )
                .addMigrations(MIGRATION_1_2)
                .build()
                .also { instance = it }
        }
    }
}
