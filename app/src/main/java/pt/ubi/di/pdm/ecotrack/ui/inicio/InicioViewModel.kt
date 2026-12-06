package pt.ubi.di.pdm.ecotrack.ui.inicio

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import pt.ubi.di.pdm.ecotrack.data.ActionRepository
import pt.ubi.di.pdm.ecotrack.data.local.ActionEntity
import pt.ubi.di.pdm.ecotrack.domain.ActionType
import pt.ubi.di.pdm.ecotrack.domain.DateRange
import pt.ubi.di.pdm.ecotrack.domain.Period
import pt.ubi.di.pdm.ecotrack.domain.Progress
import pt.ubi.di.pdm.ecotrack.ui.impacto.ImpactBar
import pt.ubi.di.pdm.ecotrack.ui.sync.SyncBanner
import pt.ubi.di.pdm.ecotrack.ui.sync.syncBanner
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.LocalDate

/** "há 5 min", "há 2 h", "ontem" ou uma data. */
sealed interface RelativeTime {
    data class Minutes(val n: Int) : RelativeTime
    data class Hours(val n: Int) : RelativeTime
    data object Yesterday : RelativeTime
    data class Date(val date: LocalDate) : RelativeTime
}

fun relativeTime(occurredAt: Long, clock: Clock): RelativeTime {
    val zone = clock.zone
    val at = Instant.ofEpochMilli(occurredAt).atZone(zone)
    val today = LocalDate.now(clock)
    val date = at.toLocalDate()
    return when {
        date == today.minusDays(1) -> RelativeTime.Yesterday
        date != today -> RelativeTime.Date(date)
        else -> {
            val minutes = Duration.between(at.toInstant(), clock.instant()).toMinutes().coerceAtLeast(1).toInt()
            if (minutes < 60) RelativeTime.Minutes(minutes) else RelativeTime.Hours(minutes / 60)
        }
    }
}

data class RecentAction(
    val id: String,
    val type: ActionType,
    val quantity: Double,
    val co2Kg: Double,
    val waterL: Double,
    val time: RelativeTime,
)

data class InicioUiState(
    val initial: String = "",
    val banner: SyncBanner? = null,
    val streak: Int = 0,
    /** Segunda a domingo. */
    val week: List<Boolean> = List(7) { false },
    val level: Int = 1,
    val xpInLevel: Int = 0,
    val todayCo2Kg: Double = 0.0,
    val todayWaterL: Double = 0.0,
    val weekCo2Kg: Double = 0.0,
    val weekChangePercent: Int? = null,
    /** CO2 de segunda a domingo (gráfico do tablet). */
    val weekBars: List<ImpactBar> = emptyList(),
    /** Até [MAX_RECENT], mais recentes primeiro; o telemóvel mostra os primeiros [PHONE_RECENT]. */
    val recent: List<RecentAction> = emptyList(),
) {
    companion object {
        const val MAX_RECENT = 4
        const val PHONE_RECENT = 3
    }
}

class InicioViewModel(
    repository: ActionRepository,
    userName: Flow<String?>,
    online: Flow<Boolean>,
    private val clock: Clock = Clock.systemDefaultZone(),
) : ViewModel() {
    val state: StateFlow<InicioUiState> = combine(
        repository.observeActions(), repository.observeSyncSummary(), online, userName,
    ) { all, summary, isOnline, name ->
        val actions = Progress.live(all)
        val zone = clock.zone
        val today = LocalDate.now(clock)
        val todayTotals = Progress.totals(actions, DateRange(today, today.plusDays(1)), zone)
        val week = Progress.periodRange(Period.WEEK, today)!!
        val weekCo2 = Progress.totals(actions, week, zone).co2Kg
        val prevWeekCo2 = Progress.totals(actions, Progress.previousRange(Period.WEEK, today)!!, zone).co2Kg
        InicioUiState(
            initial = name?.trim()?.firstOrNull()?.uppercase().orEmpty(),
            banner = syncBanner(summary, isOnline),
            streak = Progress.currentStreak(actions, today, zone),
            week = Progress.weekDays(actions, today, zone),
            level = Progress.level(actions),
            xpInLevel = Progress.xpInLevel(actions),
            todayCo2Kg = todayTotals.co2Kg,
            todayWaterL = todayTotals.waterL,
            weekCo2Kg = weekCo2,
            weekChangePercent = Progress.changePercent(weekCo2, prevWeekCo2),
            weekBars = Progress.co2PerDay(actions, week, zone).mapIndexed { i, v ->
                ImpactBar(DateRange(week.from.plusDays(i.toLong()), week.from.plusDays(i + 1L)), v)
            },
            recent = actions.sortedByDescending(ActionEntity::occurredAt).take(InicioUiState.MAX_RECENT).map {
                RecentAction(it.id, it.type, it.quantity, it.co2Kg, it.waterL, relativeTime(it.occurredAt, clock))
            },
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), InicioUiState())
}
