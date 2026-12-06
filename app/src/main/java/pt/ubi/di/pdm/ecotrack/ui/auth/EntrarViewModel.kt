package pt.ubi.di.pdm.ecotrack.ui.auth

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import pt.ubi.di.pdm.ecotrack.auth.AuthError
import pt.ubi.di.pdm.ecotrack.auth.AuthRepository
import pt.ubi.di.pdm.ecotrack.auth.AuthResult
import pt.ubi.di.pdm.ecotrack.auth.AuthRules

enum class EntrarError { WRONG_CREDENTIALS, UNAVAILABLE }

/** Resultado de "Esqueci-me da palavra-passe", mostrado uma vez e consumido por [EntrarViewModel.resetShown]. */
enum class ResetMessage { EMAIL_FIRST, SENT, DEMO, SERVER }

data class EntrarUiState(
    val email: String = "",
    val password: String = "",
    val loading: Boolean = false,
    val error: EntrarError? = null,
    val done: Boolean = false,
    val resetting: Boolean = false,
    val reset: ResetMessage? = null,
) {
    val canSubmit: Boolean get() = !loading && email.isNotBlank() && password.isNotEmpty()
}

class EntrarViewModel(private val auth: AuthRepository, private val cloudEnabled: Boolean = false) : ViewModel() {
    private val _state = MutableStateFlow(EntrarUiState())
    val state: StateFlow<EntrarUiState> = _state.asStateFlow()

    // Igualdade = eco do ecrã ao restaurar o texto: não apaga o erro nem mexe no estado.
    fun setEmail(text: String) = _state.update { if (it.email == text) it else it.copy(email = text, error = null) }
    fun setPassword(text: String) =
        _state.update { if (it.password == text) it else it.copy(password = text, error = null) }

    fun submit() {
        val s = _state.value
        if (!s.canSubmit) return
        _state.update { it.copy(loading = true, error = null) }
        viewModelScope.launch {
            try {
                val result = auth.signIn(s.email, s.password)
                _state.update {
                    when (result) {
                        AuthResult.Success -> it.copy(done = true)
                        is AuthResult.Failure -> it.copy(
                            error = if (result.error == AuthError.UNAVAILABLE) EntrarError.UNAVAILABLE
                            else EntrarError.WRONG_CREDENTIALS,
                        )
                    }
                }
            } finally {
                _state.update { it.copy(loading = false) }
            }
        }
    }

    fun resetPassword() {
        val s = _state.value
        if (s.resetting) return
        if (!AuthRules.isValidEmail(s.email)) {
            _state.update { it.copy(reset = ResetMessage.EMAIL_FIRST) }
            return
        }
        _state.update { it.copy(resetting = true, reset = null) }
        viewModelScope.launch {
            val message = try {
                when (val r = auth.sendPasswordReset(s.email)) {
                    AuthResult.Success -> ResetMessage.SENT
                    is AuthResult.Failure -> when {
                        r.error == AuthError.INVALID_EMAIL -> ResetMessage.EMAIL_FIRST
                        cloudEnabled -> ResetMessage.SERVER
                        else -> ResetMessage.DEMO
                    }
                }
            } finally {
                _state.update { it.copy(resetting = false) }
            }
            _state.update { it.copy(reset = message) }
        }
    }

    fun resetShown() = _state.update { it.copy(reset = null) }
}
