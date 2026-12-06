package pt.ubi.di.pdm.ecotrack.ui.historico

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import pt.ubi.di.pdm.ecotrack.data.ActionRepository
import pt.ubi.di.pdm.ecotrack.domain.ActionType
import pt.ubi.di.pdm.ecotrack.domain.Category
import pt.ubi.di.pdm.ecotrack.domain.SyncState
import pt.ubi.di.pdm.ecotrack.ui.sync.SyncBanner
import pt.ubi.di.pdm.ecotrack.ui.sync.syncBanner
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime

enum class RelativeDay { TODAY, YESTERDAY, OTHER }

fun relativeDay(date: LocalDate, today: LocalDate): RelativeDay = when (date) {
    today -> RelativeDay.TODAY
    today.minusDays(1) -> RelativeDay.YESTERDAY
    else -> RelativeDay.OTHER
}

sealed interface HistoricoItem {
    /** Chave estável para o DiffUtil. */
    val key: String

    data class Header(val date: LocalDate, val relative: RelativeDay) : HistoricoItem {
        override val key get() = "h$date"
    }

    data class Row(
        val id: String,
        val type: ActionType,
        val quantity: Double,
        val co2Kg: Double,
        val waterL: Double,
        val time: LocalTime,
        val syncState: SyncState,
    ) : HistoricoItem {
        override val key get() = "r$id"
    }
}

enum class HistoricoEmpty {
    /** Nunca houve download e não há ligação. */
    NEVER_SYNCED_OFFLINE,
    NO_ACTIONS,
    FILTER_EMPTY,
}

data class HistoricoUiState(
    val loaded: Boolean = false,
    val filter: Category? = null,
    val items: List<HistoricoItem> = emptyList(),
    val empty: HistoricoEmpty? = null,
    val banner: SyncBanner? = null,
)

class HistoricoViewModel(
    private val repository: ActionRepository,
    online: Flow<Boolean>,
    private val clock: Clock = Clock.systemDefaultZone(),
) : ViewModel() {
    private val filter = MutableStateFlow<Category?>(null)

    val state: StateFlow<HistoricoUiState> = combine(
        repository.observeActions(), repository.observeSyncSummary(), online, filter,
    ) { actions, summary, isOnline, category ->
        val visible = actions.filter { !it.deleted }
        val shown = if (category == null) visible else visible.filter { it.type.category == category }
        val zone = clock.zone
        val today = LocalDate.now(clock)
        val items = buildList {
            var lastDay: LocalDate? = null
            shown.sortedByDescending { it.occurredAt }.forEach { a ->
                val at = Instant.ofEpochMilli(a.occurredAt).atZone(zone)
                if (at.toLocalDate() != lastDay) {
                    lastDay = at.toLocalDate()
                    add(HistoricoItem.Header(lastDay!!, relativeDay(lastDay!!, today)))
                }
                add(HistoricoItem.Row(a.id, a.type, a.quantity, a.co2Kg, a.waterL, at.toLocalTime(), a.syncState))
            }
        }
        val empty = when {
            shown.isNotEmpty() -> null
            visible.isNotEmpty() -> HistoricoEmpty.FILTER_EMPTY
            summary.lastPullAt == null && !isOnline -> HistoricoEmpty.NEVER_SYNCED_OFFLINE
            else -> HistoricoEmpty.NO_ACTIONS
        }
        HistoricoUiState(true, category, items, empty, syncBanner(summary, isOnline))
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), HistoricoUiState())

    fun setFilter(category: Category?) {
        filter.value = category
    }

    fun delete(id: String) {
        viewModelScope.launch { repository.delete(id) }
    }
}
