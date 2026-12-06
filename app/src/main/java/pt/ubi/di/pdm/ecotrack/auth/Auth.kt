package pt.ubi.di.pdm.ecotrack.auth

import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONObject
import java.security.MessageDigest
import java.util.UUID

data class Session(val userId: String, val name: String, val email: String)

enum class AuthError {
    INVALID_NAME, INVALID_EMAIL, WEAK_PASSWORD, WRONG_CREDENTIALS, EMAIL_TAKEN, UNAVAILABLE,
    /** O servidor exige um login recente para esta operação (ex.: eliminar a conta). */
    REAUTH_REQUIRED,
}

sealed interface AuthResult {
    data object Success : AuthResult
    data class Failure(val error: AuthError) : AuthResult
}

/** Regras de validação partilhadas pelos formulários e pelo repositório (mockup 17). */
object AuthRules {
    const val MIN_PASSWORD = 8
    private val EMAIL = Regex("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$")
    fun isValidEmail(email: String) = EMAIL.matches(email.trim())
    fun isValidPassword(password: String) = password.length >= MIN_PASSWORD
}

/**
 * Sessão do utilizador. Entrar e criar conta precisam do servidor (devolvem UNAVAILABLE sem ele);
 * depois de entrar, a app funciona offline com a sessão guardada.
 */
interface AuthRepository {
    /** null = ninguém com sessão iniciada. */
    val session: StateFlow<Session?>

    suspend fun signIn(email: String, password: String): AuthResult
    suspend fun signUp(name: String, email: String, password: String): AuthResult
    suspend fun changePassword(current: String, new: String): AuthResult

    /**
     * Termina a sessão e APAGA os dados locais desta conta (ações e fila de sincronização), para a
     * conta seguinte neste dispositivo não os ver. O que já foi sincronizado volta ao entrar de novo.
     * Quem chama tem de avisar o utilizador antes se `SyncSummary.pending + needsAttention > 0`:
     * essas alterações ainda só existem neste dispositivo e perdem-se.
     */
    suspend fun signOut()

    /**
     * Apaga a conta no servidor e depois faz o mesmo que [signOut]. Não tem volta. Com Firebase pode
     * falhar (REAUTH_REQUIRED, UNAVAILABLE): em falha a sessão mantém-se e quem chama não pode dizer
     * que a conta foi eliminada.
     */
    suspend fun deleteAccount(): AuthResult

    /**
     * Pede o email de recuperação da palavra-passe. Não revela se o email tem conta: com um email
     * bem formado, tudo o que não seja falha de rede é Success. INVALID_EMAIL se mal formado.
     */
    suspend fun sendPasswordReset(email: String): AuthResult
}

/**
 * SIMULAÇÃO: não há backend nem fornecedor de identidade. As contas vivem nas SharedPreferences
 * deste dispositivo (palavra-passe só como hash com sal). Não é autenticação real: serve para o
 * fluxo de sessão existir. "Continuar com Google" e passkeys ficam de fora até haver fornecedor.
 */
class FakeAuthRepository(
    private val prefs: SharedPreferences,
    private val onSignedIn: () -> Unit = {},
    private val onSignedOut: suspend () -> Unit = {},
    private val onAccountDeleted: (userId: String) -> Unit = {},
) : AuthRepository {
    /** Simula o servidor de contas em baixo. */
    @Volatile var offline = false

    private val _session = MutableStateFlow(prefs.getString(KEY_SESSION, null)?.let(::account)?.toSession())
    override val session: StateFlow<Session?> = _session.asStateFlow()

    override suspend fun signIn(email: String, password: String): AuthResult {
        if (offline) return fail(AuthError.UNAVAILABLE)
        val account = account(key(email))
        if (account == null || account.getString("hash") != hash(account.getString("salt"), password)) {
            return fail(AuthError.WRONG_CREDENTIALS)
        }
        return start(account)
    }

    override suspend fun signUp(name: String, email: String, password: String): AuthResult {
        if (name.isBlank()) return fail(AuthError.INVALID_NAME)
        if (!AuthRules.isValidEmail(email)) return fail(AuthError.INVALID_EMAIL)
        if (!AuthRules.isValidPassword(password)) return fail(AuthError.WEAK_PASSWORD)
        if (offline) return fail(AuthError.UNAVAILABLE)
        if (prefs.contains(key(email))) return fail(AuthError.EMAIL_TAKEN)
        val salt = UUID.randomUUID().toString()
        val account = JSONObject()
            .put("id", UUID.randomUUID().toString()).put("name", name.trim()).put("email", email.trim())
            .put("salt", salt).put("hash", hash(salt, password))
        prefs.edit().putString(key(email), account.toString()).apply()
        return start(account)
    }

    override suspend fun changePassword(current: String, new: String): AuthResult {
        val email = _session.value?.email ?: return fail(AuthError.WRONG_CREDENTIALS)
        if (offline) return fail(AuthError.UNAVAILABLE)
        val account = account(key(email)) ?: return fail(AuthError.WRONG_CREDENTIALS)
        if (account.getString("hash") != hash(account.getString("salt"), current)) return fail(AuthError.WRONG_CREDENTIALS)
        if (!AuthRules.isValidPassword(new)) return fail(AuthError.WEAK_PASSWORD)
        prefs.edit().putString(key(email), account.put("hash", hash(account.getString("salt"), new)).toString()).apply()
        return AuthResult.Success
    }

    override suspend fun signOut() {
        if (_session.value == null) return
        onSignedOut()
        prefs.edit().remove(KEY_SESSION).apply()
        _session.value = null
    }

    override suspend fun deleteAccount(): AuthResult {
        val current = _session.value ?: return AuthResult.Success
        signOut()
        prefs.edit().remove(key(current.email)).apply()
        onAccountDeleted(current.userId)
        return AuthResult.Success
    }

    /** Em demonstração não há servidor para enviar emails. */
    override suspend fun sendPasswordReset(email: String): AuthResult = fail(AuthError.UNAVAILABLE)

    private fun start(account: JSONObject): AuthResult {
        prefs.edit().putString(KEY_SESSION, key(account.getString("email"))).apply()
        _session.value = account.toSession()
        onSignedIn()
        return AuthResult.Success
    }

    private fun fail(error: AuthError) = AuthResult.Failure(error)
    private fun key(email: String) = "account:" + email.trim().lowercase()
    private fun account(key: String) = prefs.getString(key, null)?.let(::JSONObject)
    private fun JSONObject.toSession() = Session(getString("id"), getString("name"), getString("email"))

    private fun hash(salt: String, password: String) =
        MessageDigest.getInstance("SHA-256").digest((salt + password).toByteArray())
            .joinToString("") { "%02x".format(it) }

    private companion object {
        const val KEY_SESSION = "session"
    }
}
