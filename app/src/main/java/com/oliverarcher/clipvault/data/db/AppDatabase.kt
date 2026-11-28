package com.oliverarcher.clipvault.data.db

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.TypeConverter
import androidx.room.TypeConverters
import com.oliverarcher.clipvault.data.model.CollectedImage
import com.oliverarcher.clipvault.data.model.PendingRemoteDeletion

class Converters {
    @TypeConverter
    fun tagsToString(tags: List<String>): String =
        tags.asSequence()
            .map { it.replace(TAG_SEPARATOR, " ").trim() }
            .filter { it.isNotEmpty() }
            .joinToString(TAG_SEPARATOR)

    @TypeConverter
    fun stringToTags(value: String): List<String> =
        if (value.isEmpty()) emptyList()
        else value.split(TAG_SEPARATOR).map { it.trim() }.filter { it.isNotEmpty() }

    companion object {
        const val TAG_SEPARATOR = "\u001F"
    }
}

@Database(
    entities = [CollectedImage::class, PendingRemoteDeletion::class],
    version = 5,
    exportSchema = false
)
@TypeConverters(Converters::class)
abstract class AppDatabase : RoomDatabase() {
    abstract fun imageDao(): ImageDao
}
