package pt.ubi.di.pdm.ecotrack

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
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
import pt.ubi.di.pdm.ecotrack.data.remote.toRemote
import pt.ubi.di.pdm.ecotrack.domain.ActionSource
import pt.ubi.di.pdm.ecotrack.domain.ActionType
import pt.ubi.di.pdm.ecotrack.domain.Impact
import pt.ubi.di.pdm.ecotrack.domain.SyncState

/** Garante que os contratos partilhados (schema Room e regras de estado) se comportam como descrito. */
@RunWith(RobolectricTestRunner::class)
class ContractsTest {
    private val db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), AppDatabase::class.java)
        .allowMainThreadQueries().build()

    @After
    fun close() = db.close()

    private fun action(id: String) = ActionEntity(
        id = id, type = ActionType.CAMINHAR, quantity = 5.0, co2Kg = 1.2, waterL = 0.0, xp = 25,
        occurredAt = 1L, source = ActionSource.MANUAL, updatedAt = 1L,
    )

    @Test
    fun syncStateFollowsTheQueue() = runTest {
        db.actionDao().upsert(action("a"))
        val seq = db.pendingOpDao().insert(PendingOpEntity(opId = "op1", actionId = "a", type = OpType.CREATE, createdAt = 1L))
        db.refreshSyncState("a")
        assertEquals(SyncState.PENDING, db.actionDao().get("a")!!.syncState)

        val op = db.pendingOpDao().forAction("a").single()
        assertNull("sem conflito não há cópia do servidor", op.serverCopy)
        db.pendingOpDao().update(
            op.copy(state = OpState.NEEDS_ATTENTION, errorKind = OpError.CONFLICT, serverCopy = action("a").toRemote().copy(version = 7)),
        )
        db.refreshSyncState("a")
        assertEquals(SyncState.NEEDS_ATTENTION, db.actionDao().get("a")!!.syncState)
        assertEquals(7L, db.pendingOpDao().forAction("a").single().serverCopy!!.version)

        db.pendingOpDao().delete(seq)
        db.refreshSyncState("a")
        assertEquals(SyncState.SYNCED, db.actionDao().get("a")!!.syncState)
    }

    @Test
    fun impactMatchesTheMockups() {
        assertEquals(1.2, Impact.co2Kg(ActionType.CAMINHAR, 5.0), 1e-9)
        assertEquals(150, Impact.phoneChargeDays(1.2))
        assertEquals(45.0, Impact.waterL(ActionType.DUCHE_CURTO, 1.0), 1e-9)
        assertEquals(20, Impact.drinkingWaterDays(45.0))
    }
}
