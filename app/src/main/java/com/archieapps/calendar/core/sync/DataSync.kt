package com.archieapps.calendar.core.sync

import android.content.Context
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import com.archieapps.calendar.core.data.AgendaQuery
import com.archieapps.calendar.core.data.CalendarRepository
import com.archieapps.calendar.core.data.ChronicleDatabase
import com.archieapps.calendar.core.data.TaskQuery
import com.archieapps.calendar.core.data.WindowQuery
import com.archieapps.calendar.core.net.CalendarApi
import com.archieapps.calendar.core.outbox.OutboxLane
import com.archieapps.calendar.core.store.Settings
import com.archieapps.calendar.feature.agenda.AgendaFilters
import com.archieapps.calendar.feature.calendar.gridStart
import com.archieapps.calendar.feature.tasks.TaskFilter
import java.time.YearMonth

data class SyncReport(
    val pulled: Boolean = false,
    val stalled: Boolean = false,
    val sessionLost: Boolean = false,
)

object DataSync {
    private const val WORK = "data-sync-now"

    private const val WINDOW_RADIUS = 2

    private const val IDLE_TODAY = "today"

    private const val IDLE_NEVER = "never"

    fun enqueue(context: Context) {
        val request = OneTimeWorkRequestBuilder<DataSyncWorker>()
            .setConstraints(
                Constraints.Builder()
                    .setRequiredNetworkType(NetworkType.CONNECTED)
                    .build()
            )
            .build()

        WorkManager.getInstance(context)
            .enqueueUniqueWork(WORK, ExistingWorkPolicy.KEEP, request)
    }

    suspend fun run(context: Context, force: Boolean = false): SyncReport {
        val settings = Settings(context)

        if (!settings.isLoggedIn) {
            return SyncReport()
        }

        val api = CalendarApi(settings)
        val db = ChronicleDatabase.get(context)
        val repository = CalendarRepository.of(context)

        val free = repository.flush(OutboxLane.Free)

        if (free.sessionLost) {
            return SyncReport(sessionLost = true)
        }

        val outcome = SyncGate(api, db).check()

        if (outcome is GateOutcome.Offline) {
            return SyncReport(stalled = true)
        }

        if (outcome is GateOutcome.Unchanged && !force) {
            return SyncReport()
        }

        pull(repository, settings)

        return SyncReport(pulled = true)
    }

    private suspend fun pull(repository: CalendarRepository, settings: Settings) {
        val month = YearMonth.now()
        val expanded = settings.expandRecurringInGrid

        (-WINDOW_RADIUS..WINDOW_RADIUS).forEach { step ->
            val start = month.plusMonths(step.toLong()).gridStart()

            repository.refreshWindow(
                WindowQuery(
                    start = start.toString(),
                    end = start.plusDays(41).toString(),
                    recurringTasks = if (expanded) null else IDLE_TODAY,
                    noPriorityTasks = IDLE_TODAY,
                ),
                force = true,
            )
        }

        TaskFilter.entries.forEach { filter ->
            repository.refreshTasks(TaskQuery(filter = filter.value), page = 1, force = true)
        }

        repository.refreshAgenda(agendaKey(), cursor = null, force = true)
        repository.refreshCategories()
    }

    private fun agendaKey(): AgendaQuery {
        val filters = AgendaFilters()

        return AgendaQuery(
            from = filters.from.toString(),
            query = filters.queryParam,
            categories = filters.categoriesParam,
            kinds = filters.kindsParam,
            natures = filters.naturesParam,
            noPriorityTasks = IDLE_NEVER,
        )
    }
}
