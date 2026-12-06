package pt.ubi.di.pdm.ecotrack.sync

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration
import androidx.work.ListenableWorker
import androidx.work.NetworkType
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.testing.TestListenableWorkerBuilder
import androidx.work.testing.WorkManagerTestInitHelper
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import pt.ubi.di.pdm.ecotrack.EcoTrackApp
import pt.ubi.di.pdm.ecotrack.data.local.ActionEntity
import pt.ubi.di.pdm.ecotrack.data.local.OpType
import pt.ubi.di.pdm.ecotrack.data.local.PendingOpEntity
import pt.ubi.di.pdm.ecotrack.data.remote.FakeRemoteApi
import pt.ubi.di.pdm.ecotrack.domain.ActionSource
import pt.ubi.di.pdm.ecotrack.domain.ActionType

@RunWith(RobolectricTestRunner::class)
class SyncWorkerTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val container get() = (context as EcoTrackApp).container
    private val api get() = container.fakeServer(container.authRepository.session.value!!.userId)

    /** O servidor simulado é por conta: sem sessão responderia Unauthorized. */
    @org.junit.Before
    fun signIn() = runBlocking<Unit> { container.authRepository.signUp("Teste", "teste@ecotrack.pt", "palavra-passe-de-teste") }

    @After
    fun cleanUp() {
        runBlocking { container.authRepository.deleteAccount() }
        container.db.close()
        context.deleteDatabase("ecotrack.db")
    }

    private fun run() = runBlocking { TestListenableWorkerBuilder<SyncWorker>(context).build().doWork() }

    private fun seedOp() = runBlocking {
        container.db.actionDao().upsert(
            ActionEntity(
                id = "a", type = ActionType.CAMINHAR, quantity = 5.0, co2Kg = 1.2, waterL = 0.0, xp = 25,
                occurredAt = 1L, source = ActionSource.MANUAL, updatedAt = 1L,
            ),
        )
        container.db.pendingOpDao().insert(PendingOpEntity(opId = "op1", actionId = "a", type = OpType.CREATE, createdAt = 1L))
    }

    @Test
    fun doneMapsToSuccess() {
        seedOp()
        assertEquals(ListenableWorker.Result.success(), run())
        assertEquals(1, api.serverActions().size)
    }

    @Test
    fun retryMapsToRetry() {
        seedOp()
        api.offline = true
        assertEquals(ListenableWorker.Result.retry(), run())
    }

    @Test
    fun authRequiredMapsToFailure() {
        seedOp()
        api.unauthorized = true
        assertEquals(ListenableWorker.Result.failure(), run())
    }

    @Test
    fun requestSyncEnqueuesUniqueWorkWithNetworkConstraint() {
        WorkManagerTestInitHelper.initializeTestWorkManager(context, Configuration.Builder().build())
        val scheduler = WorkManagerSyncScheduler(context)
        scheduler.requestSync()
        scheduler.requestSync() // REPLACE: continua a haver um único trabalho ativo

        val infos = WorkManager.getInstance(context).getWorkInfosForUniqueWork(WorkManagerSyncScheduler.UNIQUE_NAME).get()
        val active = infos.filter { it.state == WorkInfo.State.ENQUEUED }
        assertEquals(1, active.size)
        assertEquals(NetworkType.CONNECTED, active.single().constraints.requiredNetworkType)
    }
}
