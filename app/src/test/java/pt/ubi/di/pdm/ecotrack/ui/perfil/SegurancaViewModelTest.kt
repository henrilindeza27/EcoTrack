package pt.ubi.di.pdm.ecotrack.ui.perfil

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import pt.ubi.di.pdm.ecotrack.auth.AuthError
import pt.ubi.di.pdm.ecotrack.auth.AuthResult
import pt.ubi.di.pdm.ecotrack.ui.auth.StubAuthRepository
import pt.ubi.di.pdm.ecotrack.auth.FakeAuthRepository
import pt.ubi.di.pdm.ecotrack.ui.FakeActionRepository
import pt.ubi.di.pdm.ecotrack.ui.MainDispatcherRule
import pt.ubi.di.pdm.ecotrack.ui.action

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class SegurancaViewModelTest {
    @get:Rule val main = MainDispatcherRule()

    private val auth = FakeAuthRepository(
        ApplicationProvider.getApplicationContext<Context>().getSharedPreferences("auth-seg", Context.MODE_PRIVATE),
    )
    private val repo = FakeActionRepository()

    private suspend fun vm(): SegurancaViewModel {
        auth.signUp("Ana", "ana@ecotrack.pt", "12345678")
        return SegurancaViewModel(auth, repo)
    }

    @Test fun wrongCurrentPassword() = runTest {
        val vm = vm()
        vm.changePassword("errada-errada", "nova-palavra-passe")
        assertEquals(PasswordState.Failed(AuthError.WRONG_CREDENTIALS), vm.password.value)
    }

    @Test fun weakNewPassword() = runTest {
        val vm = vm()
        vm.changePassword("12345678", "curta")
        assertEquals(PasswordState.Failed(AuthError.WEAK_PASSWORD), vm.password.value)
    }

    @Test fun serverUnavailable() = runTest {
        val vm = vm()
        auth.offline = true
        vm.changePassword("12345678", "nova-palavra-passe")
        assertEquals(PasswordState.Failed(AuthError.UNAVAILABLE), vm.password.value)
    }

    @Test fun successChangesThePasswordAndClosingResetsTheState() = runTest {
        val vm = vm()
        vm.changePassword("12345678", "nova-palavra-passe")
        assertEquals(PasswordState.Done, vm.password.value)
        assertEquals(
            pt.ubi.di.pdm.ecotrack.auth.AuthResult.Success,
            auth.signIn("ana@ecotrack.pt", "nova-palavra-passe"),
        )
        vm.passwordDialogClosed()
        assertEquals(PasswordState.Idle, vm.password.value)
    }

    @Test fun deleteAccountEndsTheSession() = runTest {
        val vm = vm()
        vm.exit.deleteAccount()
        assertEquals(null, auth.session.value)
        assertEquals(true, vm.exit.finished.value)
        assertEquals(false, vm.exit.deleting.value)
    }

    private fun failingExit(error: AuthError): SessionExit {
        val stub = StubAuthRepository().apply { deleteResult = AuthResult.Failure(error) }
        return SessionExit(stub, repo, CoroutineScope(Dispatchers.Main))
    }

    @Test fun deleteWithReauthRequiredDoesNotFinishAndExposesTheError() = runTest {
        val exit = failingExit(AuthError.REAUTH_REQUIRED)
        exit.deleteAccount()
        assertEquals(false, exit.finished.value)
        assertEquals(AuthError.REAUTH_REQUIRED, exit.deleteError.value)
        assertEquals(false, exit.deleting.value)
    }

    @Test fun deleteWithUnavailableDoesNotFinishAndExposesTheError() = runTest {
        val exit = failingExit(AuthError.UNAVAILABLE)
        exit.deleteAccount()
        assertEquals(false, exit.finished.value)
        assertEquals(AuthError.UNAVAILABLE, exit.deleteError.value)
    }

    @Test fun retryAfterFailureClearsTheErrorAndCanSucceed() = runTest {
        val stub = StubAuthRepository().apply { deleteResult = AuthResult.Failure(AuthError.UNAVAILABLE) }
        val exit = SessionExit(stub, repo, CoroutineScope(Dispatchers.Main))
        exit.deleteAccount()
        stub.deleteResult = AuthResult.Success
        exit.deleteAccount()
        assertEquals(null, exit.deleteError.value)
        assertEquals(true, exit.finished.value)
    }

    @Test fun exportUsesTheLocalActions() = runTest {
        val vm = vm()
        repo.actions.value = listOf(action("a1"), action("a2"))
        assertEquals(3, vm.exportCsv().trimEnd().lines().size)
        assertNotNull(vm.exportCsv())
    }
}
