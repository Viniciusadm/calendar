package com.archieapps.calendar.core.data

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "occurrence",
    indices = [Index("date"), Index("eventId"), Index("requiresCode")],
)
data class CachedOccurrence(
    @PrimaryKey val id: String,
    val eventId: Int?,
    val kind: String,
    val nature: String,
    val date: String,
    val requiresCode: Boolean,
    val payload: String,
)

@Entity(
    tableName = "query_slice",
    primaryKeys = ["signature", "occurrenceId"],
    indices = [Index("occurrenceId")],
)
data class QuerySlice(
    val signature: String,
    val occurrenceId: String,
    val position: Int,
)

@Entity(tableName = "query_meta")
data class QueryMeta(
    @PrimaryKey val signature: String,
    val fetchedAt: Long,
    val page: Int = 1,
    val lastPage: Int = 1,
    val total: Int = 0,
    val truncated: Boolean = false,
    val nextCursor: String? = null,
    val hasMore: Boolean = false,
    val stale: Boolean = false,
)

@Entity(tableName = "category")
data class CachedCategory(
    @PrimaryKey val id: Int,
    val position: Int,
    val payload: String,
)

@Entity(tableName = "event")
data class CachedEvent(
    @PrimaryKey val id: Int,
    val fetchedAt: Long,
    val requiresCode: Boolean,
    val payload: String,
)

@Entity(tableName = "document")
data class CachedDocument(
    @PrimaryKey val key: String,
    val fetchedAt: Long,
    val payload: String,
)

@Entity(tableName = "occurrence_patch")
data class OccurrencePatch(
    @PrimaryKey val occurrenceId: String,
    val completed: Boolean? = null,
    val hidden: Boolean = false,
    val outboxId: Long = 0,
)

@Entity(tableName = "series_patch")
data class SeriesPatch(
    @PrimaryKey val eventId: Int,
    val hidden: Boolean = false,
    val fields: String? = null,
    val outboxId: Long = 0,
)

@Entity(tableName = "pending_event")
data class PendingEvent(
    @PrimaryKey val localId: Int,
    val date: String,
    val nature: String,
    val preview: String,
    val outboxId: Long,
)

@Entity(tableName = "outbox")
data class OutboxItem(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val kind: String,
    val method: String,
    val path: String,
    val query: String? = null,
    val payload: String? = null,
    val clientToken: String,
    val targetId: String? = null,
    val localEventId: Int? = null,
    val label: String,
    val createdAt: Long,
    val attempts: Int = 0,
    val state: String = OutboxState.PENDING,
    val lastError: String? = null,
)

object OutboxState {
    const val PENDING = "pending"
    const val FAILED = "failed"
}
