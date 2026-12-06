package pt.ubi.di.pdm.ecotrack.ui.detalhe

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import pt.ubi.di.pdm.ecotrack.data.local.OpError
import pt.ubi.di.pdm.ecotrack.data.local.OpState
import pt.ubi.di.pdm.ecotrack.data.local.OpType
import pt.ubi.di.pdm.ecotrack.data.local.PendingOpEntity
import pt.ubi.di.pdm.ecotrack.data.remote.RemoteAction
import pt.ubi.di.pdm.ecotrack.domain.ActionSource
import pt.ubi.di.pdm.ecotrack.domain.ActionType
import pt.ubi.di.pdm.ecotrack.ui.FakeActionRepository
import pt.ubi.di.pdm.ecotrack.ui.MainDispatcherRule
import pt.ubi.di.pdm.ecotrack.ui.action

@OptIn(ExperimentalCoroutinesApi::class)
class DetalheViewModelTest {
    @get:Rule val main = MainDispatcherRule()

    private val repo = FakeActionRepository(listOf(action("a1")))
    private val serverCopy = RemoteAction("a1", ActionType.BICICLETA, 9.0, 2.16, 0.0, 25, 0L, ActionSource.MANUAL, 5L, 3)

    private fun op(
        type: OpType,
        error: OpError?,
        message: String? = null,
        copy: RemoteAction? = null,
        state: OpState = OpState.NEEDS_ATTENTION,
    ) = PendingOpEntity(
        opId = "o", actionId = "a1", type = type, state = state, errorKind = error,
        errorMessage = message, serverCopy = copy, createdAt = 0L,
    )

    private fun TestScope.vm(): DetalheViewModel {
        val vm = DetalheViewModel(repo, "a1")
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.state.collect {} }
        return vm
    }

    private fun DetalheViewModel.panel() = (state.value as DetalheUiState.Content).attention

    @Test fun noOpNoPanel() = runTest {
        val s = vm().state.value as DetalheUiState.Content
        assertEquals("a1", s.action.id)
        assertNull(s.attention)
    }

    @Test fun conflictOnUpdateAndCreateCompareVersions() = runTest {
        val vm = vm()
        for (type in listOf(OpType.UPDATE, OpType.CREATE)) {
            repo.attention.value = op(type, OpError.CONFLICT, copy = serverCopy)
            assertEquals(AttentionPanel(AttentionKind.CONFLICT_EDIT, null, serverCopy), vm.panel())
        }
    }

    @Test fun conflictOnDelete() = runTest {
        val vm = vm()
        repo.attention.value = op(OpType.DELETE, OpError.CONFLICT, copy = serverCopy)
        assertEquals(AttentionKind.CONFLICT_DELETE, vm.panel()?.kind)
    }

    @Test fun notFound() = runTest {
        val vm = vm()
        repo.attention.value = op(OpType.UPDATE, OpError.NOT_FOUND)
        assertEquals(AttentionKind.NOT_FOUND, vm.panel()?.kind)
    }

    @Test fun invalidCarriesServerMessage() = runTest {
        val vm = vm()
        repo.attention.value = op(OpType.CREATE, OpError.INVALID, message = "quantidade inválida")
        val p = vm.panel()!!
        assertEquals(AttentionKind.INVALID, p.kind)
        assertEquals("quantidade inválida", p.errorMessage)
    }

    @Test fun pendingOpOrOpWithoutErrorShowsNoPanel() = runTest {
        val vm = vm()
        repo.attention.value = op(OpType.UPDATE, null, state = OpState.PENDING)
        assertNull(vm.panel())
        repo.attention.value = op(OpType.UPDATE, null)
        assertNull(vm.panel())
    }

    @Test fun missingActionIsGone() = runTest {
        val vm = DetalheViewModel(repo, "does-not-exist")
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.state.collect {} }
        assertEquals(DetalheUiState.Gone(byUser = false), vm.state.value)
    }

    @Test fun deletedElsewhereBecomesGone() = runTest {
        val vm = vm()
        repo.actions.value = emptyList()
        assertEquals(DetalheUiState.Gone(byUser = false), vm.state.value)
    }

    @Test fun deleteByUserIsFlagged() = runTest {
        val vm = vm()
        vm.delete()
        assertEquals(listOf("a1"), repo.deleted)
        repo.actions.value = emptyList()
        assertEquals(DetalheUiState.Gone(byUser = true), vm.state.value)
    }

    @Test fun resolutionsReachRepository() = runTest {
        val vm = vm()
        vm.keepMine()
        vm.useServer()
        assertEquals(listOf("a1"), repo.keptMine)
        assertTrue(repo.usedServer == listOf("a1"))
    }
}
