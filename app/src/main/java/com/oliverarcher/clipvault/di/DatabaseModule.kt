package com.oliverarcher.clipvault.di

import android.content.Context
import androidx.room.Room
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.oliverarcher.clipvault.data.db.AppDatabase
import com.oliverarcher.clipvault.data.db.ImageDao
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object DatabaseModule {

    /**
     * v3 → v4：加入持久化云端删除队列。
     * 历史 v3 的 isPrivate 列状态不统一，统一重建为 Room 当前期望的标准结构。
     */
    private val MIGRATION_3_4 = object : Migration(3, 4) {
        override fun migrate(db: SupportSQLiteDatabase) {
            val hasIsPrivate = db.query("PRAGMA table_info(images)").use { cursor ->
                val nameIndex = cursor.getColumnIndex("name")
                var found = false
                while (cursor.moveToNext()) {
                    if (cursor.getString(nameIndex) == "isPrivate") {
                        found = true
                        break
                    }
                }
                found
            }
            db.execSQL(
                """
                CREATE TABLE images_v4 (
                    id TEXT NOT NULL,
                    fileName TEXT NOT NULL,
                    relativePath TEXT NOT NULL,
                    fileHash TEXT NOT NULL,
                    mimeType TEXT NOT NULL,
                    collectedAt INTEGER NOT NULL,
                    sourcePackage TEXT,
                    sourceDeleted INTEGER NOT NULL,
                    originalName TEXT,
                    syncStatus TEXT NOT NULL,
                    lastSyncedAt INTEGER,
                    aiStatus TEXT NOT NULL,
                    aiSource TEXT,
                    tags TEXT NOT NULL,
                    ocrText TEXT,
                    aiProcessedAt INTEGER,
                    isPrivate INTEGER NOT NULL,
                    PRIMARY KEY(id)
                )
                """.trimIndent()
            )
            val privacyValue = if (hasIsPrivate) "isPrivate" else "0"
            db.execSQL(
                """
                INSERT INTO images_v4 (
                    id, fileName, relativePath, fileHash, mimeType, collectedAt,
                    sourcePackage, sourceDeleted, originalName, syncStatus, lastSyncedAt,
                    aiStatus, aiSource, tags, ocrText, aiProcessedAt, isPrivate
                )
                SELECT
                    id, fileName, relativePath, fileHash, mimeType, collectedAt,
                    sourcePackage, sourceDeleted, originalName, syncStatus, lastSyncedAt,
                    aiStatus, aiSource, tags, ocrText, aiProcessedAt, $privacyValue
                FROM images
                """.trimIndent()
            )
            db.execSQL("DROP TABLE images")
            db.execSQL("ALTER TABLE images_v4 RENAME TO images")
            db.execSQL(
                """
                CREATE TABLE pending_remote_deletions (
                    imageId TEXT NOT NULL,
                    fileName TEXT NOT NULL,
                    relativePath TEXT NOT NULL,
                    collectedAt INTEGER NOT NULL,
                    createdAt INTEGER NOT NULL,
                    PRIMARY KEY(imageId)
                )
                """.trimIndent()
            )
        }
    }

    /**
     * v4 → v5：
     * - 记录云端识别失败原因 (aiError)
     * - 记录元数据时间戳 (metadataUpdatedAt) 与远端 sidecar ETag (remoteJsonEtag)
     * - 清洗历史 LOCAL 来源并迁移 tag 分隔符为不可见 Unit Separator (\u001F)
     */
    private val MIGRATION_4_5 = object : Migration(4, 5) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE images ADD COLUMN aiError TEXT")
            db.execSQL("ALTER TABLE images ADD COLUMN metadataUpdatedAt INTEGER NOT NULL DEFAULT 0")
            db.execSQL("ALTER TABLE images ADD COLUMN remoteJsonEtag TEXT")
            db.execSQL("UPDATE images SET metadataUpdatedAt = COALESCE(aiProcessedAt, collectedAt)")
            db.execSQL("UPDATE images SET aiSource = NULL WHERE aiSource = 'LOCAL'")
            db.execSQL("UPDATE images SET tags = REPLACE(tags, ',', char(31)) WHERE tags != '' AND instr(tags, char(31)) = 0")
        }
    }

    @Provides
    @Singleton
    fun provideDatabase(@ApplicationContext context: Context): AppDatabase {
        return Room.databaseBuilder(
            context,
            AppDatabase::class.java,
            "smartclip.db"
        )
            .addMigrations(MIGRATION_3_4, MIGRATION_4_5)
            // 末尾兜底：未识别的旧版本路径才销毁表重建。
            .fallbackToDestructiveMigration()
            .build()
    }

    @Provides
    fun provideImageDao(db: AppDatabase): ImageDao = db.imageDao()
}
