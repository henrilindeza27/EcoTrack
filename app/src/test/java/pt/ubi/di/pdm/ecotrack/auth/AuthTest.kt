package pt.ubi.di.pdm.ecotrack.auth

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import pt.ubi.di.pdm.ecotrack.data.remote.FakeRemoteApi
import pt.ubi.di.pdm.ecotrack.data.remote.RemoteResult
import pt.ubi.di.pdm.ecotrack.data.remote.SessionRemoteApi

@RunWith(RobolectricTestRunner::class)
class AuthTest {
    private val prefs = ApplicationProvider.getApplicationContext<Context>()
        .getSharedPreferences("auth-test", Context.MODE_PRIVATE)
    private val events = mutableListOf<String>()
    private fun repo() = FakeAuthRepository(prefs, { events += "in" }, { events += "out" }, { events += "deleted:$it" })

    private fun failure(error: AuthError) = AuthResult.Failure(error)

    @Test
    fun signUpValidatesThenStartsASessionThatSurvivesRestart() = runTest {
        val auth = repo()
        assertEquals(failure(AuthError.INVALID_NAME), auth.signUp(" ", "maria@gmail.com", "12345678"))
        assertEquals(failure(AuthError.INVALID_EMAIL), auth.signUp("Maria", "maria@gmail", "12345678"))
        assertEquals(failure(AuthError.WEAK_PASSWORD), auth.signUp("Maria", "maria@gmail.com", "1234567"))
        assertNull(auth.session.value)

        assertEquals(AuthResult.Success, auth.signUp("Maria", "Maria@gmail.com", "12345678"))
        val session = auth.session.value!!
        assertEquals("Maria", session.name)
        assertEquals(listOf("in"), events)
        assertEquals("a app reaberta continua com sessão", session, repo().session.value)
        assertEquals(failure(AuthError.EMAIL_TAKEN), auth.signUp("Outra", "maria@gmail.com", "12345678"))
    }

    @Test
    fun signInChecksPasswordAndServerAvailability() = runTest {
        val auth = repo()
        auth.signUp("Maria", "maria@gmail.com", "12345678")
        auth.signOut()
        assertNull(auth.session.value)
        assertEquals(listOf("in", "out"), events)

        assertEquals(failure(AuthError.WRONG_CREDENTIALS), auth.signIn("maria@gmail.com", "errada-123"))
        assertEquals(failure(AuthError.WRONG_CREDENTIALS), auth.signIn("ninguem@gmail.com", "12345678"))
        auth.offline = true
        assertEquals(failure(AuthError.UNAVAILABLE), auth.signIn("maria@gmail.com", "12345678"))
        auth.offline = false
        assertEquals(AuthResult.Success, auth.signIn("maria@gmail.com", "12345678"))
        assertEquals("maria@gmail.com", auth.session.value!!.email)
    }

    @Test
    fun changePasswordAndDeleteAccount() = runTest {
        val auth = repo()
        auth.signUp("Maria", "maria@gmail.com", "12345678")
        val id = auth.session.value!!.userId
        assertEquals(failure(AuthError.WRONG_CREDENTIALS), auth.changePassword("errada-123", "nova-palavra"))
        assertEquals(failure(AuthError.WEAK_PASSWORD), auth.changePassword("12345678", "curta"))
        assertEquals(AuthResult.Success, auth.changePassword("12345678", "nova-palavra"))

        assertEquals(AuthResult.Success, auth.deleteAccount())
        assertNull(auth.session.value)
        assertTrue("deleted:$id" in events)
        assertEquals(failure(AuthError.WRONG_CREDENTIALS), auth.signIn("maria@gmail.com", "nova-palavra"))
    }

    @Test
    fun withoutSessionTheServerAnswersUnauthorizedAndAccountsDoNotMix() = runTest {
        var user: String? = null
        val servers = mutableMapOf<String, FakeRemoteApi>()
        val api = SessionRemoteApi({ user }) { servers.getOrPut(it) { FakeRemoteApi() } }
        assertEquals(RemoteResult.Unauthorized, api.listActions())

        user = "a"
        servers.getOrPut("a") { FakeRemoteApi() }
        assertEquals(RemoteResult.Success(emptyList<Nothing>()), api.listActions())
        user = "b"
        api.listActions()
        assertEquals(setOf("a", "b"), servers.keys)
    }

    @Test
    fun passwordResetIsUnavailableInDemoMode() = runTest {
        assertEquals(failure(AuthError.UNAVAILABLE), repo().sendPasswordReset("maria@gmail.com"))
    }
}
