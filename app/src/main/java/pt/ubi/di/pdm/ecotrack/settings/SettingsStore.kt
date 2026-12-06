package pt.ubi.di.pdm.ecotrack.settings

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import pt.ubi.di.pdm.ecotrack.AppContainer
import pt.ubi.di.pdm.ecotrack.reminders.ReminderScheduler
import java.time.DayOfWeek

/** Preferências deste dispositivo. Não sincronizam com o servidor. */
data class Settings(
    val notificationsEnabled: Boolean = true,
    val dailyReminder: Boolean = true,
    val reminderHour: Int = 20,
    val reminderMinute: Int = 0,
    val reminderDays: Set<DayOfWeek> = setOf(
        DayOfWeek.MONDAY, DayOfWeek.TUESDAY, DayOfWeek.WEDNESDAY, DayOfWeek.THURSDAY, DayOfWeek.FRIDAY,
    ),
    val wifiOnly: Boolean = false,
    val streakAlert: Boolean = true,
    val weeklyGoal: Int = 5,
) {
    companion object {
        const val MIN_GOAL = 1
        const val MAX_GOAL = 21
    }
}

/** SharedPreferences + StateFlow. [onChanged] corre depois de cada alteração (reagendar os lembretes). */
class SettingsStore(context: Context, private val onChanged: (Settings) -> Unit = {}) {
    private val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
    private val _state = MutableStateFlow(read())
    val state: StateFlow<Settings> = _state.asStateFlow()

    fun update(transform: (Settings) -> Settings) {
        val new = transform(_state.value).let { it.copy(weeklyGoal = it.weeklyGoal.coerceIn(Settings.MIN_GOAL, Settings.MAX_GOAL)) }
        if (new == _state.value) return
        prefs.edit()
            .putBoolean("notifications", new.notificationsEnabled)
            .putBoolean("daily", new.dailyReminder)
            .putInt("hour", new.reminderHour)
            .putInt("minute", new.reminderMinute)
            .putString("days", new.reminderDays.joinToString(",") { it.value.toString() })
            .putBoolean("wifi", new.wifiOnly)
            .putBoolean("streak", new.streakAlert)
            .putInt("goal", new.weeklyGoal)
            .apply()
        _state.value = new
        onChanged(new)
    }

    private fun read(): Settings {
        val d = Settings()
        return Settings(
            notificationsEnabled = prefs.getBoolean("notifications", d.notificationsEnabled),
            dailyReminder = prefs.getBoolean("daily", d.dailyReminder),
            reminderHour = prefs.getInt("hour", d.reminderHour),
            reminderMinute = prefs.getInt("minute", d.reminderMinute),
            reminderDays = prefs.getString("days", null)
                ?.split(",")?.filter { it.isNotEmpty() }?.map { DayOfWeek.of(it.toInt()) }?.toSet() ?: d.reminderDays,
            wifiOnly = prefs.getBoolean("wifi", d.wifiOnly),
            streakAlert = prefs.getBoolean("streak", d.streakAlert),
            weeklyGoal = prefs.getInt("goal", d.weeklyGoal),
        )
    }
}

val AppContainer.settings: SettingsStore
    get() = single(SettingsStore::class.java) { ctx -> SettingsStore(ctx) { ReminderScheduler(ctx).apply(it) } }
