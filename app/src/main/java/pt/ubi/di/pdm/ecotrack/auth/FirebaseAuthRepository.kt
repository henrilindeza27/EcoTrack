package pt.ubi.di.pdm.ecotrack.auth

import com.google.firebase.FirebaseNetworkException
import com.google.firebase.auth.EmailAuthProvider
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseAuthException
import com.google.firebase.auth.FirebaseAuthInvalidCredentialsException
import com.google.firebase.auth.FirebaseAuthInvalidUserException
import com.google.firebase.auth.FirebaseAuthRecentLoginRequiredException
import com.google.firebase.auth.FirebaseAuthUserCollisionException
import com.google.firebase.auth.FirebaseAuthWeakPasswordException
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.UserProfileChangeRequest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import pt.ubi.di.pdm.ecotrack.cloud.await

/**
 * [AuthRepository] sobre o Firebase Authentication (email e palavra-passe). É a identidade que
 * liga os dados no Firestore à mesma conta em vários dispositivos; as regras do Firestore usam o
 * `uid` desta sessão.
 *
 * CONTRATO
 * - `session`: reflete `auth.currentUser` (userId = uid, name = displayName ou, se vazio, a parte do
 *   email antes do @) e acompanha as mudanças com um `AuthStateListener`. A sessão fica guardada
 *   pelo SDK e a app abre com sessão mesmo sem rede.
 * - `signUp`: valida primeiro com [AuthRules] (sem ir à rede), cria a conta, grava o nome em
 *   `displayName`, chama `onSignedIn`.
 * - `signIn`: chama `onSignedIn` em caso de sucesso.
 * - `changePassword`: reautentica com a palavra-passe atual e só depois altera.
 * - `sendPasswordReset`: pede ao Firebase o email de recuperação.
 * - `signOut`: `onSignedOut()` (apaga os dados locais) e depois termina a sessão no SDK.
 * - `deleteAccount`: primeiro `deleteCloudData(uid)` (os dados têm de sair enquanto ainda há
 *   permissão para os apagar), depois apaga a conta, depois `onSignedOut()`. Se o Firebase exigir
 *   login recente devolve REAUTH_REQUIRED; se faltar rede, UNAVAILABLE. Em caso de falha a sessão
 *   mantém-se.
 * - Erros do SDK convertidos em [AuthError] por uma função pura testável: credenciais erradas ou
 *   conta inexistente -> WRONG_CREDENTIALS; email já usado -> EMAIL_TAKEN; palavra-passe fraca ->
 *   WEAK_PASSWORD; email mal formado -> INVALID_EMAIL; login recente exigido -> REAUTH_REQUIRED;
 *   rede e tudo o resto -> UNAVAILABLE. Nenhuma exceção sai daqui.
 * - Sem dependências novas: as `Task` do SDK são aguardadas com um `suspendCancellableCoroutine` local.
 * - Nunca registar palavras-passe nem tokens em logs.
 */
