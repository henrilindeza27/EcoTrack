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
import pt.ubi.di.pdm.ecotrack.community.AddFriendResult
import pt.ubi.di.pdm.ecotrack.community.CommunityApi
import pt.ubi.di.pdm.ecotrack.community.RankEntry
import pt.ubi.di.pdm.ecotrack.community.RankScope
import pt.ubi.di.pdm.ecotrack.community.weekCo2
import pt.ubi.di.pdm.ecotrack.data.ActionRepository
import pt.ubi.di.pdm.ecotrack.discover.CacheState
import pt.ubi.di.pdm.ecotrack.discover.CachedStore
import pt.ubi.di.pdm.ecotrack.discover.Notice
import pt.ubi.di.pdm.ecotrack.discover.ScreenMode
import pt.ubi.di.pdm.ecotrack.discover.notice
import pt.ubi.di.pdm.ecotrack.discover.screenMode
import java.time.ZoneId

/**
 * `isMe`: o nome a mostrar ("Tu") e a foto vêm da UI. `photo`: base64 de outra pessoa, ou null.
 * `id`: conta da pessoa (para remover um amigo), ou null.
 */
data class RankRow(
    val position: Int,
    val name: String,
    val co2Kg: Double,
    val isMe: Boolean,
    val photo: String? = null,
    val id: String? = null,
)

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
    /** Amigos: código, adicionar e remover. null nos testes que só olham para o ranking. */
    private val friends: CommunityApi? = null,
) : ViewModel() {
    private val scope = MutableStateFlow(RankScope.AMIGOS)

    private val _friendCode = MutableStateFlow<String?>(null)

    /** O meu código de amigo; null enquanto carrega ou sem ligação. */
    val friendCode: StateFlow<String?> = _friendCode

    @OptIn(ExperimentalCoroutinesApi::class)
    val state: StateFlow<ComunidadeUiState> = scope.flatMapLatest { sc ->
        combine(stores(sc).state, actions.observeActions(), online) { cache, list, isOnline ->
            build(sc, cache, weekCo2(list, clock(), zone), isOnline)
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ComunidadeUiState())

    init {
        refresh(force = false)
        loadFriendCode()
    }

    fun loadFriendCode() {
        if (_friendCode.value != null) return
        viewModelScope.launch { _friendCode.value = friends?.myFriendCode() }
    }

    /** Adiciona e, se correr bem, mostra os Amigos atualizados. */
    fun addFriend(code: String, onResult: (AddFriendResult) -> Unit) {
        viewModelScope.launch {
            val result = friends?.addFriend(code) ?: AddFriendResult.FAILED
            onResult(result)
            if (result == AddFriendResult.ADDED) {
                scope.value = RankScope.AMIGOS
                stores(RankScope.AMIGOS).refresh()
            }
        }
    }

    fun removeFriend(id: String, onResult: (Boolean) -> Unit) {
        viewModelScope.launch {
            val ok = friends?.removeFriend(id) ?: false
            onResult(ok)
            if (ok) stores(RankScope.AMIGOS).refresh()
        }
    }

    fun setScope(value: RankScope) {
        scope.value = value
        refresh(force = false)
    }

    fun retry() = refresh(force = true)

    private fun refresh(force: Boolean) {
        val store = stores(scope.value)
        // Amigos atualiza sempre ao abrir: quem me adiciona deve aparecer logo, não ao fim de uma hora.
        val always = force || scope.value == RankScope.AMIGOS
        viewModelScope.launch { if (always) store.refresh() else store.refreshIfStale() }
    }

    private fun build(sc: RankScope, cache: CacheState<List<RankEntry>>, myCo2: Double, online: Boolean): ComunidadeUiState {
        val mode = screenMode(cache)
        // O utilizador entra uma só vez; em empate fica depois das outras pessoas.
        val ranked = (cache.data.orEmpty().map { RankRow(0, it.name, it.co2Kg, false, it.photo, it.id) } + RankRow(0, "", myCo2, true))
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
