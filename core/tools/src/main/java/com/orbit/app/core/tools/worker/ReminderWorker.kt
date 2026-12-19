package com.orbit.app.core.tools.worker

import android.content.Context
import android.content.Intent
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.orbit.app.core.tools.receiver.ReminderReceiver

class ReminderWorker(
    context: Context,
    params: WorkerParameters
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val title = inputData.getString("reminder_title") ?: "Orbit Reminder"
        val reminderId = inputData.getString("reminder_id") ?: "reminder_id"

        val intent = Intent(applicationContext, ReminderReceiver::class.java).apply {
            putExtra(ReminderReceiver.EXTRA_REMINDER_ID, reminderId)
            putExtra(ReminderReceiver.EXTRA_REMINDER_TITLE, title)
        }
        applicationContext.sendBroadcast(intent)
        return Result.success()
    }
}
