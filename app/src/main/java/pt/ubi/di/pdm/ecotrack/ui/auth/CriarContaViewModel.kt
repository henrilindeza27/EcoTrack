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

enum class EmailError { INVALID, TAKEN }

/** Os erros inline só aparecem depois de o utilizador sair do campo (`*Touched`). */
data class CriarContaUiState(
    val name: String = "",
    val email: String = "",
    val password: String = "",
    val accepted: Boolean = false,
    val nameTouched: Boolean = false,
    val emailTouched: Boolean = false,
    val passwordTouched: Boolean = false,
    /** Email que o repositório recusou por já existir; o erro some quando o email muda. */
    val takenEmail: String? = null,
    val loading: Boolean = false,
    val unavailable: Boolean = false,
    val done: Boolean = false,
) {
    private val nameValid get() = name.isNotBlank()
    private val emailValid get() = AuthRules.isValidEmail(email)
    private val passwordValid get() = AuthRules.isValidPassword(password)

    val nameError: Boolean get() = nameTouched && !nameValid
    val emailError: EmailError?
        get() = when {
            takenEmail != null && email == takenEmail -> EmailError.TAKEN
            emailTouched && !emailValid -> EmailError.INVALID
            else -> null
        }
    val passwordError: Boolean get() = passwordTouched && !passwordValid

    val canSubmit: Boolean
        get() = !loading && nameValid && emailValid && passwordValid && accepted && emailError != EmailError.TAKEN
}

class CriarContaViewModel(private val auth: AuthRepository) : ViewModel() {
    private val _state = MutableStateFlow(CriarContaUiState())
    val state: StateFlow<CriarContaUiState> = _state.asStateFlow()

    // Igualdade = eco do ecrã ao restaurar o texto: não mexe no estado.
    fun setName(text: String) = _state.update { if (it.name == text) it else it.copy(name = text, unavailable = false) }
    fun setEmail(text: String) =
        _state.update { if (it.email == text) it else it.copy(email = text, unavailable = false) }
    fun setPassword(text: String) =
        _state.update { if (it.password == text) it else it.copy(password = text, unavailable = false) }
    fun setAccepted(value: Boolean) = _state.update { it.copy(accepted = value) }

    fun touchName() = _state.update { it.copy(nameTouched = true) }
    fun touchEmail() = _state.update { it.copy(emailTouched = true) }
    fun touchPassword() = _state.update { it.copy(passwordTouched = true) }

    fun submit() {
        val s = _state.value
        if (!s.canSubmit) return
        _state.update { it.copy(loading = true, unavailable = false) }
        viewModelScope.launch {
            try {
                val result = auth.signUp(s.name, s.email, s.password)
                _state.update {
                    when (result) {
                        AuthResult.Success -> it.copy(done = true)
                        is AuthResult.Failure -> when (result.error) {
                            AuthError.EMAIL_TAKEN -> it.copy(takenEmail = s.email)
                            AuthError.INVALID_EMAIL -> it.copy(emailTouched = true)
                            AuthError.INVALID_NAME -> it.copy(nameTouched = true)
                            AuthError.WEAK_PASSWORD -> it.copy(passwordTouched = true)
                            AuthError.UNAVAILABLE, AuthError.WRONG_CREDENTIALS, AuthError.REAUTH_REQUIRED ->
                                it.copy(unavailable = true)
                        }
                    }
                }
            } finally {
                _state.update { it.copy(loading = false) }
            }
        }
    }
}
