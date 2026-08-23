package com.archieapps.calendar

import android.app.Application
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import com.archieapps.calendar.core.alarm.Notifications
import com.archieapps.calendar.core.sync.DataSyncWorker
import com.archieapps.calendar.core.sync.ReminderSyncWorker
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class ChronicleApp : Application() {
    override fun onCreate() {
        super.onCreate()

        CoroutineScope(Dispatchers.IO).launch { scheduleBackgroundSync() }
    }

    private fun scheduleBackgroundSync() {
        Notifications.ensureChannel(this)

        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()

        val reminders = PeriodicWorkRequestBuilder<ReminderSyncWorker>(6, TimeUnit.HOURS)
            .setConstraints(constraints)
            .build()

        val data = PeriodicWorkRequestBuilder<DataSyncWorker>(3, TimeUnit.HOURS)
            .setConstraints(constraints)
            .build()

        WorkManager.getInstance(this).apply {
            enqueueUniquePeriodicWork(SYNC_WORK, ExistingPeriodicWorkPolicy.KEEP, reminders)
            enqueueUniquePeriodicWork(DATA_WORK, ExistingPeriodicWorkPolicy.UPDATE, data)
        }
    }

    private companion object {
        const val SYNC_WORK = "reminder-sync"

        const val DATA_WORK = "data-sync"
    }
}
