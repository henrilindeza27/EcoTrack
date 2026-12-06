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

class EntrarViewModelTest {
    @get:Rule val main = MainDispatcherRule()

    private val repo = StubAuthRepository()
    private fun vm() = EntrarViewModel(repo).apply {
        setEmail("ana@ubi.pt")
        setPassword("segredo123")
    }

    @Test fun success() {
        val vm = vm()
        vm.submit()
        assertEquals(listOf("ana@ubi.pt" to "segredo123"), repo.signInCalls)
        val s = vm.state.value
        assertTrue(s.done)
        assertFalse(s.loading)
        assertNull(s.error)
    }

    @Test fun wrongCredentials() {
        repo.result = AuthResult.Failure(AuthError.WRONG_CREDENTIALS)
        val vm = vm()
        vm.submit()
        val s = vm.state.value
        assertEquals(EntrarError.WRONG_CREDENTIALS, s.error)
        assertFalse(s.done)
        assertFalse(s.loading)
        assertTrue(s.canSubmit)
    }

    @Test fun serverUnavailable() {
        repo.result = AuthResult.Failure(AuthError.UNAVAILABLE)
        val vm = vm()
        vm.submit()
        assertEquals(EntrarError.UNAVAILABLE, vm.state.value.error)
        assertFalse(vm.state.value.done)
    }

    @Test fun editingClearsError() {
        repo.result = AuthResult.Failure(AuthError.WRONG_CREDENTIALS)
        val vm = vm()
        vm.submit()
        vm.setPassword("outra-palavra")
        assertNull(vm.state.value.error)
    }

    @Test fun buttonDisabledWhileRequestRuns() {
        repo.gate = CompletableDeferred()
        val vm = vm()
        assertTrue(vm.state.value.canSubmit)
        vm.submit()
        assertTrue(vm.state.value.loading)
        assertFalse(vm.state.value.canSubmit)
        vm.submit() // segundo toque durante o pedido é ignorado
        assertEquals(1, repo.signInCalls.size)
        repo.gate!!.complete(Unit)
        assertFalse(vm.state.value.loading)
        assertTrue(vm.state.value.done)
    }

    @Test fun emptyFieldsDoNotCallRepository() {
        val vm = EntrarViewModel(repo)
        assertFalse(vm.state.value.canSubmit)
        vm.submit()
        vm.setEmail("ana@ubi.pt")
        vm.submit() // falta a palavra-passe
        vm.setEmail("")
        vm.setPassword("segredo123")
        vm.submit() // falta o email
        assertTrue(repo.signInCalls.isEmpty())
    }

    private fun resetVm(email: String, cloud: Boolean) = EntrarViewModel(repo, cloud).apply { setEmail(email) }

    @Test fun resetWithEmptyOrInvalidEmailDoesNotCallRepository() {
        for (email in listOf("", "   ", "ana@")) {
            val vm = resetVm(email, cloud = true)
            vm.resetPassword()
            assertEquals(ResetMessage.EMAIL_FIRST, vm.state.value.reset)
        }
        assertTrue(repo.resetCalls.isEmpty())
    }

    @Test fun resetSuccess() {
        val vm = resetVm("ana@ubi.pt", cloud = true)
        vm.resetPassword()
        assertEquals(listOf("ana@ubi.pt"), repo.resetCalls)
        assertEquals(ResetMessage.SENT, vm.state.value.reset)
        assertFalse(vm.state.value.resetting)
        vm.resetShown()
        assertNull(vm.state.value.reset)
    }

    @Test fun resetUnavailableDependsOnTheMode() {
        repo.resetResult = AuthResult.Failure(AuthError.UNAVAILABLE)
        val demo = resetVm("ana@ubi.pt", cloud = false)
        demo.resetPassword()
        assertEquals(ResetMessage.DEMO, demo.state.value.reset)
        val cloud = resetVm("ana@ubi.pt", cloud = true)
        cloud.resetPassword()
        assertEquals(ResetMessage.SERVER, cloud.state.value.reset)
    }

    @Test fun resetIgnoresASecondTapWhileRunning() {
        repo.resetGate = CompletableDeferred()
        val vm = resetVm("ana@ubi.pt", cloud = true)
        vm.resetPassword()
        assertTrue(vm.state.value.resetting)
        vm.resetPassword()
        assertEquals(1, repo.resetCalls.size)
        repo.resetGate!!.complete(Unit)
        assertFalse(vm.state.value.resetting)
        assertEquals(ResetMessage.SENT, vm.state.value.reset)
    }
}
