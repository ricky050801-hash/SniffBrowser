package com.sniffbrowser.app.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(entities = [DownloadEntity::class], version = 3, exportSchema = false)
abstract class AppDatabase : RoomDatabase() {
    abstract fun downloadDao(): DownloadDao

    companion object {
        @Volatile
        private var instance: AppDatabase? = null

        fun get(context: Context): AppDatabase = instance ?: synchronized(this) {
            instance ?: Room.databaseBuilder(
                context.applicationContext,
                AppDatabase::class.java,
                "sniff-browser.db",
            ).addMigrations(MIGRATION_1_2, MIGRATION_2_3).build().also { instance = it }
        }

        private val MIGRATION_1_2 = object : androidx.room.migration.Migration(1, 2) {
            override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE downloads_new (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        fileName TEXT NOT NULL,
                        url TEXT NOT NULL,
                        referer TEXT,
                        userAgent TEXT,
                        cookie TEXT,
                        savePath TEXT,
                        totalBytes INTEGER NOT NULL,
                        downloadedBytes INTEGER NOT NULL,
                        status TEXT NOT NULL,
                        category TEXT NOT NULL,
                        threadCount INTEGER NOT NULL,
                        supportsRange INTEGER NOT NULL,
                        segmentProgressJson TEXT NOT NULL,
                        errorMessage TEXT,
                        createdAt INTEGER NOT NULL,
                        scheduledTimeMillis INTEGER
                    )
                    """.trimIndent(),
                )
                db.execSQL(
                    """
                    INSERT INTO downloads_new (
                        id, fileName, url, totalBytes, downloadedBytes, status, category,
                        threadCount, supportsRange, segmentProgressJson, createdAt
                    )
                    SELECT
                        id, title, url, totalBytes, bytesDownloaded,
                        CASE status
                            WHEN 'Mengunduh' THEN 'PAUSED'
                            WHEN 'Selesai' THEN 'COMPLETED'
                            WHEN 'Gagal' THEN 'FAILED'
                            ELSE 'PAUSED'
                        END,
                        CASE category
                            WHEN 'Video' THEN 'VIDEOS'
                            WHEN 'Audio' THEN 'AUDIO'
                            WHEN 'Dokumen' THEN 'DOCUMENTS'
                            ELSE 'OTHERS'
                        END,
                        4, 0, '[]', createdAt
                    FROM downloads
                    """.trimIndent(),
                )
                db.execSQL("DROP TABLE downloads")
                db.execSQL("ALTER TABLE downloads_new RENAME TO downloads")
            }
        }

        private val MIGRATION_2_3 = object : androidx.room.migration.Migration(2, 3) {
            override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE downloads ADD COLUMN origin TEXT")
                db.execSQL("ALTER TABLE downloads ADD COLUMN audioUrl TEXT")
            }
        }
    }
}
