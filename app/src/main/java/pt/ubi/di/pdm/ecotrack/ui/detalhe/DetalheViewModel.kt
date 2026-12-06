package pt.ubi.di.pdm.ecotrack.ui.detalhe

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import pt.ubi.di.pdm.ecotrack.data.ActionRepository
import pt.ubi.di.pdm.ecotrack.data.local.ActionEntity
import pt.ubi.di.pdm.ecotrack.data.local.OpError
import pt.ubi.di.pdm.ecotrack.data.local.OpState
import pt.ubi.di.pdm.ecotrack.data.local.OpType
import pt.ubi.di.pdm.ecotrack.data.local.PendingOpEntity
import pt.ubi.di.pdm.ecotrack.data.remote.RemoteAction

enum class AttentionKind { CONFLICT_EDIT, CONFLICT_DELETE, NOT_FOUND, INVALID }

data class AttentionPanel(
    val kind: AttentionKind,
    val errorMessage: String?,
    /** Só no conflito de edição: a versão do servidor para comparar. */
    val serverCopy: RemoteAction?,
)

sealed interface DetalheUiState {
    data object Loading : DetalheUiState

    /** Apagada ou inexistente. [byUser] = fomos nós que a apagámos (não se avisa). */
    data class Gone(val byUser: Boolean) : DetalheUiState

    data class Content(val action: ActionEntity, val attention: AttentionPanel?) : DetalheUiState
}

internal fun attentionPanel(op: PendingOpEntity?): AttentionPanel? {
    if (op == null || op.state != OpState.NEEDS_ATTENTION) return null
    val kind = when (op.errorKind) {
        OpError.CONFLICT -> if (op.type == OpType.DELETE) AttentionKind.CONFLICT_DELETE else AttentionKind.CONFLICT_EDIT
        OpError.NOT_FOUND -> AttentionKind.NOT_FOUND
        OpError.INVALID -> AttentionKind.INVALID
        null -> return null
    }
    return AttentionPanel(kind, op.errorMessage, op.serverCopy)
}

class DetalheViewModel(
    private val repository: ActionRepository,
    private val actionId: String,
) : ViewModel() {
    private val deletedByUser = MutableStateFlow(false)

    val state: StateFlow<DetalheUiState> = combine(
        repository.observeAction(actionId), repository.observeAttention(actionId), deletedByUser,
    ) { action, op, byUser ->
        if (action == null) DetalheUiState.Gone(byUser) else DetalheUiState.Content(action, attentionPanel(op))
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), DetalheUiState.Loading)

    fun delete() {
        deletedByUser.value = true
        viewModelScope.launch { repository.delete(actionId) }
    }

    fun keepMine() {
        viewModelScope.launch { repository.keepMine(actionId) }
    }

    fun useServer() {
        viewModelScope.launch { repository.useServer(actionId) }
    }
}
