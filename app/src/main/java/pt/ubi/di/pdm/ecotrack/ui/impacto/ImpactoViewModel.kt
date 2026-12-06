package pt.ubi.di.pdm.ecotrack.ui.impacto

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import pt.ubi.di.pdm.ecotrack.data.ActionRepository
import pt.ubi.di.pdm.ecotrack.domain.DateRange
import pt.ubi.di.pdm.ecotrack.domain.Period
import pt.ubi.di.pdm.ecotrack.domain.Progress
import java.time.Clock
import java.time.LocalDate

data class ImpactBar(val range: DateRange, val co2Kg: Double)

data class ImpactoUiState(
    val period: Period = Period.WEEK,
    val co2Kg: Double = 0.0,
    val waterL: Double = 0.0,
    val vegMeals: Int = 0,
    val vegCo2Kg: Double = 0.0,
    /** Só em Semana e Mês, e só se o período anterior tiver CO2. */
    val changePercent: Int? = null,
    val bars: List<ImpactBar> = emptyList(),
) {
    val hasBarData get() = bars.any { it.co2Kg > 0.0 }
}

class ImpactoViewModel(
    repository: ActionRepository,
    private val clock: Clock = Clock.systemDefaultZone(),
) : ViewModel() {
    private val period = MutableStateFlow(Period.WEEK)

    val state: StateFlow<ImpactoUiState> = combine(repository.observeActions(), period) { all, p ->
        val actions = Progress.live(all)
        val zone = clock.zone
        val today = LocalDate.now(clock)
        val totals = Progress.totals(actions, Progress.periodRange(p, today), zone)
        val previous = Progress.previousRange(p, today)?.let { Progress.totals(actions, it, zone).co2Kg }
        val ranges = Progress.barRanges(p, today)
        ImpactoUiState(
            period = p,
            co2Kg = totals.co2Kg,
            waterL = totals.waterL,
            vegMeals = totals.vegMeals,
            vegCo2Kg = totals.vegCo2Kg,
            changePercent = previous?.let { Progress.changePercent(totals.co2Kg, it) },
            bars = ranges.zip(Progress.co2PerRange(actions, ranges, zone)) { r, v -> ImpactBar(r, v) },
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ImpactoUiState())

    fun select(p: Period) {
        period.value = p
    }
}
