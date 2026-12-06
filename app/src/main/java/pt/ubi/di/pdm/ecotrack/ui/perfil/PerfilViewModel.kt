package pt.ubi.di.pdm.ecotrack.ui.perfil

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import pt.ubi.di.pdm.ecotrack.auth.AuthRepository
import pt.ubi.di.pdm.ecotrack.data.ActionRepository
import pt.ubi.di.pdm.ecotrack.data.SyncSummary
import pt.ubi.di.pdm.ecotrack.domain.Impact
import pt.ubi.di.pdm.ecotrack.settings.Settings
import pt.ubi.di.pdm.ecotrack.settings.SettingsStore
import pt.ubi.di.pdm.ecotrack.ui.sync.SyncBannerKind
import pt.ubi.di.pdm.ecotrack.ui.sync.syncBanner

/** A frase da linha "Sincronização". */
sealed interface SyncLine {
    data class Synced(val lastPullAt: Long?) : SyncLine
    data class Pending(val count: Int, val offline: Boolean) : SyncLine
    data class Attention(val count: Int) : SyncLine
    data object AuthRequired : SyncLine
}

data class PerfilUiState(
    val name: String,
    val level: Int,
    val xpInLevel: Int,
    val settings: Settings,
    val sync: SyncLine,
)

internal fun syncLine(summary: SyncSummary, online: Boolean): SyncLine {
    val banner = syncBanner(summary, online) ?: return SyncLine.Synced(summary.lastPullAt)
    return when (banner.kind) {
        SyncBannerKind.AUTH_REQUIRED -> SyncLine.AuthRequired
        SyncBannerKind.NEEDS_ATTENTION -> SyncLine.Attention(banner.count)
        SyncBannerKind.OFFLINE -> SyncLine.Pending(banner.count, offline = true)
        SyncBannerKind.SERVER_UNAVAILABLE, SyncBannerKind.SYNCING -> SyncLine.Pending(banner.count, offline = false)
    }
}

class PerfilViewModel(
    auth: AuthRepository,
    repository: ActionRepository,
    private val settings: SettingsStore,
    online: Flow<Boolean>,
) : ViewModel() {
    val exit = SessionExit(auth, repository, viewModelScope)

    val state: StateFlow<PerfilUiState?> = combine(
        auth.session, repository.observeActions(), settings.state, repository.observeSyncSummary(), online,
    ) { session, actions, s, summary, isOnline ->
        val xp = actions.sumOf { it.xp }
        PerfilUiState(session?.name.orEmpty(), Impact.level(xp), Impact.xpInLevel(xp), s, syncLine(summary, isOnline))
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun setNotifications(on: Boolean) = settings.update { it.copy(notificationsEnabled = on) }
    fun setDailyReminder(on: Boolean) = settings.update { it.copy(dailyReminder = on) }
    fun setWeeklyGoal(goal: Int) = settings.update { it.copy(weeklyGoal = goal) }
}
