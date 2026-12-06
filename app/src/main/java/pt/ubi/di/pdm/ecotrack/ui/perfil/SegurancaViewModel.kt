package pt.ubi.di.pdm.ecotrack.ui.perfil

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import pt.ubi.di.pdm.ecotrack.auth.AuthError
import pt.ubi.di.pdm.ecotrack.auth.AuthRepository
import pt.ubi.di.pdm.ecotrack.auth.AuthResult
import pt.ubi.di.pdm.ecotrack.data.ActionRepository

sealed interface PasswordState {
    data object Idle : PasswordState
    data object Working : PasswordState
    data object Done : PasswordState
    data class Failed(val error: AuthError) : PasswordState
}

class SegurancaViewModel(
    private val auth: AuthRepository,
    private val repository: ActionRepository,
) : ViewModel() {
    val exit = SessionExit(auth, repository, viewModelScope)

    private val _password = MutableStateFlow<PasswordState>(PasswordState.Idle)
    val password: StateFlow<PasswordState> = _password.asStateFlow()

    fun changePassword(current: String, new: String) {
        if (_password.value == PasswordState.Working) return
        _password.value = PasswordState.Working
        viewModelScope.launch {
            _password.value = when (val r = auth.changePassword(current, new)) {
                AuthResult.Success -> PasswordState.Done
                is AuthResult.Failure -> PasswordState.Failed(r.error)
            }
        }
    }

    fun passwordDialogClosed() {
        _password.value = PasswordState.Idle
    }

    /** CSV com as ações locais, pronto a partilhar. */
    suspend fun exportCsv(): String = actionsCsv(repository.observeActions().first())
}
