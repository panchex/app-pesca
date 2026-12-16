package cl.apppesca.app.platform

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import cl.apppesca.app.MainActivity
import cl.apppesca.app.PescaApp
import cl.apppesca.app.R
import java.util.concurrent.TimeUnit
import kotlin.math.max

/**
 * Notificaciones locales con WorkManager: aviso previo de viaje, vencimiento de licencia y alertas.
 * WorkManager no garantiza el minuto exacto (puede atrasarse unos minutos con el teléfono en reposo);
 * para estos avisos alcanza y no requiere el permiso de alarmas exactas.
 */
class Notifier(private val context: Context) {
    companion object {
        const val CHANNEL = "avisos"
        const val KEY_TITLE = "title"
        const val KEY_BODY = "body"
        const val KEY_ID = "id"
    }

    fun ensureChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            val nm = context.getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(NotificationChannel(CHANNEL, context.getString(R.string.notif_channel), NotificationManager.IMPORTANCE_DEFAULT))
        }
    }

    /** Programa (o reprograma) un aviso único identificado por [key]. */
    fun schedule(key: String, at: Long, title: String, body: String) {
        val delay = max(0L, at - System.currentTimeMillis())
        val req = OneTimeWorkRequestBuilder<NoticeWorker>()
            .setInitialDelay(delay, TimeUnit.MILLISECONDS)
            .setInputData(Data.Builder().putString(KEY_TITLE, title).putString(KEY_BODY, body).putInt(KEY_ID, key.hashCode() and 0x7fffffff).build())
            .addTag("aviso")
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(key, ExistingWorkPolicy.REPLACE, req)
    }

    fun cancel(key: String) { WorkManager.getInstance(context).cancelUniqueWork(key) }

    /** Revisión periódica de alertas y de clima pendiente (cada 3 horas, con red). */
    fun schedulePeriodicChecks() {
        val req = PeriodicWorkRequestBuilder<PeriodicCheckWorker>(3, TimeUnit.HOURS)
            .setConstraints(androidx.work.Constraints.Builder().setRequiredNetworkType(androidx.work.NetworkType.CONNECTED).build())
            .build()
        WorkManager.getInstance(context).enqueueUniquePeriodicWork("revision", ExistingPeriodicWorkPolicy.KEEP, req)
    }

    fun show(id: Int, title: String, body: String) {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return
        ensureChannel()
        val open = PendingIntent.getActivity(
            context, 0, Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_IMMUTABLE,
        )
        val n = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_launcher)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        NotificationManagerCompat.from(context).notify(id, n)
    }
}

class NoticeWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        val c = (applicationContext as PescaApp).container
        c.notifier.show(
            inputData.getInt(Notifier.KEY_ID, 1),
            inputData.getString(Notifier.KEY_TITLE).orEmpty(),
            inputData.getString(Notifier.KEY_BODY).orEmpty(),
        )
        return Result.success()
    }
}

class PeriodicCheckWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        val c = (applicationContext as PescaApp).container
        runCatching { Background.completePendingWeather(c) }
        runCatching { Background.planAlerts(c) }
        runCatching { Background.sweepPhotos(c) }
        return Result.success()
    }
}
