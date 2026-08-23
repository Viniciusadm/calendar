package com.archieapps.calendar.core.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [
        CachedOccurrence::class,
        QuerySlice::class,
        QueryMeta::class,
        CachedCategory::class,
        CachedEvent::class,
        CachedDocument::class,
        OccurrencePatch::class,
        SeriesPatch::class,
        PendingEvent::class,
        OutboxItem::class,
    ],
    version = 1,
    exportSchema = false,
)
abstract class ChronicleDatabase : RoomDatabase() {
    abstract fun occurrences(): OccurrenceDao

    abstract fun patches(): PatchDao

    abstract fun categories(): CategoryDao

    abstract fun events(): EventDao

    abstract fun documents(): DocumentDao

    abstract fun outbox(): OutboxDao

    companion object {
        @Volatile
        private var instance: ChronicleDatabase? = null

        fun get(context: Context): ChronicleDatabase =
            instance ?: synchronized(this) {
                instance ?: Room
                    .databaseBuilder(context.applicationContext, ChronicleDatabase::class.java, "chronicle.db")
                    .build()
                    .also { instance = it }
            }
    }
}
