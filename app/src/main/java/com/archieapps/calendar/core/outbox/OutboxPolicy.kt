package com.archieapps.calendar.core.outbox

import com.archieapps.calendar.core.data.OutboxItem
import com.archieapps.calendar.core.data.OutboxState
import com.archieapps.calendar.core.net.ApiResult

sealed interface Verdict {
    data object Sent : Verdict
    data object Retry : Verdict
    data object Offline : Verdict
    data object NeedsCode : Verdict
    data object SessionLost : Verdict
    data class Dead(val message: String) : Verdict
}

object OutboxPolicy {
    const val MAX_ATTEMPTS = 8

    fun queue(items: List<OutboxItem>, lane: OutboxLane): List<OutboxItem> =
        items
            .filter { it.state == OutboxState.PENDING && OutboxKind.of(it.kind)?.lane == lane }
            .sortedBy { it.id }

    fun verdict(failure: ApiResult.Failure, attempts: Int): Verdict = when {
        failure.gated -> Verdict.NeedsCode
        failure.unauthorized -> Verdict.SessionLost
        failure.offline -> Verdict.Offline
        !transient(failure.status) -> Verdict.Dead(failure.message)
        attempts + 1 >= MAX_ATTEMPTS -> Verdict.Dead(failure.message)
        else -> Verdict.Retry
    }

    fun stopsTheLane(verdict: Verdict): Boolean =
        verdict is Verdict.Offline || verdict is Verdict.NeedsCode || verdict is Verdict.SessionLost

    private fun transient(status: Int?): Boolean =
        status == null || status == TOO_MANY || status >= SERVER_ERROR

    private const val TOO_MANY = 429

    private const val SERVER_ERROR = 500
}
