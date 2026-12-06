package pt.ubi.di.pdm.ecotrack.ui.comunidade

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import pt.ubi.di.pdm.ecotrack.community.RankEntry
import pt.ubi.di.pdm.ecotrack.community.RankScope
import pt.ubi.di.pdm.ecotrack.data.ActionRepository
import pt.ubi.di.pdm.ecotrack.data.local.ActionEntity
import pt.ubi.di.pdm.ecotrack.discover.CacheState
import pt.ubi.di.pdm.ecotrack.discover.CachedStore
import pt.ubi.di.pdm.ecotrack.discover.Notice
import pt.ubi.di.pdm.ecotrack.discover.ScreenMode
import pt.ubi.di.pdm.ecotrack.discover.notice
import pt.ubi.di.pdm.ecotrack.discover.screenMode
import java.time.DayOfWeek
import java.time.Instant
import java.time.ZoneId
import java.time.temporal.TemporalAdjusters

/** `isMe`: o nome a mostrar ("Tu") é texto da UI. */
data class RankRow(val position: Int, val name: String, val co2Kg: Double, val isMe: Boolean)

enum class RankChip { SYNCED, CACHED, OFFLINE, REFRESHING }

data class ComunidadeUiState(
    val scope: RankScope = RankScope.AMIGOS,
    val mode: ScreenMode = ScreenMode.LOADING,
    /** Os 3 primeiros, por ordem de posição. */
    val podium: List<RankRow> = emptyList(),
    /** Do 4.º em diante. */
    val rest: List<RankRow> = emptyList(),
    /** null quando não há dados nem atualização em curso. */
    val chip: RankChip? = RankChip.REFRESHING,
    val notice: Notice? = null,
)

class ComunidadeViewModel(
    private val stores: (RankScope) -> CachedStore<List<RankEntry>>,
    actions: ActionRepository,
    online: Flow<Boolean>,
    private val clock: () -> Long = System::currentTimeMillis,
    private val zone: ZoneId = ZoneId.systemDefault(),
) : ViewModel() {
    private val scope = MutableStateFlow(RankScope.AMIGOS)

    @OptIn(ExperimentalCoroutinesApi::class)
    val state: StateFlow<ComunidadeUiState> = scope.flatMapLatest { sc ->
        combine(stores(sc).state, actions.observeActions(), online) { cache, list, isOnline ->
            build(sc, cache, myWeekCo2(list), isOnline)
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ComunidadeUiState())

    init {
        refresh(force = false)
    }

    fun setScope(value: RankScope) {
        scope.value = value
        refresh(force = false)
    }

    fun retry() = refresh(force = true)

    private fun refresh(force: Boolean) {
        val store = stores(scope.value)
        viewModelScope.launch { if (force) store.refresh() else store.refreshIfStale() }
    }

    /** CO2 das ações de segunda a domingo da semana atual (fuso do dispositivo). */
    private fun myWeekCo2(list: List<ActionEntity>): Double {
        val start = Instant.ofEpochMilli(clock()).atZone(zone).toLocalDate()
            .with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)).atStartOfDay(zone)
        val from = start.toInstant().toEpochMilli()
        val to = start.plusWeeks(1).toInstant().toEpochMilli()
        return list.filter { !it.deleted && it.occurredAt in from until to }.sumOf { it.co2Kg }
    }

    private fun build(sc: RankScope, cache: CacheState<List<RankEntry>>, myCo2: Double, online: Boolean): ComunidadeUiState {
        val mode = screenMode(cache)
        // O utilizador entra uma só vez; em empate fica depois das outras pessoas.
        val ranked = (cache.data.orEmpty().map { RankRow(0, it.name, it.co2Kg, false) } + RankRow(0, "", myCo2, true))
            .sortedWith(compareByDescending<RankRow> { it.co2Kg }.thenBy { it.isMe })
            .mapIndexed { i, row -> row.copy(position = i + 1) }
        val rows = if (mode == ScreenMode.CONTENT) ranked else emptyList()
        val chip = when {
            cache.refreshing -> RankChip.REFRESHING
            mode != ScreenMode.CONTENT -> null
            !online -> RankChip.OFFLINE
            cache.justFetched -> RankChip.SYNCED
            else -> RankChip.CACHED
        }
        return ComunidadeUiState(sc, mode, rows.take(3), rows.drop(3), chip, notice(cache, online))
    }
}
