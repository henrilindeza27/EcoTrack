package pt.ubi.di.pdm.ecotrack.data.remote

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import pt.ubi.di.pdm.ecotrack.data.remote.ServerRules.Decision
import pt.ubi.di.pdm.ecotrack.domain.ActionSource
import pt.ubi.di.pdm.ecotrack.domain.ActionType
import pt.ubi.di.pdm.ecotrack.domain.Impact

class ServerRulesTest {
    private fun act(quantity: Double = 2.0, version: Long = 0) = RemoteAction(
        id = "a1", type = ActionType.values().first(), quantity = quantity, co2Kg = 1.0, waterL = 2.0, xp = 5,
        occurredAt = 10, source = ActionSource.values().first(), updatedAt = 20, version = version,
    )

    @Test fun quantityLimits() {
        assertNotNull(ServerRules.validate(act(0.0)))
        assertNotNull(ServerRules.validate(act(-1.0)))
        assertNotNull(ServerRules.validate(act(Impact.MAX_QUANTITY + 0.01)))
        assertNull(ServerRules.validate(act(0.01)))
        assertNull(ServerRules.validate(act(Impact.MAX_QUANTITY)))
    }

    @Test fun createNewStartsAtVersionOne() {
        assertEquals(Decision.Apply(act(version = 1)), ServerRules.create(null, act(version = 7)))
    }

    @Test fun createExistingIdIsConflictWithServerCopy() {
        val server = act(version = 3)
        assertEquals(Decision.Conflict(server), ServerRules.create(server, act()))
    }

    @Test fun createInvalidWinsOverExisting() {
        assert(ServerRules.create(act(version = 3), act(0.0)) is Decision.Invalid)
    }

    @Test fun updateMatchingVersionBumpsByOne() {
        val new = act(quantity = 5.0)
        assertEquals(Decision.Apply(new.copy(version = 4)), ServerRules.update(act(version = 3), new, 3))
    }

    @Test fun updateStaleVersionIsConflict() {
        val server = act(version = 3)
        assertEquals(Decision.Conflict(server), ServerRules.update(server, act(), 2))
    }

    @Test fun updateNullBaseOnExistingIsConflict() {
        val server = act(version = 3)
        assertEquals(Decision.Conflict(server), ServerRules.update(server, act(), null))
    }

    @Test fun updateMissingIsNotFound() {
        assertEquals(Decision.NotFound, ServerRules.update(null, act(), 1))
    }

    @Test fun updateInvalidQuantity() {
        assert(ServerRules.update(act(version = 1), act(0.0), 1) is Decision.Invalid)
        assert(ServerRules.update(null, act(0.0), 1) is Decision.Invalid)
    }

    @Test fun deleteMatchingVersionApplies() {
        assertEquals(Decision.Apply(null), ServerRules.delete(act(version = 2), 2))
    }

    @Test fun deleteStaleOrNullBaseIsConflict() {
        val server = act(version = 2)
        assertEquals(Decision.Conflict(server), ServerRules.delete(server, 1))
        assertEquals(Decision.Conflict(server), ServerRules.delete(server, null))
    }

    @Test fun deleteMissingIsNotFound() {
        assertEquals(Decision.NotFound, ServerRules.delete(null, 1))
    }
}
