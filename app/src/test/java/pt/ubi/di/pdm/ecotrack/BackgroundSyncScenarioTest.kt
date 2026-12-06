package pt.ubi.di.pdm.ecotrack

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.testing.SynchronousExecutor
import androidx.work.testing.WorkManagerTestInitHelper
import java.io.File
import java.util.UUID
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import pt.ubi.di.pdm.ecotrack.data.ActionDraft
import pt.ubi.di.pdm.ecotrack.data.remote.FakeRemoteApi
import pt.ubi.di.pdm.ecotrack.domain.ActionType
import pt.ubi.di.pdm.ecotrack.domain.SyncState
import pt.ubi.di.pdm.ecotrack.sync.WorkManagerSyncScheduler

/** O trabalho pendente avança sozinho quando a rede aparece, sem ninguém tocar no motor. */
@RunWith(RobolectricTestRunner::class)
class BackgroundSyncScenarioTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val container get() = (context as EcoTrackApp).container
    private val api get() = container.fakeServer(container.authRepository.session.value!!.userId)
    private val workManager get() = WorkManager.getInstance(context)

    @Before
    fun setUp() {
        WorkManagerTestInitHelper.initializeTestWorkManager(
            context,
            Configuration.Builder().setExecutor(SynchronousExecutor()).build(),
        )
        // O servidor simulado é por conta. Entrar agenda um sync; limpa-se para o cenário começar do zero.
        kotlinx.coroutines.runBlocking { container.authRepository.signUp("Teste", "teste@ecotrack.pt", "palavra-passe-de-teste") }
        workManager.cancelAllWork().result.get()
        workManager.pruneWork().result.get()
    }

    @After
    fun cleanUp() {
        workManager.cancelAllWork().result.get()
        kotlinx.coroutines.runBlocking { container.authRepository.deleteAccount() }
        container.db.close()
        context.deleteDatabase("ecotrack.db")
    }

    private fun info(id: UUID): WorkInfo = workManager.getWorkInfoById(id).get()!!

    private fun syncWork(): WorkInfo =
        workManager.getWorkInfosForUniqueWork(WorkManagerSyncScheduler.UNIQUE_NAME).get().single()

    /** Espera (com limite) até a condição se verificar; falha com a mensagem se não. */
    private fun awaitUntil(what: String, timeoutMs: Long = 15_000, condition: () -> Boolean) {
        val deadline = System.nanoTime() + timeoutMs * 1_000_000
        while (!condition()) {
            if (System.nanoTime() > deadline) fail("Tempo esgotado à espera de: $what")
            Thread.sleep(20) // espera limitada pelo worker assíncrono; a condição decide, não o tempo
        }
    }

    private fun awaitState(id: UUID, state: WorkInfo.State) =
        awaitUntil("trabalho $state") { info(id).state == state }

    private suspend fun createWalk() = container.actionRepository.create(ActionDraft(ActionType.CAMINHAR, 5.0))

    @Test
    fun pendingActionSyncsByItselfWhenNetworkReturns() {
        val id = runBlocking { createWalk() }

        val work = syncWork()
        assertEquals(WorkInfo.State.ENQUEUED, work.state)
        assertTrue(api.serverActions().isEmpty())
        runBlocking {
            assertEquals(SyncState.PENDING, container.actionRepository.observeAction(id).first()!!.syncState)
        }

        WorkManagerTestInitHelper.getTestDriver(context)!!.setAllConstraintsMet(work.id)
        awaitState(work.id, WorkInfo.State.SUCCEEDED)

        val server = api.serverActions().single()
        assertEquals(id, server.id)
        assertEquals(5.0, server.quantity, 0.0)
        runBlocking {
            val local = container.actionRepository.observeAction(id).first()!!
            assertEquals(SyncState.SYNCED, local.syncState)
            assertEquals(server.version, local.serverVersion)
            assertTrue(container.db.pendingOpDao().all().isEmpty())
        }
    }

    @Test
    fun networkReturnsButApiFailsKeepsWorkForRetryAndLosesNothing() {
        val id = runBlocking { createWalk() }
        val work = syncWork()
        api.failNextWithTransient = 1

        WorkManagerTestInitHelper.getTestDriver(context)!!.setAllConstraintsMet(work.id)
        awaitUntil("a API ter recusado o pedido e o trabalho ter sido reagendado") {
            api.failNextWithTransient == 0 && info(work.id).let { it.state == WorkInfo.State.ENQUEUED && it.runAttemptCount >= 1 }
        }

        val after = info(work.id)
        assertNotEquals(WorkInfo.State.SUCCEEDED, after.state)
        assertEquals(WorkInfo.State.ENQUEUED, after.state) // fica para nova tentativa com backoff
        assertTrue(api.serverActions().isEmpty())
        runBlocking {
            assertEquals(SyncState.PENDING, container.actionRepository.observeAction(id).first()!!.syncState)
            assertEquals(1, container.db.pendingOpDao().all().size)
        }

    }
}
