package com.archieapps.calendar.core.sync

import android.content.Context
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.workDataOf
import androidx.glance.appwidget.GlanceAppWidgetManager
import com.archieapps.calendar.core.alarm.AlarmScheduler
import com.archieapps.calendar.core.alarm.Notifications
import com.archieapps.calendar.core.data.CalendarRepository
import com.archieapps.calendar.core.data.TaskQuery
import com.archieapps.calendar.core.net.ApiResult
import com.archieapps.calendar.core.net.CalendarApi
import com.archieapps.calendar.core.net.OccurrenceDto
import com.archieapps.calendar.core.store.Settings
import com.archieapps.calendar.core.store.TaskSnapshot
import com.archieapps.calendar.core.store.TaskSnapshotRow
import com.archieapps.calendar.core.store.TaskSnapshotStore
import com.archieapps.calendar.feature.calendar.toEntry
import com.archieapps.calendar.feature.calendar.togglable
import com.archieapps.calendar.feature.tasks.anchorCaption
import com.archieapps.calendar.feature.widget.TodayTasksWidget
import com.archieapps.calendar.feature.widget.WidgetConfigStore
import java.time.LocalDate
import kotlinx.coroutines.flow.first

sealed interface SyncOutcome {
    data object Unchanged : SyncOutcome
    data class Applied(val scheduled: Int) : SyncOutcome
    data class Failed(val message: String) : SyncOutcome
}

object ReminderSync {
    const val KEY_FORCE = "force"

    private const val WINDOW_DAYS = 30

    private const val NOW_WORK = "reminder-sync-now"

    private const val OVERDUE = "overdue"

    fun enqueue(context: Context, force: Boolean) {
        val request = OneTimeWorkRequestBuilder<ReminderSyncWorker>()
            .setConstraints(
                Constraints.Builder()
                    .setRequiredNetworkType(NetworkType.CONNECTED)
                    .build()
            )
            .setInputData(workDataOf(KEY_FORCE to force))
            .build()

        WorkManager.getInstance(context)
            .enqueueUniqueWork(NOW_WORK, ExistingWorkPolicy.REPLACE, request)
    }

    suspend fun run(context: Context, force: Boolean = false): SyncOutcome {
        val settings = Settings(context)

        if (!settings.isLoggedIn) return SyncOutcome.Unchanged

        val api = CalendarApi(settings)

        val revision = when (val state = api.syncState()) {
            is ApiResult.Ok -> state.value.revision
            is ApiResult.Failure -> return SyncOutcome.Failed(state.message)
        }

        if (!force && revision == settings.revision) return SyncOutcome.Unchanged

        val plan = when (val result = api.reminderSchedule(LocalDate.now().toString(), WINDOW_DAYS)) {
            is ApiResult.Ok -> result.value
            is ApiResult.Failure -> return SyncOutcome.Failed(result.message)
        }

        Notifications.ensureChannel(context)
        AlarmScheduler(context).apply(plan)
        settings.revision = revision

        return SyncOutcome.Applied(plan.size)
    }

    suspend fun refreshWidgets(context: Context): Int {
        val settings = Settings(context)

        if (!settings.isLoggedIn) return 0

        val manager = GlanceAppWidgetManager(context)
        val ids = runCatching { manager.getGlanceIds(TodayTasksWidget::class.java) }.getOrDefault(emptyList())

        if (ids.isEmpty()) return 0

        val repository = CalendarRepository.of(context)
        val configs = WidgetConfigStore(context)
        val snapshots = TaskSnapshotStore(context)
        val today = LocalDate.now()

        var refreshed = 0
        val alive = mutableSetOf<Int>()

        ids.forEach { glanceId ->
            val widgetId = runCatching { manager.getAppWidgetId(glanceId) }.getOrNull() ?: return@forEach
            val config = configs.load(widgetId)
            val key = TaskQuery(
                filter = config.filter,
                categories = config.categoriesParam,
                priorities = config.prioritiesParam,
            )

            alive += widgetId

            repository.refreshTasks(key, page = 1, force = false)

            val rows = repository.observeTasks(key).first().rows
            val overdue = repository.observeTaskSummary(key).first()?.counts?.get(OVERDUE) ?: 0

            val visible = rows
                .filter { config.showCompleted || !it.dto.completed }
                .map { it.dto.toSnapshotRow(today) }

            snapshots.save(
                widgetId,
                TaskSnapshot(
                    date = today.toString(),
                    rows = visible.take(config.maxRows),
                    overdue = overdue,
                    total = visible.size,
                ),
            )

            runCatching { TodayTasksWidget().update(context, glanceId) }
            refreshed++
        }

        snapshots.prune(alive)

        return refreshed
    }

    private fun OccurrenceDto.toSnapshotRow(today: LocalDate): TaskSnapshotRow {
        val entry = toEntry()

        return TaskSnapshotRow(
            occurrenceId = entry.id,
            title = entry.title,
            completed = entry.completed,
            clock = entry.clock,
            overdue = entry.overdue,
            recurring = entry.recurring,
            color = colorToken ?: color,
            priority = entry.priority,
            caption = anchorCaption(entry, today),
            togglable = entry.togglable(today),
            actionType = entry.action?.type,
            actionTarget = entry.action?.target,
            actionLabel = entry.action?.label,
        )
    }
}
