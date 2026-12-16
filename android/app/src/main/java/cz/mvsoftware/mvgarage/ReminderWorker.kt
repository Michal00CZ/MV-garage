package cz.mvsoftware.mvgarage

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkerParameters
import androidx.work.WorkManager
import cz.mvsoftware.mvgarage.data.GarageDatabaseProvider
import cz.mvsoftware.mvgarage.data.reminderIsDueSoon
import cz.mvsoftware.mvgarage.data.reminderOccurrenceKey
import java.util.concurrent.TimeUnit

object ReminderScheduler {
    fun register(context: Context) {
        val request = PeriodicWorkRequestBuilder<ReminderWorker>(24,TimeUnit.HOURS).build()
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(
            "mvgarage_reminders_daily",ExistingPeriodicWorkPolicy.KEEP,request)
        checkNow(context)
    }
    fun checkNow(context: Context) {
        WorkManager.getInstance(context).enqueueUniqueWork(
            "mvgarage_reminders_check",ExistingWorkPolicy.REPLACE,
            OneTimeWorkRequestBuilder<ReminderWorker>().build())
    }
}

class ReminderWorker(context: Context, params: WorkerParameters):
    CoroutineWorker(context,params) {
    override suspend fun doWork(): Result {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(applicationContext,Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) return Result.success()
        val manager=applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        manager.createNotificationChannel(NotificationChannel(
            "mvgarage_maintenance","Servisní připomínky",NotificationManager.IMPORTANCE_DEFAULT))
        return try {
            val db=GarageDatabaseProvider.open(applicationContext)
            val account=AuthClient(applicationContext).offlineAccountEmail()
            db.reminderDao().active().forEach { reminder ->
                val vehicle=db.vehicleDao().getById(reminder.vehicleId)
                if (vehicle != null && vehicle.canInteract &&
                    (vehicle.syncAccount == null || vehicle.syncAccount == account) &&
                    reminderIsDueSoon(reminder,vehicle.odometerKm)) {
                    val key=reminderOccurrenceKey(reminder)
                    if (reminder.lastNotificationKey != key) {
                        val intent=Intent(applicationContext,MainActivity::class.java)
                        val pending=PendingIntent.getActivity(applicationContext,
                            reminder.id.hashCode(),intent,
                            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
                        val message=buildString {
                            reminder.dueAt?.let { append("Blíží se termín údržby. ") }
                            reminder.dueOdometerKm?.let {
                                append("Limit: ").append(it).append(" km.")
                            }
                        }
                        val notice=NotificationCompat.Builder(applicationContext,"mvgarage_maintenance")
                            .setSmallIcon(R.drawable.ic_mv_garage)
                            .setContentTitle(vehicle.name+" – "+reminder.title)
                            .setContentText(message.ifBlank { "Servisní připomínka" })
                            .setContentIntent(pending)
                            .setAutoCancel(true)
                            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
                            .build()
                        manager.notify(reminder.id.hashCode(),notice)
                        db.reminderDao().markNotified(reminder.id,key)
                    }
                }
            }
            Result.success()
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (_: Exception) { Result.retry() }
    }
}
