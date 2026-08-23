package com.archieapps.calendar.feature.widget

import android.content.Context
import androidx.glance.GlanceId
import androidx.glance.action.ActionParameters
import androidx.glance.appwidget.action.ActionCallback
import androidx.glance.appwidget.updateAll
import com.archieapps.calendar.core.data.CalendarRepository
import com.archieapps.calendar.core.store.Settings
import com.archieapps.calendar.core.store.TaskSnapshotStore
import com.archieapps.calendar.core.store.WidgetRevision

class ToggleTaskAction : ActionCallback {
    override suspend fun onAction(
        context: Context,
        glanceId: GlanceId,
        parameters: ActionParameters,
    ) {
        val id = parameters[occurrenceId] ?: return
        val wasCompleted = parameters[completed] ?: false
        val settings = Settings(context)

        if (!settings.isLoggedIn) {
            return
        }

        val target = !wasCompleted
        val widget = TodayTasksWidget()

        TaskSnapshotStore(context).patchCompletion(id, target)
        widget.update(context, glanceId)

        CalendarRepository.of(context).setCompletion(id, target)

        WidgetRevision.bumpFromWidget()
        widget.updateAll(context)
    }

    companion object {
        val occurrenceId = ActionParameters.Key<String>("occurrenceId")

        val completed = ActionParameters.Key<Boolean>("completed")
    }
}
