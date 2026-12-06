package pt.ubi.di.pdm.ecotrack.ui.auth

import kotlinx.coroutines.CompletableDeferred
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import pt.ubi.di.pdm.ecotrack.auth.AuthError
import pt.ubi.di.pdm.ecotrack.auth.AuthResult
import pt.ubi.di.pdm.ecotrack.ui.MainDispatcherRule

class CriarContaViewModelTest {
    @get:Rule val main = MainDispatcherRule()

    private val repo = StubAuthRepository()
    private fun vm() = CriarContaViewModel(repo)
    private fun CriarContaViewModel.fillValid() {
        setName("Ana")
        setEmail("ana@ubi.pt")
        setPassword("12345678")
        setAccepted(true)
    }

    @Test fun nameRule() {
        val vm = vm()
        vm.setName("   ")
        vm.touchName()
        assertTrue(vm.state.value.nameError)
        vm.setName("Ana")
        assertFalse(vm.state.value.nameError)
    }

    @Test fun emailRule() {
        val vm = vm()
        for (bad in listOf("", "ana", "ana@", "ana@ubi", "a b@ubi.pt")) {
            vm.setEmail(bad)
            vm.touchEmail()
            assertEquals(bad, EmailError.INVALID, vm.state.value.emailError)
        }
        vm.setEmail("ana@ubi.pt")
        assertNull(vm.state.value.emailError)
    }

    @Test fun passwordRule() {
        val vm = vm()
        vm.setPassword("1234567")
        vm.touchPassword()
        assertTrue(vm.state.value.passwordError)
        vm.setPassword("12345678")
        assertFalse(vm.state.value.passwordError)
    }

    @Test fun errorsOnlyAfterFieldWasTouched() {
        val vm = vm()
        vm.setName("")
        vm.setEmail("mau")
        vm.setPassword("curta")
        val untouched = vm.state.value
        assertFalse(untouched.nameError)
        assertNull(untouched.emailError)
        assertFalse(untouched.passwordError)

        vm.touchEmail()
        assertEquals(EmailError.INVALID, vm.state.value.emailError)
        assertFalse(vm.state.value.nameError) // os outros campos continuam sem erro
        assertFalse(vm.state.value.passwordError)
    }

    @Test fun buttonOnlyEnabledWhenEverythingValidAndAccepted() {
        val vm = vm()
        assertFalse(vm.state.value.canSubmit)
        vm.fillValid()
        assertTrue(vm.state.value.canSubmit)

        vm.setAccepted(false)
        assertFalse(vm.state.value.canSubmit)
        vm.setAccepted(true)
        vm.setName(" ")
        assertFalse(vm.state.value.canSubmit)
        vm.setName("Ana")
        vm.setEmail("ana@")
        assertFalse(vm.state.value.canSubmit)
        vm.setEmail("ana@ubi.pt")
        vm.setPassword("1234567")
        assertFalse(vm.state.value.canSubmit)
    }

    @Test fun invalidFormDoesNotCallRepository() {
        val vm = vm()
        vm.fillValid()
        vm.setAccepted(false)
        vm.submit()
        assertTrue(repo.signUpCalls.isEmpty())
    }

    @Test fun success() {
        val vm = vm()
        vm.fillValid()
        vm.submit()
        assertEquals(listOf(Triple("Ana", "ana@ubi.pt", "12345678")), repo.signUpCalls)
        assertTrue(vm.state.value.done)
        assertFalse(vm.state.value.loading)
    }

    @Test fun buttonDisabledWhileRequestRuns() {
        repo.gate = CompletableDeferred()
        val vm = vm()
        vm.fillValid()
        vm.submit()
        assertTrue(vm.state.value.loading)
        assertFalse(vm.state.value.canSubmit)
        repo.gate!!.complete(Unit)
        assertFalse(vm.state.value.loading)
    }

    @Test fun emailTakenShowsOnEmailFieldUntilItChanges() {
        repo.result = AuthResult.Failure(AuthError.EMAIL_TAKEN)
        val vm = vm()
        vm.fillValid()
        vm.submit()
        var s = vm.state.value
        assertEquals(EmailError.TAKEN, s.emailError)
        assertFalse(s.done)
        assertFalse(s.canSubmit)
        assertFalse(s.unavailable)

        vm.setEmail("outra@ubi.pt")
        s = vm.state.value
        assertNull(s.emailError)
        assertTrue(s.canSubmit)
    }

    @Test fun serverUnavailable() {
        repo.result = AuthResult.Failure(AuthError.UNAVAILABLE)
        val vm = vm()
        vm.fillValid()
        vm.submit()
        val s = vm.state.value
        assertTrue(s.unavailable)
        assertFalse(s.done)
        assertTrue(s.canSubmit)
    }

    @Test fun repositoryValidationErrorsMapToTheirField() {
        val cases = mapOf(
            AuthError.INVALID_NAME to { s: CriarContaUiState -> s.nameTouched },
            AuthError.INVALID_EMAIL to { s: CriarContaUiState -> s.emailTouched },
            AuthError.WEAK_PASSWORD to { s: CriarContaUiState -> s.passwordTouched },
        )
        for ((error, touched) in cases) {
            repo.result = AuthResult.Failure(error)
            val vm = vm()
            vm.fillValid()
            vm.submit()
            assertTrue(error.name, touched(vm.state.value))
            assertFalse(error.name, vm.state.value.unavailable)
        }
    }
}
