package pt.ubi.di.pdm.ecotrack.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import pt.ubi.di.pdm.ecotrack.data.local.ActionEntity
import pt.ubi.di.pdm.ecotrack.data.local.AppDatabase
import pt.ubi.di.pdm.ecotrack.data.local.OpError
import pt.ubi.di.pdm.ecotrack.data.local.OpState
import pt.ubi.di.pdm.ecotrack.data.local.OpType
import pt.ubi.di.pdm.ecotrack.data.local.PendingOpEntity
import pt.ubi.di.pdm.ecotrack.data.local.refreshSyncState
import pt.ubi.di.pdm.ecotrack.data.remote.RemoteAction
import pt.ubi.di.pdm.ecotrack.domain.ActionSource
import pt.ubi.di.pdm.ecotrack.domain.ActionType
import pt.ubi.di.pdm.ecotrack.domain.SyncState

@RunWith(RobolectricTestRunner::class)
class OfflineActionRepositoryTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private var db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).allowMainThreadQueries().build()
    private var syncCalls = 0
    private var clock = 1_000L
    private var repo = OfflineActionRepository(db, { syncCalls++ }, { clock++ })

    @After
    fun close() = db.close()

    private val walk5 = ActionDraft(ActionType.CAMINHAR, 5.0)

    private suspend fun seed(
        id: String = "a",
        serverVersion: Long? = 3,
        deleted: Boolean = false,
        op: PendingOpEntity? = null,
    ): ActionEntity {
        val row = ActionEntity(
            id = id, type = ActionType.CAMINHAR, quantity = 5.0, co2Kg = 1.2, waterL = 0.0, xp = 25,
            occurredAt = 10L, source = ActionSource.MANUAL, photoUri = "content://foto", updatedAt = 10L,
            serverVersion = serverVersion, syncState = SyncState.SYNCED, deleted = deleted,
        )
        db.actionDao().upsert(row)
        if (op != null) db.pendingOpDao().insert(op)
        db.refreshSyncState(id)
        return row
    }

    private fun attentionOp(type: OpType, error: OpError, copy: RemoteAction? = null, id: String = "a") = PendingOpEntity(
        opId = "old-op", actionId = id, type = type, state = OpState.NEEDS_ATTENTION, attempts = 4,
        errorKind = error, errorMessage = "falhou", serverCopy = copy, createdAt = 5L,
    )

    private fun serverCopy(version: Long = 9) = RemoteAction(
        id = "a", type = ActionType.BICICLETA, quantity = 2.0, co2Kg = 0.48, waterL = 0.0, xp = 25,
        occurredAt = 10L, source = ActionSource.MANUAL, updatedAt = 99L, version = version,
    )

    private suspend fun opsOf(id: String = "a") = db.pendingOpDao().forAction(id)

    @Test
    fun createStoresPendingRowAndCreateOp() = runTest {
        val id = repo.create(walk5)
        val row = db.actionDao().get(id)!!
        assertEquals(SyncState.PENDING, row.syncState)
        assertEquals(1.2, row.co2Kg, 1e-9)
        assertEquals(0.0, row.waterL, 1e-9)
        assertEquals(25, row.xp)
        assertEquals(row.occurredAt, row.updatedAt)
        assertNull(row.serverVersion)
        val op = opsOf(id).single()
        assertEquals(OpType.CREATE, op.type)
        assertEquals(OpState.PENDING, op.state)
        assertTrue(op.opId.isNotEmpty())
        assertEquals(1, syncCalls)
    }

    @Test
    fun updateAddsUpdateOpAfterCreateAndKeepsOriginFields() = runTest {
        val id = repo.create(walk5)
        val before = db.actionDao().get(id)!!
        repo.update(id, ActionDraft(ActionType.DUCHE_CURTO, 2.0, photoUri = "content://x"))
        val row = db.actionDao().get(id)!!
        assertEquals(ActionType.DUCHE_CURTO, row.type)
        assertEquals(90.0, row.waterL, 1e-9)
        assertEquals(0.0, row.co2Kg, 1e-9)
        assertEquals("content://x", row.photoUri)
        assertEquals(before.occurredAt, row.occurredAt)
        assertEquals(before.serverVersion, row.serverVersion)
        assertTrue(row.updatedAt > before.updatedAt)
        assertEquals(listOf(OpType.CREATE, OpType.UPDATE), opsOf(id).map { it.type })
        assertEquals(2, syncCalls)
    }

    @Test
    fun updatePreservesServerVersion() = runTest {
        seed()
        repo.update("a", ActionDraft(ActionType.BICICLETA, 3.0))
        assertEquals(3L, db.actionDao().get("a")!!.serverVersion)
        assertEquals(10L, db.actionDao().get("a")!!.occurredAt)
    }

    @Test
    fun updateOfInvalidOpIsTheFixNotANewOp() = runTest {
        seed(op = attentionOp(OpType.CREATE, OpError.INVALID, copy = serverCopy()))
        assertEquals(SyncState.NEEDS_ATTENTION, db.actionDao().get("a")!!.syncState)
        val oldSeq = opsOf().single().seq

        repo.update("a", ActionDraft(ActionType.CAMINHAR, 6.0))

        val op = opsOf().single()
        assertEquals(oldSeq, op.seq)
        assertEquals(OpState.PENDING, op.state)
        assertNotEquals("old-op", op.opId)
        assertTrue(op.opId.isNotEmpty())
        assertNull(op.errorKind)
        assertNull(op.errorMessage)
        assertNull(op.serverCopy)
        assertEquals(SyncState.PENDING, db.actionDao().get("a")!!.syncState)
        assertEquals(1, syncCalls)
    }

    @Test
    fun deleteLeavesTombstoneAndDeleteOp() = runTest {
        seed()
        repo.delete("a")
        assertTrue(db.actionDao().get("a")!!.deleted)
        assertTrue(repo.observeActions().first().isEmpty())
        assertNull(repo.observeAction("a").first())
        assertEquals(OpType.DELETE, opsOf().single().type)
        assertEquals(1, repo.observeSyncSummary().first().pending)
        assertEquals(1, syncCalls)
    }

    @Test
    fun missingActionIsANoOp() = runTest {
        repo.update("x", walk5)
        repo.delete("x")
        repo.keepMine("x")
        repo.useServer("x")
        assertTrue(db.actionDao().all().isEmpty())
        assertTrue(db.pendingOpDao().all().isEmpty())
        assertEquals(0, syncCalls)
    }

    @Test
    fun keepMineAfterConflictOnUpdate() = runTest {
        seed(op = attentionOp(OpType.UPDATE, OpError.CONFLICT, copy = serverCopy(9)))
        repo.keepMine("a")
        val row = db.actionDao().get("a")!!
        assertEquals(9L, row.serverVersion)
        assertFalse(row.deleted)
        assertEquals(SyncState.PENDING, row.syncState)
        assertRequeued(OpType.UPDATE)
        assertEquals(1, syncCalls)
    }

    @Test
    fun keepMineAfterConflictOnDeleteRestoresTombstone() = runTest {
        // o motor de sync repôs a linha visível ao detetar o conflito
        seed(deleted = false, op = attentionOp(OpType.DELETE, OpError.CONFLICT, copy = serverCopy(9)))
        repo.keepMine("a")
        val row = db.actionDao().get("a")!!
        assertTrue(row.deleted)
        assertEquals(9L, row.serverVersion)
        assertRequeued(OpType.DELETE)
        assertTrue(repo.observeActions().first().isEmpty())
    }

    @Test
    fun keepMineAfterConflictOnCreateBecomesUpdate() = runTest {
        seed(serverVersion = null, op = attentionOp(OpType.CREATE, OpError.CONFLICT, copy = serverCopy(9)))
        repo.keepMine("a")
        assertEquals(9L, db.actionDao().get("a")!!.serverVersion)
        assertRequeued(OpType.UPDATE)
    }

    @Test
    fun deletedActionCannotBeEditedOrDeletedAgain() = runTest {
        seed()
        repo.delete("a")
        repo.delete("a")
        repo.update("a", ActionDraft(ActionType.BICICLETA, 9.0))
        assertEquals(listOf(OpType.DELETE), opsOf().map { it.type })
        assertEquals(5.0, db.actionDao().get("a")!!.quantity, 1e-9)
        assertEquals(1, syncCalls)
    }

    @Test
    fun deleteReplacesOpsWaitingForADecision() = runTest {
        seed(op = attentionOp(OpType.UPDATE, OpError.CONFLICT, copy = serverCopy(9)))
        repo.delete("a")
        val op = opsOf().single()
        assertEquals(OpType.DELETE, op.type)
        assertEquals(OpState.PENDING, op.state)
        // versão antiga de propósito: o servidor responde conflito e a ação reaparece a pedir decisão
        assertEquals(3L, db.actionDao().get("a")!!.serverVersion)
        assertEquals(SyncState.PENDING, db.actionDao().get("a")!!.syncState)
    }

    @Test
    fun deletingAgainAfterDeleteConflictUsesTheServerVersion() = runTest {
        seed(op = attentionOp(OpType.DELETE, OpError.CONFLICT, copy = serverCopy(9)))
        repo.delete("a")
        val op = opsOf().single()
        assertEquals(OpType.DELETE, op.type)
        assertEquals(OpState.PENDING, op.state)
        assertNotEquals("old-op", op.opId)
        assertEquals(9L, db.actionDao().get("a")!!.serverVersion)
        assertTrue(db.actionDao().get("a")!!.deleted)
    }

    @Test
    fun keepMineAfterNotFoundRecreates() = runTest {
        seed(op = attentionOp(OpType.UPDATE, OpError.NOT_FOUND))
        repo.keepMine("a")
        assertNull(db.actionDao().get("a")!!.serverVersion)
        assertRequeued(OpType.CREATE)
    }

    private suspend fun assertRequeued(type: OpType) {
        val op = opsOf().single()
        assertEquals(type, op.type)
        assertEquals(OpState.PENDING, op.state)
        assertNotEquals("old-op", op.opId)
        assertNull(op.errorKind)
        assertNull(op.errorMessage)
        assertNull(op.serverCopy)
    }

    @Test
    fun useServerWithCopyAdoptsItAndKeepsPhoto() = runTest {
        seed(op = attentionOp(OpType.UPDATE, OpError.CONFLICT, copy = serverCopy(9)))
        db.pendingOpDao().insert(PendingOpEntity(opId = "later", actionId = "a", type = OpType.UPDATE, createdAt = 6L))
        repo.useServer("a")
        val row = db.actionDao().get("a")!!
        assertEquals(ActionType.BICICLETA, row.type)
        assertEquals(2.0, row.quantity, 1e-9)
        assertEquals(9L, row.serverVersion)
        assertEquals("content://foto", row.photoUri)
        assertEquals(SyncState.SYNCED, row.syncState)
        assertTrue(opsOf().isEmpty())
        assertEquals(1, syncCalls)
    }

    @Test
    fun useServerDeletesRowWhenServerNeverHadIt() = runTest {
        seed(serverVersion = null, op = attentionOp(OpType.CREATE, OpError.INVALID))
        repo.useServer("a")
        assertNull(db.actionDao().get("a"))
        assertTrue(db.pendingOpDao().all().isEmpty())
    }

    @Test
    fun useServerDeletesRowOnNotFound() = runTest {
        seed(serverVersion = 3, op = attentionOp(OpType.UPDATE, OpError.NOT_FOUND))
        repo.useServer("a")
        assertNull(db.actionDao().get("a"))
        assertTrue(db.pendingOpDao().all().isEmpty())
    }

    @Test
    fun useServerWithoutCopyLeavesRowSynced() = runTest {
        seed(serverVersion = 3, op = attentionOp(OpType.UPDATE, OpError.INVALID))
        repo.useServer("a")
        val row = db.actionDao().get("a")!!
        assertEquals(SyncState.SYNCED, row.syncState)
        assertEquals(3L, row.serverVersion)
        assertTrue(opsOf().isEmpty())
    }

    @Test
    fun invalidQuantityWritesNothingAndSchedulesNothing() = runTest {
        seed()
        for (q in listOf(0.0, -1.0, Double.NaN)) {
            val bad = ActionDraft(ActionType.CAMINHAR, q)
            try { repo.create(bad); fail("create $q") } catch (_: IllegalArgumentException) {}
            try { repo.update("a", bad); fail("update $q") } catch (_: IllegalArgumentException) {}
        }
        assertEquals(1, db.actionDao().all().size)
        assertEquals(5.0, db.actionDao().get("a")!!.quantity, 1e-9)
        assertTrue(db.pendingOpDao().all().isEmpty())
        assertEquals(0, syncCalls)
    }

    @Test
    fun dataSurvivesAppRestart() = runTest {
        val name = "ecotrack-restart-test.db"
        context.deleteDatabase(name)
        var fileDb = Room.databaseBuilder(context, AppDatabase::class.java, name).allowMainThreadQueries().build()
        try {
            val r = OfflineActionRepository(fileDb, { }, { clock++ })
            val keep = r.create(walk5)
            val gone = r.create(ActionDraft(ActionType.DUCHE_CURTO, 1.0))
            r.delete(gone)
            val rowsBefore = fileDb.actionDao().all().sortedBy { it.id }
            val opsBefore = fileDb.pendingOpDao().all()
            assertEquals(3, opsBefore.size)
            fileDb.close()

            fileDb = Room.databaseBuilder(context, AppDatabase::class.java, name).allowMainThreadQueries().build()
            assertEquals(rowsBefore, fileDb.actionDao().all().sortedBy { it.id })
            assertEquals(opsBefore, fileDb.pendingOpDao().all())
            assertTrue(fileDb.actionDao().get(gone)!!.deleted)
            assertFalse(fileDb.actionDao().get(keep)!!.deleted)
            assertEquals(listOf(OpType.CREATE, OpType.CREATE, OpType.DELETE), fileDb.pendingOpDao().all().map { it.type })
        } finally {
            fileDb.close()
            context.deleteDatabase(name)
        }
    }

    /** Um trigger faz o INSERT em pending_ops falhar; sem transação a linha em `actions` ficava órfã. */
    private fun failOpInserts() = db.openHelper.writableDatabase.execSQL(
        "CREATE TRIGGER boom BEFORE INSERT ON pending_ops BEGIN SELECT RAISE(ABORT, 'boom'); END",
    )

    @Test
    fun createIsAtomicWhenOpInsertFails() = runTest {
        failOpInserts()
        try { repo.create(walk5); fail("devia falhar") } catch (_: Exception) {}
        assertTrue(db.actionDao().all().isEmpty())
        assertTrue(db.pendingOpDao().all().isEmpty())
        assertEquals(0, syncCalls)
    }

    @Test
    fun deleteAndUpdateAreAtomicWhenOpInsertFails() = runTest {
        val before = seed()
        failOpInserts()
        try { repo.delete("a"); fail("devia falhar") } catch (_: Exception) {}
        try { repo.update("a", ActionDraft(ActionType.BICICLETA, 9.0)); fail("devia falhar") } catch (_: Exception) {}
        assertEquals(before, db.actionDao().get("a"))
        assertNotNull(db.actionDao().get("a"))
        assertEquals(0, syncCalls)
    }
}
