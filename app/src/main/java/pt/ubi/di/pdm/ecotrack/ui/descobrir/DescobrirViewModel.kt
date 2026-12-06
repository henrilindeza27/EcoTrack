package pt.ubi.di.pdm.ecotrack.ui.descobrir

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import pt.ubi.di.pdm.ecotrack.discover.CacheState
import pt.ubi.di.pdm.ecotrack.discover.CachedStore
import pt.ubi.di.pdm.ecotrack.discover.DiscoverData
import pt.ubi.di.pdm.ecotrack.discover.Notice
import pt.ubi.di.pdm.ecotrack.discover.RelativeTime
import pt.ubi.di.pdm.ecotrack.discover.ScreenMode
import pt.ubi.di.pdm.ecotrack.discover.notice
import pt.ubi.di.pdm.ecotrack.discover.relativeTime
import pt.ubi.di.pdm.ecotrack.discover.screenMode
import java.time.ZoneId

enum class DiscoverFilter { DICAS, AR }

/** `updated` null = sem dados. `fresh` = acabaram de chegar do remoto (rodapé sem "dados em cache"). */
data class DescobrirUiState(
    val filter: DiscoverFilter = DiscoverFilter.DICAS,
    val mode: ScreenMode = ScreenMode.LOADING,
    val data: DiscoverData? = null,
    /** Indicador discreto de atualização. */
    val refreshing: Boolean = false,
    val notice: Notice? = null,
    val updated: RelativeTime? = null,
    val fresh: Boolean = false,
)

class DescobrirViewModel(
    private val store: CachedStore<DiscoverData>,
    online: Flow<Boolean>,
    private val clock: () -> Long = System::currentTimeMillis,
    private val zone: ZoneId = ZoneId.systemDefault(),
) : ViewModel() {
    private val filter = MutableStateFlow(DiscoverFilter.DICAS)

    val state: StateFlow<DescobrirUiState> = combine(store.state, online, filter, ::build)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), build(store.state.value, true, DiscoverFilter.DICAS))

    init {
        // A cache aparece logo; o remoto nunca bloqueia o ecrã.
        viewModelScope.launch { store.refreshIfStale() }
    }

    fun setFilter(value: DiscoverFilter) {
        filter.value = value
    }

    fun retry() {
        viewModelScope.launch { store.refresh() }
    }

    private fun build(cache: CacheState<DiscoverData>, online: Boolean, filter: DiscoverFilter) = DescobrirUiState(
        filter = filter,
        mode = screenMode(cache),
        data = cache.data,
        refreshing = cache.refreshing,
        notice = notice(cache, online),
        updated = cache.fetchedAt?.let { relativeTime(clock(), it, zone) },
        fresh = cache.justFetched,
    )
}
