package pt.ubi.di.pdm.ecotrack.ui.inicio

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import pt.ubi.di.pdm.ecotrack.data.ActionRepository
import pt.ubi.di.pdm.ecotrack.domain.Medal
import pt.ubi.di.pdm.ecotrack.domain.Progress
import pt.ubi.di.pdm.ecotrack.domain.SyncState
import java.time.Clock
import java.time.LocalDate

sealed interface AcaoRegistadaUiState {
    data object Loading : AcaoRegistadaUiState

    /** Id inválido ou ação apagada: o ecrã volta ao início. */
    data object NotFound : AcaoRegistadaUiState

    data class Ready(
        val xp: Int,
        val co2Kg: Double,
        val waterL: Double,
        val syncState: SyncState,
        val streak: Int,
        /** O streak atual passou a ser o melhor de sempre graças a esta ação. */
        val newRecord: Boolean,
        /** Primeira medalha que esta ação desbloqueou. */
        val unlockedMedal: Medal?,
    ) : AcaoRegistadaUiState
}

class AcaoRegistadaViewModel(
    repository: ActionRepository,
    private val actionId: String,
    private val clock: Clock = Clock.systemDefaultZone(),
) : ViewModel() {
    val state: StateFlow<AcaoRegistadaUiState> = repository.observeActions().map { all ->
        val actions = Progress.live(all)
        val action = actions.firstOrNull { it.id == actionId } ?: return@map AcaoRegistadaUiState.NotFound
        val zone = clock.zone
        val today = LocalDate.now(clock)
        val without = actions.filter { it.id != actionId }
        val streak = Progress.currentStreak(actions, today, zone)
        val before = Progress.unlockedMedals(without, zone)
        AcaoRegistadaUiState.Ready(
            xp = action.xp,
            co2Kg = action.co2Kg,
            waterL = action.waterL,
            syncState = action.syncState,
            streak = streak,
            // Um streak de 1 dia não é "recorde" que valha a pena celebrar.
            newRecord = streak >= 2 && streak > Progress.bestStreak(without, zone),
            unlockedMedal = Medal.entries.firstOrNull { it in Progress.unlockedMedals(actions, zone) && it !in before },
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), AcaoRegistadaUiState.Loading)
}
