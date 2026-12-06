package pt.ubi.di.pdm.ecotrack.data.remote

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import pt.ubi.di.pdm.ecotrack.domain.ActionSource
import pt.ubi.di.pdm.ecotrack.domain.ActionType

@RunWith(RobolectricTestRunner::class)
class FakeRemoteApiTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun ra(id: String, qty: Double = 5.0) = RemoteAction(
        id = id, type = ActionType.CAMINHAR, quantity = qty, co2Kg = 1.2, waterL = 0.0, xp = 25,
        occurredAt = 1L, source = ActionSource.MANUAL, updatedAt = 1L,
    )

    @Test
    fun createIsIdempotent() = runTest {
        val api = FakeRemoteApi()
        val first = api.createAction("op1", ra("a")) as RemoteResult.Success
        val again = api.createAction("op1", ra("a")) as RemoteResult.Success
        assertEquals(1L, first.value.version)
        assertEquals(first.value, again.value)
        assertEquals(1, api.serverActions().size)
        assertEquals(listOf("op1", "op1"), api.receivedOpIds)
    }

    @Test
    fun createWithExistingIdAndOtherOpIsConflict() = runTest {
        val api = FakeRemoteApi()
        api.createAction("op1", ra("a"))
        val r = api.createAction("op2", ra("a", 9.0))
        assertTrue(r is RemoteResult.Conflict)
        assertEquals(5.0, (r as RemoteResult.Conflict).server.quantity, 0.0)
    }

    @Test
    fun updateIsIdempotentAndVersioned() = runTest {
        val api = FakeRemoteApi()
        api.createAction("op1", ra("a"))
        val u1 = api.updateAction("op2", ra("a", 7.0), 1) as RemoteResult.Success
        val u2 = api.updateAction("op2", ra("a", 7.0), 1) as RemoteResult.Success
        assertEquals(2L, u1.value.version)
        assertEquals(2L, u2.value.version)
        assertEquals(2L, api.serverActions().single().version)
    }

    @Test
    fun updateWithStaleVersionIsConflictAndUnknownIsNotFound() = runTest {
        val api = FakeRemoteApi()
        api.createAction("op1", ra("a"))
        api.editOnServer("a") { it.copy(quantity = 8.0) }
        val c = api.updateAction("op2", ra("a", 7.0), 1)
        assertEquals(8.0, (c as RemoteResult.Conflict).server.quantity, 0.0)
        assertTrue(api.updateAction("op3", ra("zzz"), 1) is RemoteResult.NotFound)
    }

    @Test
    fun deleteIsIdempotentAndChecksVersion() = runTest {
        val api = FakeRemoteApi()
        api.createAction("op1", ra("a"))
        assertTrue(api.deleteAction("op2", "a", 5) is RemoteResult.Conflict)
        assertTrue(api.deleteAction("op3", "a", 1) is RemoteResult.Success)
        assertTrue("repetição devolve o resultado guardado, não NotFound", api.deleteAction("op3", "a", 1) is RemoteResult.Success)
        assertTrue(api.deleteAction("op4", "a", 1) is RemoteResult.NotFound)
        assertTrue(api.serverActions().isEmpty())
    }

    @Test
    fun invalidQuantityIsRejectedAndNotApplied() = runTest {
        val api = FakeRemoteApi()
        assertTrue(api.createAction("op1", ra("a", 0.0)) is RemoteResult.Invalid)
        assertTrue(api.createAction("op2", ra("b", 1000.5)) is RemoteResult.Invalid)
        assertTrue(api.createAction("op3", ra("c", 1000.0)) is RemoteResult.Success)
        assertEquals(listOf("c"), api.serverActions().map { it.id })
    }

    @Test
    fun faultsAreNotStoredAsIdempotentResults() = runTest {
        val api = FakeRemoteApi()
        api.failNextWithTransient = 1
        assertTrue(api.createAction("op1", ra("a")) is RemoteResult.Transient)
        assertTrue(api.serverActions().isEmpty())
        api.unauthorized = true
        assertTrue(api.createAction("op1", ra("a")) is RemoteResult.Unauthorized)
        api.unauthorized = false
        api.offline = true
        assertTrue(api.listActions() is RemoteResult.Transient)
        api.offline = false
        assertTrue(api.createAction("op1", ra("a")) is RemoteResult.Success)
        assertEquals(1, api.serverActions().size)
    }

    @Test
    fun droppedResponseAppliesWriteAndReplayReturnsSameResult() = runTest {
        val api = FakeRemoteApi()
        api.dropNextResponses = 1
        assertTrue(api.createAction("op1", ra("a")) is RemoteResult.Transient)
        assertEquals(1, api.serverActions().size)
        val r = api.createAction("op1", ra("a")) as RemoteResult.Success
        assertEquals(1L, r.value.version)
        assertEquals(1, api.serverActions().size)
    }

    @Test
    fun stateSurvivesRestartIncludingProcessedOpIds() = runTest {
        val file = tmp.newFile("server.json")
        file.delete()
        val first = FakeRemoteApi(file)
        first.createAction("op1", ra("a"))
        first.updateAction("op2", ra("a", 7.0), 1)
        first.deleteAction("op3", "gone", 1) // NotFound também fica guardado

        val second = FakeRemoteApi(file)
        assertEquals(7.0, second.serverActions().single().quantity, 0.0)
        assertEquals(2L, second.serverActions().single().version)
        // opId antigo: devolve o resultado guardado sem reaplicar
        val replay = second.updateAction("op2", ra("a", 7.0), 1) as RemoteResult.Success
        assertEquals(2L, replay.value.version)
        assertEquals(2L, second.serverActions().single().version)
        assertTrue(second.deleteAction("op3", "gone", 1) is RemoteResult.NotFound)
        val c = second.createAction("op1", ra("a")) as RemoteResult.Success
        assertEquals(1L, c.value.version)
    }
}
