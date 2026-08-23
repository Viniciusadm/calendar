package com.archieapps.calendar.core.outbox

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.archieapps.calendar.core.data.ChronicleDatabase
import com.archieapps.calendar.core.net.CalendarApi
import com.archieapps.calendar.core.store.Settings

class OutboxWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val settings = Settings(applicationContext)

        if (!settings.isLoggedIn) {
            return Result.success()
        }

        val db = ChronicleDatabase.get(applicationContext)
        val flusher = OutboxFlusher(CalendarApi(settings), db.outbox(), db.patches(), db.occurrences())
        val report = flusher.drain(OutboxLane.Free)

        return if (report.stalled) Result.retry() else Result.success()
    }

    companion object {
        private const val WORK = "outbox-free"

        fun kick(context: Context) {
            val request = OneTimeWorkRequestBuilder<OutboxWorker>()
                .setConstraints(
                    Constraints.Builder()
                        .setRequiredNetworkType(NetworkType.CONNECTED)
                        .build()
                )
                .build()

            WorkManager.getInstance(context)
                .enqueueUniqueWork(WORK, ExistingWorkPolicy.APPEND_OR_REPLACE, request)
        }
    }
}