class FirebaseAuthRepository(
    private val auth: FirebaseAuth,
    private val onSignedIn: suspend () -> Unit,
    private val onSignedOut: suspend () -> Unit,
    private val deleteCloudData: suspend (userId: String) -> Unit,
) : AuthRepository {
    private val _session = MutableStateFlow(auth.currentUser?.toSession())
    override val session: StateFlow<Session?> = _session.asStateFlow()

    init {
        auth.addAuthStateListener { _session.value = it.currentUser?.toSession() }
    }

    override suspend fun signIn(email: String, password: String): AuthResult {
        if (email.isBlank() || password.isEmpty()) return AuthResult.Failure(AuthError.WRONG_CREDENTIALS)
        return attempt {
            auth.signInWithEmailAndPassword(email.trim(), password).await()
            onSignedIn()
        }
    }

    override suspend fun signUp(name: String, email: String, password: String): AuthResult {
        if (name.isBlank()) return AuthResult.Failure(AuthError.INVALID_NAME)
        if (!AuthRules.isValidEmail(email)) return AuthResult.Failure(AuthError.INVALID_EMAIL)
        if (!AuthRules.isValidPassword(password)) return AuthResult.Failure(AuthError.WEAK_PASSWORD)
        return attempt {
            val user = auth.createUserWithEmailAndPassword(email.trim(), password).await().user
            // O nome é um extra: se falhar, a conta já existe e a sessão usa a parte do email antes do @.
            try {
                user?.updateProfile(UserProfileChangeRequest.Builder().setDisplayName(name.trim()).build())?.await()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
            }
            _session.value = auth.currentUser?.toSession()
            onSignedIn()
        }
    }

    override suspend fun changePassword(current: String, new: String): AuthResult {
        val user = auth.currentUser
        val email = user?.email ?: return AuthResult.Failure(AuthError.WRONG_CREDENTIALS)
        if (!AuthRules.isValidPassword(new)) return AuthResult.Failure(AuthError.WEAK_PASSWORD)
        return attempt {
            user.reauthenticate(EmailAuthProvider.getCredential(email, current)).await()
            user.updatePassword(new).await()
        }
    }

    override suspend fun sendPasswordReset(email: String): AuthResult {
        if (!AuthRules.isValidEmail(email)) return AuthResult.Failure(AuthError.INVALID_EMAIL)
        val result = attempt { auth.sendPasswordResetEmail(email.trim()).await() }
        // Não revela se o email tem conta: só a falta de rede é uma falha.
        return if (result == AuthResult.Failure(AuthError.UNAVAILABLE)) result else AuthResult.Success
    }

    override suspend fun signOut() {
        if (auth.currentUser == null) return
        onSignedOut()
        auth.signOut()
        _session.value = null
    }

    override suspend fun deleteAccount(): AuthResult {
        val user = auth.currentUser ?: return AuthResult.Success
        return attempt {
            deleteCloudData(user.uid)
            user.delete().await()
            onSignedOut()
            _session.value = null
        }
    }

    /** Corre [block] e converte qualquer exceção (menos cancelamento) em [AuthError]. */
    private suspend fun attempt(block: suspend () -> Unit): AuthResult = try {
        block()
        AuthResult.Success
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        AuthResult.Failure(firebaseAuthError(e))
    }

    private fun FirebaseUser.toSession() =
        Session(uid, displayName?.takeIf { it.isNotBlank() } ?: email.orEmpty().substringBefore('@'), email.orEmpty())
}

/** Converte uma exceção do Firebase Authentication em [AuthError]. Função pura (testável em JVM). */
internal fun firebaseAuthError(e: Throwable): AuthError = when (e) {
    is FirebaseNetworkException -> AuthError.UNAVAILABLE
    is FirebaseAuthRecentLoginRequiredException -> AuthError.REAUTH_REQUIRED
    is FirebaseAuthWeakPasswordException -> AuthError.WEAK_PASSWORD
    is FirebaseAuthUserCollisionException -> AuthError.EMAIL_TAKEN
    is FirebaseAuthInvalidUserException -> AuthError.WRONG_CREDENTIALS
    is FirebaseAuthInvalidCredentialsException ->
        if (e.errorCode == "ERROR_INVALID_EMAIL") AuthError.INVALID_EMAIL else AuthError.WRONG_CREDENTIALS
    is FirebaseAuthException -> when (e.errorCode) {
        "ERROR_INVALID_EMAIL" -> AuthError.INVALID_EMAIL
        "ERROR_EMAIL_ALREADY_IN_USE" -> AuthError.EMAIL_TAKEN
        "ERROR_WEAK_PASSWORD" -> AuthError.WEAK_PASSWORD
        "ERROR_REQUIRES_RECENT_LOGIN" -> AuthError.REAUTH_REQUIRED
        "ERROR_WRONG_PASSWORD", "ERROR_USER_NOT_FOUND", "ERROR_INVALID_CREDENTIAL" -> AuthError.WRONG_CREDENTIALS
        else -> AuthError.UNAVAILABLE
    }
    else -> AuthError.UNAVAILABLE
}
