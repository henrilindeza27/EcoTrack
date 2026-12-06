package pt.ubi.di.pdm.ecotrack.reminders

import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.navigation.NavDeepLinkBuilder
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import kotlinx.coroutines.flow.first
import pt.ubi.di.pdm.ecotrack.EcoTrackApp
import pt.ubi.di.pdm.ecotrack.R
import pt.ubi.di.pdm.ecotrack.settings.settings
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

class ReminderWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val container = (applicationContext as EcoTrackApp).container
        val zone = ZoneId.systemDefault()
        val days = container.actionRepository.observeActions().first()
            .map { Instant.ofEpochMilli(it.occurredAt).atZone(zone).toLocalDate() }.toSet()
        val message = reminderMessage(
            container.settings.state.value, LocalDate.now(zone),
            NotificationManagerCompat.from(applicationContext).areNotificationsEnabled(), days,
        )
        if (message != null) ReminderNotifier.show(applicationContext, message)
        return Result.success()
    }
}

object ReminderNotifier {
    const val CHANNEL_ID = "reminders"
    const val ACTION_SNOOZE = "pt.ubi.di.pdm.ecotrack.reminders.SNOOZE"
    private const val NOTIFICATION_ID = 1001

    @SuppressLint("MissingPermission") // o worker já verificou areNotificationsEnabled()
    fun show(context: Context, message: ReminderMessage) {
        val res = context.resources
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, res.getString(R.string.perfil_notif_canal), NotificationManager.IMPORTANCE_DEFAULT)
                .apply { description = res.getString(R.string.perfil_notif_canal_desc) },
        )
        val title = when (message) {
            is ReminderMessage.Streak -> res.getQuantityString(R.plurals.perfil_streak_risco, message.days, message.days)
            ReminderMessage.Simple -> res.getString(R.string.perfil_notif_simples)
        }
        val open = NavDeepLinkBuilder(context)
            .setGraph(R.navigation.nav_graph)
            .setDestination(R.id.registarFragment)
            .createPendingIntent()
        val snooze = PendingIntent.getBroadcast(
            context, 0,
            Intent(context, ReminderActionReceiver::class.java).setAction(ACTION_SNOOZE),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.perfil_ic_notification)
            .setContentTitle(title)
            .setContentText(res.getString(R.string.perfil_notif_corpo))
            .setContentIntent(open)
            .setAutoCancel(true)
            .addAction(0, res.getString(R.string.perfil_notif_registar), open)
            .addAction(0, res.getString(R.string.perfil_notif_adiar), snooze)
            .build()
        NotificationManagerCompat.from(context).notify(NOTIFICATION_ID, notification)
    }

    fun cancel(context: Context) = NotificationManagerCompat.from(context).cancel(NOTIFICATION_ID)
}

/** "Adiar": agenda um lembrete único para daqui a 1 hora e fecha a notificação. */
class ReminderActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ReminderNotifier.ACTION_SNOOZE) return
        ReminderScheduler(context).snooze()
        ReminderNotifier.cancel(context)
    }
}
