package pt.ubi.di.pdm.ecotrack.ui.perfil

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import pt.ubi.di.pdm.ecotrack.data.ActionRepository
import pt.ubi.di.pdm.ecotrack.reminders.ReminderMessage
import pt.ubi.di.pdm.ecotrack.reminders.messageFor
import pt.ubi.di.pdm.ecotrack.settings.Settings
import pt.ubi.di.pdm.ecotrack.settings.SettingsStore
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

data class LembretesUiState(val settings: Settings, val preview: ReminderMessage)

class LembretesViewModel(
    private val settings: SettingsStore,
    repository: ActionRepository,
) : ViewModel() {
    val state: StateFlow<LembretesUiState> = combine(settings.state, repository.observeActions()) { s, actions ->
        val zone = ZoneId.systemDefault()
        val days = actions.map { Instant.ofEpochMilli(it.occurredAt).atZone(zone).toLocalDate() }.toSet()
        LembretesUiState(s, messageFor(s, LocalDate.now(zone), days))
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), LembretesUiState(settings.state.value, ReminderMessage.Simple))

    fun setDailyReminder(on: Boolean) = settings.update { it.copy(dailyReminder = on) }
    fun setTime(hour: Int, minute: Int) = settings.update { it.copy(reminderHour = hour, reminderMinute = minute) }
    fun setDays(days: Set<DayOfWeek>) = settings.update { it.copy(reminderDays = days) }
    fun setWifiOnly(on: Boolean) = settings.update { it.copy(wifiOnly = on) }
    fun setStreakAlert(on: Boolean) = settings.update { it.copy(streakAlert = on) }
}
