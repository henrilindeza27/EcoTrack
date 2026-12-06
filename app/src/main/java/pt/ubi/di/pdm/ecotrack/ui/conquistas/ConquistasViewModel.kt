package pt.ubi.di.pdm.ecotrack.ui.conquistas

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import pt.ubi.di.pdm.ecotrack.data.ActionRepository
import pt.ubi.di.pdm.ecotrack.domain.Medal
import pt.ubi.di.pdm.ecotrack.domain.Progress
import java.time.Clock
import java.time.LocalDate

data class MedalUi(val medal: Medal, val unlocked: Boolean)

data class ConquistasUiState(
    val level: Int = 1,
    val xpInLevel: Int = 0,
    val streak: Int = 0,
    val bestStreak: Int = 0,
    /** As 9 medalhas, pela ordem do enum. */
    val medals: List<MedalUi> = Medal.entries.map { MedalUi(it, false) },
)

class ConquistasViewModel(
    repository: ActionRepository,
    private val clock: Clock = Clock.systemDefaultZone(),
) : ViewModel() {
    val state: StateFlow<ConquistasUiState> = repository.observeActions().map { all ->
        val actions = Progress.live(all)
        val zone = clock.zone
        val unlocked = Progress.unlockedMedals(actions, zone)
        ConquistasUiState(
            level = Progress.level(actions),
            xpInLevel = Progress.xpInLevel(actions),
            streak = Progress.currentStreak(actions, LocalDate.now(clock), zone),
            bestStreak = Progress.bestStreak(actions, zone),
            medals = Medal.entries.map { MedalUi(it, it in unlocked) },
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ConquistasUiState())
}
