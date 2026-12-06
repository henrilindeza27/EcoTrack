package pt.ubi.di.pdm.ecotrack.ui.auth

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import pt.ubi.di.pdm.ecotrack.auth.AuthRepository
import pt.ubi.di.pdm.ecotrack.auth.AuthResult
import pt.ubi.di.pdm.ecotrack.auth.Session

/** Repositório falso: responde com [result]; se [gate] existir, espera por ele (simula um pedido em curso). */
class StubAuthRepository(var result: AuthResult = AuthResult.Success) : AuthRepository {
    override val session: StateFlow<Session?> = MutableStateFlow(null)
    var gate: CompletableDeferred<Unit>? = null
    val signInCalls = mutableListOf<Pair<String, String>>()
    var deleteResult: AuthResult = AuthResult.Success
    var resetResult: AuthResult = AuthResult.Success
    var resetGate: CompletableDeferred<Unit>? = null
    val resetCalls = mutableListOf<String>()
    val signUpCalls = mutableListOf<Triple<String, String, String>>()

    override suspend fun signIn(email: String, password: String): AuthResult {
        signInCalls += email to password
        gate?.await()
        return result
    }

    override suspend fun signUp(name: String, email: String, password: String): AuthResult {
        signUpCalls += Triple(name, email, password)
        gate?.await()
        return result
    }

    override suspend fun changePassword(current: String, new: String): AuthResult = error("não usado")
    override suspend fun signOut() = error("não usado")
    override suspend fun deleteAccount(): AuthResult = deleteResult

    override suspend fun sendPasswordReset(email: String): AuthResult {
        resetCalls += email
        resetGate?.await()
        return resetResult
    }
}
