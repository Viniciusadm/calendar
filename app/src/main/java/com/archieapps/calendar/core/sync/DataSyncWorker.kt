package com.archieapps.calendar.core.sync

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters

class DataSyncWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val report = DataSync.run(applicationContext)

        ReminderSync.refreshWidgets(applicationContext)

        return if (report.stalled) Result.retry() else Result.success()
    }
}
