package com.archieapps.calendar.core.outbox

enum class OutboxLane { Free, Gated }

enum class OutboxKind(val lane: OutboxLane) {
    Completion(OutboxLane.Free),
    CreateEvent(OutboxLane.Gated),
    UpdateEvent(OutboxLane.Gated),
    DeleteEvent(OutboxLane.Gated),
    CancelOccurrence(OutboxLane.Gated),
    ResetOccurrence(OutboxLane.Gated),
    CreateCategory(OutboxLane.Gated),
    UpdateCategory(OutboxLane.Gated),
    ArchiveCategory(OutboxLane.Gated),
    ReorderCategories(OutboxLane.Gated),
    DeleteCategory(OutboxLane.Gated);

    companion object {
        fun of(raw: String?): OutboxKind? = entries.firstOrNull { it.name == raw }
    }
}
