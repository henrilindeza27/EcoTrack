package pt.ubi.di.pdm.ecotrack.reminders

import android.content.Context
import android.util.Log
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import pt.ubi.di.pdm.ecotrack.settings.Settings
import java.time.Clock
import java.time.ZonedDateTime
import java.util.concurrent.TimeUnit

/**
 * shortcut: o WorkManager não garante a hora exata (o sistema pode atrasar o trabalho minutos ou mais,
 * sobretudo em Doze); não se usam alarmes exatos. Se o produto exigir hora certa, trocar por
 * AlarmManager com SCHEDULE_EXACT_ALARM.
 */
class ReminderScheduler(private val context: Context, private val clock: Clock = Clock.systemDefaultZone()) {
    /** Reagenda (ou cancela) o lembrete diário conforme as preferências. */
    fun apply(settings: Settings) = withWorkManager { wm ->
        if (!settings.notificationsEnabled || !settings.dailyReminder) {
            wm.cancelUniqueWork(UNIQUE_NAME)
            return@withWorkManager
        }
        val delay = initialDelay(ZonedDateTime.now(clock), settings.reminderHour, settings.reminderMinute)
        val request = PeriodicWorkRequestBuilder<ReminderWorker>(1, TimeUnit.DAYS)
            .setInitialDelay(delay.toMillis(), TimeUnit.MILLISECONDS)
            .setConstraints(constraints(settings.wifiOnly))
            .build()
        // Não UPDATE: depois da primeira execução ignora o novo initialDelay e a hora escolhida não mudava.
        wm.enqueueUniquePeriodicWork(UNIQUE_NAME, ExistingPeriodicWorkPolicy.CANCEL_AND_REENQUEUE, request)
    }

    /** "Adiar": um lembrete único daqui a 1 hora (sujeito às mesmas regras do worker). */
    fun snooze() = withWorkManager { wm ->
        val request = OneTimeWorkRequestBuilder<ReminderWorker>()
            .setInitialDelay(1, TimeUnit.HOURS)
            .build()
        wm.enqueueUniqueWork(SNOOZE_NAME, ExistingWorkPolicy.REPLACE, request)
    }

    private fun constraints(wifiOnly: Boolean) = Constraints.Builder()
        .setRequiredNetworkType(if (wifiOnly) NetworkType.UNMETERED else NetworkType.NOT_REQUIRED)
        .build()

    private fun withWorkManager(block: (WorkManager) -> Unit) {
        try {
            block(WorkManager.getInstance(context))
        } catch (e: IllegalStateException) {
            Log.w("ReminderScheduler", "WorkManager indisponível", e)
        }
    }

    companion object {
        const val UNIQUE_NAME = "ecotrack-reminder"
        const val SNOOZE_NAME = "ecotrack-reminder-snooze"
    }
}
