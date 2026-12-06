package pt.ubi.di.pdm.ecotrack.sync

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import pt.ubi.di.pdm.ecotrack.data.local.ActionEntity
import pt.ubi.di.pdm.ecotrack.data.local.AppDatabase
import pt.ubi.di.pdm.ecotrack.data.local.OpError
import pt.ubi.di.pdm.ecotrack.data.local.OpState
import pt.ubi.di.pdm.ecotrack.data.local.OpType
import pt.ubi.di.pdm.ecotrack.data.local.PendingOpEntity
import pt.ubi.di.pdm.ecotrack.data.remote.FakeRemoteApi
import pt.ubi.di.pdm.ecotrack.data.remote.RemoteResult
import pt.ubi.di.pdm.ecotrack.data.remote.toRemote
import pt.ubi.di.pdm.ecotrack.domain.ActionSource
import pt.ubi.di.pdm.ecotrack.domain.ActionType
import pt.ubi.di.pdm.ecotrack.domain.SyncState

@RunWith(RobolectricTestRunner::class)
class SyncEngineTest {
    private val db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), AppDatabase::class.java)
        .allowMainThreadQueries().build()
    private val api = FakeRemoteApi()
    private val engine = SyncEngine(db, api) { 1234L }
    private var clock = 0L

    @After
    fun close() = db.close()

    private fun row(
        id: String,
        qty: Double = 5.0,
        serverVersion: Long? = null,
        deleted: Boolean = false,
        state: SyncState = SyncState.PENDING,
        photo: String? = null,
    ) = ActionEntity(
        id = id, type = ActionType.CAMINHAR, quantity = qty, co2Kg = qty * 0.24, waterL = 0.0, xp = 25,
        occurredAt = 1L, source = ActionSource.MANUAL, photoUri = photo, updatedAt = 1L,
        serverVersion = serverVersion, syncState = state, deleted = deleted,
    )

    private suspend fun local(r: ActionEntity) = db.actionDao().upsert(r)

    private suspend fun enqueue(actionId: String, type: OpType, opId: String) {
        db.pendingOpDao().insert(PendingOpEntity(opId = opId, actionId = actionId, type = type, createdAt = ++clock))
    }

    /** Registo que o servidor e este dispositivo já têm (versão 1, SYNCED, sem ops). */
    private suspend fun synced(id: String, qty: Double = 5.0, photo: String? = null) {
        api.createAction("seed-$id", row(id, qty).toRemote())
        local(row(id, qty, serverVersion = 1, state = SyncState.SYNCED, photo = photo))
    }

    private suspend fun ops() = db.pendingOpDao().all()
    private suspend fun act(id: String) = db.actionDao().get(id)

    @Test
    fun createSucceeds() = runTest {
        local(row("a")); enqueue("a", OpType.CREATE, "op1")
        assertEquals(SyncOutcome.DONE, engine.sync())
        assertTrue(ops().isEmpty())
        assertEquals(1L, act("a")!!.serverVersion)
        assertEquals(SyncState.SYNCED, act("a")!!.syncState)
        assertEquals(listOf("a"), api.serverActions().map { it.id })
    }

    @Test
    fun transientErrorKeepsOpAndRowThenSucceeds() = runTest {
        local(row("a")); enqueue("a", OpType.CREATE, "op1")
        api.failNextWithTransient = 1
        assertEquals(SyncOutcome.RETRY, engine.sync())
        val op = ops().single()
        assertEquals(OpState.PENDING, op.state)
        assertEquals(1, op.attempts)
        assertEquals(row("a"), act("a"))
        assertEquals(SyncOutcome.RETRY, db.syncMetaDao().get()!!.lastOutcome)
        assertEquals(SyncOutcome.DONE, engine.sync())
        assertTrue(ops().isEmpty())
        assertEquals(SyncOutcome.DONE, db.syncMetaDao().get()!!.lastOutcome)
    }

    @Test
    fun lostCreateResponseDoesNotDuplicate() = runTest {
        local(row("a")); enqueue("a", OpType.CREATE, "op1")
        api.dropNextResponses = 1
        assertEquals(SyncOutcome.RETRY, engine.sync())
        assertEquals(SyncOutcome.DONE, engine.sync())
        assertEquals(1, api.serverActions().size)
        assertEquals(listOf("op1", "op1"), api.receivedOpIds)
        assertEquals(1L, act("a")!!.serverVersion)
        assertEquals(SyncState.SYNCED, act("a")!!.syncState)
    }

    @Test
    fun lostUpdateResponseBumpsServerVersionOnceWithoutFalseConflict() = runTest {
        synced("a")
        local(row("a", qty = 7.0, serverVersion = 1)); enqueue("a", OpType.UPDATE, "op1")
        api.dropNextResponses = 1
        assertEquals(SyncOutcome.RETRY, engine.sync())
        assertEquals(SyncOutcome.DONE, engine.sync())
        assertEquals(2L, api.serverActions().single().version)
        assertEquals(7.0, api.serverActions().single().quantity, 0.0)
        assertTrue(ops().isEmpty())
        assertEquals(2L, act("a")!!.serverVersion)
        assertEquals(SyncState.SYNCED, act("a")!!.syncState)
    }

    @Test
    fun invalidBlocksOnlyItsOwnAction() = runTest {
        local(row("bad", qty = 0.0)); enqueue("bad", OpType.CREATE, "op-bad")
        enqueue("bad", OpType.UPDATE, "op-bad2")
        local(row("ok")); enqueue("ok", OpType.CREATE, "op-ok")
        assertEquals(SyncOutcome.DONE, engine.sync())

        val bad = ops().filter { it.actionId == "bad" }
        assertEquals(2, bad.size)
        assertEquals(OpState.NEEDS_ATTENTION, bad[0].state)
        assertEquals(OpError.INVALID, bad[0].errorKind)
        assertNotNull(bad[0].errorMessage)
        assertEquals(OpState.PENDING, bad[1].state)
        assertEquals(SyncState.NEEDS_ATTENTION, act("bad")!!.syncState)
        assertEquals(0.0, act("bad")!!.quantity, 0.0)
        assertEquals(listOf("op-bad", "op-ok"), api.receivedOpIds)
        assertTrue(ops().none { it.actionId == "ok" })
        assertEquals(SyncState.SYNCED, act("ok")!!.syncState)
        assertEquals(listOf("ok"), api.serverActions().map { it.id })
    }

    @Test
    fun expiredSessionStopsEverythingUntilSignedIn() = runTest {
        local(row("a")); enqueue("a", OpType.CREATE, "op1")
        api.unauthorized = true
        assertEquals(SyncOutcome.AUTH_REQUIRED, engine.sync())
        assertEquals(1, ops().size)
        assertEquals(OpState.PENDING, ops().single().state)
        assertEquals(row("a"), act("a"))
        assertEquals(SyncOutcome.AUTH_REQUIRED, db.syncMetaDao().get()!!.lastOutcome)
        api.unauthorized = false
        assertEquals(SyncOutcome.DONE, engine.sync())
        assertTrue(ops().isEmpty())
        assertEquals(1, api.serverActions().size)
    }

    @Test
    fun concurrentEditIsConflictWithServerCopy() = runTest {
        synced("a")
        local(row("a", qty = 7.0, serverVersion = 1)); enqueue("a", OpType.UPDATE, "op1")
        api.editOnServer("a") { it.copy(quantity = 9.0) }
        assertEquals(SyncOutcome.DONE, engine.sync())
        val op = ops().single()
        assertEquals(OpState.NEEDS_ATTENTION, op.state)
        assertEquals(OpError.CONFLICT, op.errorKind)
        assertEquals(api.serverActions().single(), op.serverCopy)
        assertEquals(2L, op.serverCopy!!.version)
        assertEquals(7.0, act("a")!!.quantity, 0.0)
        assertEquals(1L, act("a")!!.serverVersion)
        assertEquals(SyncState.NEEDS_ATTENTION, act("a")!!.syncState)
    }

    @Test
    fun updateOfServerDeletedRecordIsNotFound() = runTest {
        synced("a")
        local(row("a", qty = 7.0, serverVersion = 1)); enqueue("a", OpType.UPDATE, "op1")
        api.deleteOnServer("a")
        assertEquals(SyncOutcome.DONE, engine.sync())
        assertEquals(OpError.NOT_FOUND, ops().single().errorKind)
        assertEquals(OpState.NEEDS_ATTENTION, ops().single().state)
        assertEquals(7.0, act("a")!!.quantity, 0.0)
        assertEquals(SyncState.NEEDS_ATTENTION, act("a")!!.syncState)
    }

    @Test
    fun offlineDeleteIsSentAndRemovedLocally() = runTest {
        synced("a")
        local(row("a", serverVersion = 1, deleted = true)); enqueue("a", OpType.DELETE, "op1")
        assertEquals(SyncOutcome.DONE, engine.sync())
        assertNull(act("a"))
        assertTrue(ops().isEmpty())
        assertTrue(api.serverActions().isEmpty())
    }

    @Test
    fun deleteOfRecordAlreadyGoneOnServerEndsTheSame() = runTest {
        synced("a")
        local(row("a", serverVersion = 1, deleted = true)); enqueue("a", OpType.DELETE, "op1")
        api.deleteOnServer("a")
        assertEquals(SyncOutcome.DONE, engine.sync())
        assertNull(act("a"))
        assertTrue(ops().isEmpty())
    }

    @Test
    fun recordDeletedOfflineNeverReappears() = runTest {
        synced("a")
        local(row("a", serverVersion = 1, deleted = true)); enqueue("a", OpType.DELETE, "op1")

        api.offline = true
        assertEquals(SyncOutcome.RETRY, engine.sync())
        assertTrue(act("a")!!.deleted)
        assertEquals(1, ops().single().attempts)

        // pull com sucesso e o op ainda na fila (à espera do utilizador): o servidor ainda tem o registo
        api.offline = false
        db.pendingOpDao().update(ops().single().copy(state = OpState.NEEDS_ATTENTION, errorKind = OpError.NOT_FOUND))
        assertEquals(SyncOutcome.DONE, engine.sync())
        assertEquals(1, api.serverActions().size)
        assertTrue("o pull não pode repor um registo com op na fila", act("a")!!.deleted)
        assertEquals(1234L, db.syncMetaDao().get()!!.lastPullAt)
    }

    @Test
    fun deleteConflictRestoresRowForTheUser() = runTest {
        synced("a")
        local(row("a", serverVersion = 1, deleted = true)); enqueue("a", OpType.DELETE, "op1")
        api.editOnServer("a") { it.copy(quantity = 9.0) }
        assertEquals(SyncOutcome.DONE, engine.sync())
        val op = ops().single()
        assertEquals(OpState.NEEDS_ATTENTION, op.state)
        assertEquals(OpError.CONFLICT, op.errorKind)
        assertEquals(9.0, op.serverCopy!!.quantity, 0.0)
        val r = act("a")!!
        assertEquals(false, r.deleted)
        assertEquals(SyncState.NEEDS_ATTENTION, r.syncState)
        assertEquals(1, api.serverActions().size)
    }

    @Test
    fun createThenDeleteOfflineLeavesNothing() = runTest {
        local(row("a", deleted = true)); enqueue("a", OpType.CREATE, "op1"); enqueue("a", OpType.DELETE, "op2")
        assertEquals(SyncOutcome.DONE, engine.sync())
        assertTrue(api.serverActions().isEmpty())
        assertNull(act("a"))
        assertTrue(ops().isEmpty())
        assertEquals(listOf("op1", "op2"), api.receivedOpIds)
    }

    @Test
    fun createThenDeleteWithLostCreateResponseStillLeavesNothing() = runTest {
        local(row("a", deleted = true)); enqueue("a", OpType.CREATE, "op1"); enqueue("a", OpType.DELETE, "op2")
        api.dropNextResponses = 1
        assertEquals(SyncOutcome.RETRY, engine.sync())
        assertEquals(SyncOutcome.DONE, engine.sync())
        assertTrue(api.serverActions().isEmpty())
        assertNull(act("a"))
    }

    @Test
    fun editThenDeleteOfflineWithConcurrentEditEndsVisibleNotStuck() = runTest {
        synced("a")
        local(row("a", qty = 7.0, serverVersion = 1, deleted = true))
        enqueue("a", OpType.UPDATE, "op1"); enqueue("a", OpType.DELETE, "op2")
        api.editOnServer("a") { it.copy(quantity = 9.0) }
        assertEquals(SyncOutcome.DONE, engine.sync())
        // o UPDATE em conflito é largado; o DELETE entra em conflito e a ação volta a ver-se
        val op = ops().single()
        assertEquals(OpType.DELETE, op.type)
        assertEquals(OpState.NEEDS_ATTENTION, op.state)
        assertEquals(false, act("a")!!.deleted)
        assertEquals(SyncState.NEEDS_ATTENTION, act("a")!!.syncState)
        assertEquals(9.0, api.serverActions().single().quantity, 0.0)
    }

    @Test
    fun invalidCreateThenDeleteOfflineLeavesNothing() = runTest {
        local(row("a", qty = 0.0, deleted = true)); enqueue("a", OpType.CREATE, "op1"); enqueue("a", OpType.DELETE, "op2")
        assertEquals(SyncOutcome.DONE, engine.sync())
        assertNull(act("a"))
        assertTrue(ops().isEmpty())
        assertTrue(api.serverActions().isEmpty())
    }

    @Test
    fun pullBringsServerStateAndKeepsLocalPhoto() = runTest {
        api.createAction("s1", row("new").toRemote())
        synced("kept", photo = "content://foto")
        api.editOnServer("kept") { it.copy(quantity = 8.0) }
        local(row("gone", serverVersion = 1, state = SyncState.SYNCED))
        assertEquals(SyncOutcome.DONE, engine.sync())

        val new = act("new")!!
        assertEquals(SyncState.SYNCED, new.syncState)
        assertEquals(1L, new.serverVersion)
        val kept = act("kept")!!
        assertEquals(8.0, kept.quantity, 0.0)
        assertEquals(2L, kept.serverVersion)
        assertEquals("content://foto", kept.photoUri)
        assertNull(act("gone"))
        assertEquals(1234L, db.syncMetaDao().get()!!.lastPullAt)
        assertEquals(SyncOutcome.DONE, db.syncMetaDao().get()!!.lastOutcome)
    }

    @Test
    fun pullDoesNotTouchPendingLocalAndFailedPullPreservesLastPullAt() = runTest {
        local(row("p", qty = 3.0)); enqueue("p", OpType.CREATE, "op1")
        api.offline = true
        assertEquals(SyncOutcome.RETRY, engine.sync())
        api.offline = false
        assertEquals(SyncOutcome.DONE, engine.sync())
        assertEquals(1234L, db.syncMetaDao().get()!!.lastPullAt)
        api.failNextWithTransient = 1
        // push vazio, o pull falha: RETRY mas lastPullAt mantém-se
        assertEquals(SyncOutcome.RETRY, engine.sync())
        assertEquals(1234L, db.syncMetaDao().get()!!.lastPullAt)
        assertEquals(SyncOutcome.RETRY, db.syncMetaDao().get()!!.lastOutcome)
    }

    @Test
    fun unauthorizedDuringPullIsRecorded() = runTest {
        api.unauthorized = true
        assertEquals(SyncOutcome.AUTH_REQUIRED, engine.sync())
        assertEquals(SyncOutcome.AUTH_REQUIRED, db.syncMetaDao().get()!!.lastOutcome)
        assertTrue(api.listActions() is RemoteResult.Unauthorized)
    }
}
