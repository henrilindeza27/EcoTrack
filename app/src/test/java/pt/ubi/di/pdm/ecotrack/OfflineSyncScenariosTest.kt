package pt.ubi.di.pdm.ecotrack

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import java.io.File
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import pt.ubi.di.pdm.ecotrack.data.ActionDraft
import pt.ubi.di.pdm.ecotrack.data.OfflineActionRepository
import pt.ubi.di.pdm.ecotrack.data.local.AppDatabase
import pt.ubi.di.pdm.ecotrack.data.local.OpError
import pt.ubi.di.pdm.ecotrack.data.local.OpState
import pt.ubi.di.pdm.ecotrack.data.local.OpType
import pt.ubi.di.pdm.ecotrack.data.remote.FakeRemoteApi
import pt.ubi.di.pdm.ecotrack.domain.ActionType
import pt.ubi.di.pdm.ecotrack.domain.Impact
import pt.ubi.di.pdm.ecotrack.domain.SyncState
import pt.ubi.di.pdm.ecotrack.sync.SyncEngine
import pt.ubi.di.pdm.ecotrack.sync.SyncOutcome

/**
 * Cenários de utilizador de ponta a ponta: repositório real + motor real + servidor simulado,
 * com base de dados e "servidor" em ficheiro para poder simular fechar e reabrir a app.
 */
@RunWith(RobolectricTestRunner::class)
class OfflineSyncScenariosTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val dbName = "scenarios.db"
    private val serverFile = File(context.filesDir, "scenarios_server.json")

    private class App(val db: AppDatabase, val api: FakeRemoteApi) {
        val repo = OfflineActionRepository(db, { })
        val engine = SyncEngine(db, api)
    }

    private fun open() = App(
        Room.databaseBuilder(context, AppDatabase::class.java, dbName).allowMainThreadQueries().build(),
        FakeRemoteApi(serverFile),
    )

    private var app = open()
    private val db get() = app.db
    private val api get() = app.api
    private val repo get() = app.repo

    /** Fecha a app: descarta repositório, motor e api e reabre tudo sobre os mesmos ficheiros. */
    private fun restartApp() {
        app.db.close()
        app = open()
    }

    @After
    fun cleanUp() {
        app.db.close()
        context.deleteDatabase(dbName)
        serverFile.delete()
        File(serverFile.parentFile, serverFile.name + ".tmp").delete()
    }

    private val walk5 = ActionDraft(ActionType.CAMINHAR, 5.0)

    private suspend fun sync() = app.engine.sync()
    private suspend fun visible() = repo.observeActions().first()
    private suspend fun row(id: String) = db.actionDao().get(id)
    private suspend fun ops() = db.pendingOpDao().all()
    private suspend fun summary() = repo.observeSyncSummary().first()

    /** Cria uma ação e sincroniza-a (ligação normal). */
    private suspend fun createSynced(draft: ActionDraft = walk5): String {
        val id = repo.create(draft)
        assertEquals(SyncOutcome.DONE, sync())
        return id
    }

    /** Outro dispositivo muda a ação para BICICLETA x 9. */
    private fun otherDeviceEdits(id: String) = api.editOnServer(id) {
        it.copy(type = ActionType.BICICLETA, quantity = 9.0, co2Kg = Impact.co2Kg(ActionType.BICICLETA, 9.0))
    }

    @Test
    fun createdOfflineSurvivesAppRestartAndSyncsOnceWhenConnectionReturns() = runTest {
        api.offline = true
        val id = repo.create(walk5)

        val shown = visible().single()
        assertEquals(id, shown.id)
        assertEquals(SyncState.PENDING, shown.syncState)
        assertEquals(SyncOutcome.RETRY, sync())

        val rowBefore = row(id)
        val opBefore = ops().single()
        restartApp()

        assertEquals(rowBefore, row(id))
        assertEquals(opBefore.opId, ops().single().opId)
        assertEquals(id, visible().single().id)

        assertEquals(SyncOutcome.DONE, sync())
        val server = api.serverActions().single()
        assertEquals(id, server.id)
        assertEquals(ActionType.CAMINHAR, server.type)
        assertEquals(5.0, server.quantity, 0.0)
        assertEquals(SyncState.SYNCED, row(id)!!.syncState)
        assertTrue(ops().isEmpty())
        assertEquals(0, summary().pending)
    }

    @Test
    fun responseLostAndAppClosedBeforeRetryDoesNotDuplicateCreate() = runTest {
        val id = repo.create(walk5)
        val opId = ops().single().opId
        api.dropNextResponses = 1
        assertEquals(SyncOutcome.RETRY, sync())
        assertEquals(1, api.serverActions().size) // o servidor aceitou
        assertEquals(listOf(opId), api.receivedOpIds)

        restartApp()
        assertEquals(opId, ops().single().opId)
        assertEquals(SyncOutcome.DONE, sync())

        assertEquals(1, api.serverActions().size)
        assertEquals(listOf(opId), api.receivedOpIds) // a repetição usou o mesmo opId
        assertEquals(SyncState.SYNCED, row(id)!!.syncState)
        assertEquals(1L, row(id)!!.serverVersion)
        assertTrue(ops().isEmpty())
    }

    @Test
    fun responseLostAndAppClosedBeforeRetryAppliesEditOnlyOnce() = runTest {
        val id = createSynced()
        repo.update(id, ActionDraft(ActionType.CAMINHAR, 8.0))
        val opId = ops().single().opId
        api.dropNextResponses = 1
        assertEquals(SyncOutcome.RETRY, sync())
        assertEquals(2L, api.serverActions().single().version)

        restartApp()
        assertEquals(SyncOutcome.DONE, sync())

        assertEquals(listOf(opId), api.receivedOpIds)
        val server = api.serverActions().single()
        assertEquals(2L, server.version) // subiu uma só vez
        assertEquals(8.0, server.quantity, 0.0)
        val local = row(id)!!
        assertEquals(SyncState.SYNCED, local.syncState)
        assertEquals(2L, local.serverVersion)
        assertEquals(8.0, local.quantity, 0.0)
        assertTrue(ops().isEmpty())
        assertNull(repo.observeAttention(id).first())
    }

    @Test
    fun temporaryApiErrorsKeepLocalDataIdenticalUntilThirdAttemptSucceeds() = runTest {
        val id = repo.create(walk5)
        val before = row(id)
        api.failNextWithTransient = 2

        assertEquals(SyncOutcome.RETRY, sync())
        assertEquals(before, row(id))
        assertEquals(SyncOutcome.RETRY, sync())
        assertEquals(before, row(id))
        assertEquals(2, ops().single().attempts)
        assertTrue(api.serverActions().isEmpty())

        assertEquals(SyncOutcome.DONE, sync())
        assertEquals(1, api.serverActions().size)
        assertEquals(SyncState.SYNCED, row(id)!!.syncState)
        assertTrue(ops().isEmpty())
    }

    @Test
    fun invalidActionNeedsAttentionWhileValidOneSyncsThenUserFixesIt() = runTest {
        val badId = repo.create(ActionDraft(ActionType.CAMINHAR, Impact.MAX_QUANTITY + 1))
        val goodId = repo.create(walk5)
        val badBefore = row(badId)

        assertEquals(SyncOutcome.DONE, sync())

        assertEquals(listOf(goodId), api.serverActions().map { it.id })
        assertEquals(SyncState.SYNCED, row(goodId)!!.syncState)
        assertEquals(badBefore!!.copy(syncState = SyncState.NEEDS_ATTENTION), row(badId))
        assertEquals(1, summary().needsAttention)
        val attention = repo.observeAttention(badId).first()
        assertEquals(OpError.INVALID, attention!!.errorKind)
        assertEquals(OpState.NEEDS_ATTENTION, attention.state)

        repo.update(badId, ActionDraft(ActionType.CAMINHAR, 10.0))
        assertEquals(SyncState.PENDING, row(badId)!!.syncState)
        assertEquals(1, ops().count { it.actionId == badId })
        assertEquals(SyncOutcome.DONE, sync())

        assertEquals(setOf(goodId, badId), api.serverActions().map { it.id }.toSet())
        assertEquals(2, api.serverActions().size)
        assertEquals(10.0, api.serverActions().first { it.id == badId }.quantity, 0.0)
        assertEquals(0, summary().needsAttention)
        assertTrue(ops().isEmpty())
    }

    @Test
    fun expiredSessionLosesNothingAndEverythingSyncsAfterSigningInAgain() = runTest {
        val a = repo.create(walk5)
        val b = repo.create(ActionDraft(ActionType.DUCHE_CURTO, 1.0))
        val before = listOf(row(a), row(b))
        api.unauthorized = true

        assertEquals(SyncOutcome.AUTH_REQUIRED, sync())
        assertEquals(SyncOutcome.AUTH_REQUIRED, summary().lastOutcome)
        assertEquals(before, listOf(row(a), row(b)))
        assertEquals(2, ops().size)
        assertEquals(2, summary().pending)
        assertTrue(api.serverActions().isEmpty())

        api.unauthorized = false
        assertEquals(SyncOutcome.DONE, sync())
        assertEquals(setOf(a, b), api.serverActions().map { it.id }.toSet())
        assertEquals(SyncOutcome.DONE, summary().lastOutcome)
        assertEquals(0, summary().pending)
        assertTrue(ops().isEmpty())
    }

    /** Ação sincronizada, editada noutro dispositivo e depois neste (BICICLETA x9 no servidor, CAMINHAR x3 local). */
    private suspend fun concurrentEdit(): String {
        val id = createSynced()
        otherDeviceEdits(id)
        repo.update(id, ActionDraft(ActionType.CAMINHAR, 3.0))
        val localBefore = row(id)
        assertEquals(SyncOutcome.DONE, sync())

        assertEquals(SyncState.NEEDS_ATTENTION, row(id)!!.syncState)
        val attention = repo.observeAttention(id).first()!!
        assertEquals(OpError.CONFLICT, attention.errorKind)
        assertEquals(9.0, attention.serverCopy!!.quantity, 0.0)
        assertEquals(ActionType.BICICLETA, attention.serverCopy!!.type)
        assertEquals(localBefore!!.copy(syncState = SyncState.NEEDS_ATTENTION), row(id)) // local intacta
        val server = api.serverActions().single()
        assertEquals(9.0, server.quantity, 0.0) // servidor intacto
        assertEquals(2L, server.version)
        return id
    }

    @Test
    fun concurrentEditsKeepMineMakesServerTakeLocalVersion() = runTest {
        val id = concurrentEdit()

        repo.keepMine(id)
        assertEquals(SyncOutcome.DONE, sync())

        val server = api.serverActions().single()
        assertEquals(ActionType.CAMINHAR, server.type)
        assertEquals(3.0, server.quantity, 0.0)
        assertEquals(3L, server.version)
        assertTrue(ops().isEmpty())
        val local = row(id)!!
        assertEquals(SyncState.SYNCED, local.syncState)
        assertEquals(3.0, local.quantity, 0.0)
        assertEquals(3L, local.serverVersion)
    }

    @Test
    fun concurrentEditsUseServerMakesDeviceTakeServerVersion() = runTest {
        val id = concurrentEdit()

        repo.useServer(id)
        assertEquals(SyncOutcome.DONE, sync())

        assertTrue(ops().isEmpty())
        val local = row(id)!!
        assertEquals(SyncState.SYNCED, local.syncState)
        assertEquals(ActionType.BICICLETA, local.type)
        assertEquals(9.0, local.quantity, 0.0)
        assertEquals(2L, local.serverVersion)
        val server = api.serverActions().single()
        assertEquals(9.0, server.quantity, 0.0)
        assertEquals(2L, server.version)
    }

    @Test
    fun deletedOfflineStaysGoneAcrossRestartAndFailedSyncThenIsRemovedEverywhere() = runTest {
        val id = createSynced()
        api.offline = true
        repo.delete(id)
        assertTrue(visible().isEmpty())

        restartApp()
        api.offline = true
        assertTrue(visible().isEmpty())
        assertTrue(row(id)!!.deleted)

        assertEquals(SyncOutcome.RETRY, sync())
        assertTrue(visible().isEmpty())
        assertEquals(1, summary().pending) // a eliminação por enviar conta como pendente

        api.offline = false
        assertEquals(SyncOutcome.DONE, sync())
        assertTrue(api.serverActions().isEmpty())
        assertNull(row(id))
        assertTrue(ops().isEmpty())
        assertTrue(visible().isEmpty())
    }

    @Test
    fun deleteOfflineOfActionChangedElsewhereReappearsAndKeepMineDeletesOnServer() = runTest {
        val id = createSynced()
        otherDeviceEdits(id)
        api.offline = true
        repo.delete(id)
        assertTrue(visible().isEmpty())
        api.offline = false

        assertEquals(SyncOutcome.DONE, sync())
        val shown = visible().single()
        assertEquals(id, shown.id)
        assertEquals(SyncState.NEEDS_ATTENTION, shown.syncState)
        val attention = repo.observeAttention(id).first()!!
        assertEquals(OpType.DELETE, attention.type)
        assertEquals(9.0, attention.serverCopy!!.quantity, 0.0)
        assertEquals(1, api.serverActions().size) // nada foi apagado em silêncio

        repo.keepMine(id)
        assertTrue(visible().isEmpty())
        assertEquals(SyncOutcome.DONE, sync())
        assertTrue(api.serverActions().isEmpty())
        assertNull(row(id))
        assertTrue(ops().isEmpty())
    }

    @Test
    fun deleteOfflineOfActionChangedElsewhereUseServerKeepsServerData() = runTest {
        val id = createSynced()
        otherDeviceEdits(id)
        repo.delete(id)
        assertEquals(SyncOutcome.DONE, sync())
        assertEquals(SyncState.NEEDS_ATTENTION, visible().single().syncState)

        repo.useServer(id)
        assertEquals(SyncOutcome.DONE, sync())

        val local = visible().single()
        assertEquals(id, local.id)
        assertFalse(local.deleted)
        assertEquals(SyncState.SYNCED, local.syncState)
        assertEquals(ActionType.BICICLETA, local.type)
        assertEquals(9.0, local.quantity, 0.0)
        assertEquals(9.0, api.serverActions().single().quantity, 0.0)
        assertTrue(ops().isEmpty())
    }

    @Test
    fun editThenDeleteOfflineOfActionChangedElsewhereNeverLeavesInvisibleOpStuck() = runTest {
        val id = createSynced()
        otherDeviceEdits(id)
        api.offline = true
        repo.update(id, ActionDraft(ActionType.CAMINHAR, 3.0))
        repo.delete(id)
        api.offline = false

        assertEquals(SyncOutcome.DONE, sync())

        val shownIds = visible().map { it.id }.toSet()
        val opActionIds = ops().map { it.actionId }.toSet()
        assertTrue("ops presos de ações invisíveis: ${opActionIds - shownIds}", shownIds.containsAll(opActionIds))
        val serverHasIt = api.serverActions().any { it.id == id }
        if (id in shownIds) {
            // a ação pede decisão e a versão do outro dispositivo continua no servidor
            assertTrue(serverHasIt)
            assertEquals(SyncState.NEEDS_ATTENTION, visible().single().syncState)
            assertNotNull(repo.observeAttention(id).first())
            assertEquals(9.0, api.serverActions().single().quantity, 0.0)
        } else {
            // ou foi apagada nos dois lados
            assertFalse(serverHasIt)
            assertNull(row(id))
        }
        // e o utilizador consegue sempre resolver até a fila esvaziar
        if (id in shownIds) {
            repo.keepMine(id)
            assertEquals(SyncOutcome.DONE, sync())
            assertTrue(api.serverActions().isEmpty())
            assertNull(row(id))
            assertTrue(ops().isEmpty())
        }
    }

    @Test
    fun firstLaunchOfflineHasNoPullAndOfflineSessionWithDataKeepsActionsAndLastPull() = runTest {
        api.offline = true
        assertNull(summary().lastPullAt)
        assertTrue(visible().isEmpty())
        assertEquals(SyncOutcome.RETRY, sync())
        assertNull(summary().lastPullAt)
        assertTrue(visible().isEmpty())

        api.offline = false
        val id = repo.create(walk5)
        assertEquals(SyncOutcome.DONE, sync())
        val pulledAt = summary().lastPullAt
        assertNotNull(pulledAt)

        restartApp()
        api.offline = true
        assertEquals(listOf(id), visible().map { it.id })
        assertEquals(pulledAt, summary().lastPullAt)
        assertEquals(SyncOutcome.RETRY, sync())
        assertEquals(listOf(id), visible().map { it.id })
        assertEquals(pulledAt, summary().lastPullAt)
    }
}
