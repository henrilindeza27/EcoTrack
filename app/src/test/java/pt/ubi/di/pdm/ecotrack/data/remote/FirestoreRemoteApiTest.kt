package pt.ubi.di.pdm.ecotrack.data.remote

import com.google.firebase.FirebaseNetworkException
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.FirebaseFirestoreException.Code
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import pt.ubi.di.pdm.ecotrack.domain.ActionSource
import pt.ubi.di.pdm.ecotrack.domain.ActionType

// Robolectric: o construtor das exceções do Firebase usa TextUtils.
@RunWith(RobolectricTestRunner::class)
class FirestoreRemoteApiTest {
    private val sample = RemoteAction(
        id = "a1", type = ActionType.values().last(), quantity = 2.5, co2Kg = 1.25, waterL = 30.0, xp = 5,
        occurredAt = 1_700_000_000_000, source = ActionSource.values().last(), updatedAt = 1_700_000_000_500, version = 4,
    )

    @Test fun roundTrip() {
        assertEquals(sample, actionFromMap(sample.toMap()))
    }

    @Test fun integersReturnedAsLongOrDoubleAreAccepted() {
        val m = sample.toMap().toMutableMap()
        m["xp"] = 5L
        m["version"] = 4.0
        m["quantity"] = 2L
        m["occurredAt"] = 1_700_000_000_000.0
        assertEquals(sample.copy(quantity = 2.0), actionFromMap(m))
    }

    @Test fun invalidMapsGiveNull() {
        assertNull(actionFromMap(null))
        for (key in sample.toMap().keys) {
            assertNull("sem $key", actionFromMap(sample.toMap() - key))
        }
        assertNull(actionFromMap(sample.toMap() + ("type" to "NAO_EXISTE")))
        assertNull(actionFromMap(sample.toMap() + ("source" to "NAO_EXISTE")))
        assertNull(actionFromMap(sample.toMap() + ("quantity" to "2.5")))
        assertNull(actionFromMap(sample.toMap() + ("type" to 3)))
        assertNull(actionFromMap(sample.toMap() + ("version" to null)))
    }

    private fun fs(code: Code) = mapFirestoreError(FirebaseFirestoreException("x", code))

    @Test fun transientCodes() {
        for (c in listOf(Code.ABORTED, Code.UNAVAILABLE, Code.DEADLINE_EXCEEDED, Code.CANCELLED, Code.INTERNAL, Code.UNKNOWN, Code.RESOURCE_EXHAUSTED)) {
            assertTrue("$c", fs(c) is RemoteResult.Transient)
        }
    }

    @Test fun authCodes() {
        assertEquals(RemoteResult.Unauthorized, fs(Code.UNAUTHENTICATED))
        assertEquals(RemoteResult.Unauthorized, fs(Code.PERMISSION_DENIED))
    }

    @Test fun invalidCodes() {
        for (c in listOf(Code.INVALID_ARGUMENT, Code.FAILED_PRECONDITION, Code.OUT_OF_RANGE)) {
            assertTrue("$c", fs(c) is RemoteResult.Invalid)
        }
    }

    @Test fun otherCodesAreTransientNotDestructive() {
        assertTrue(fs(Code.NOT_FOUND) is RemoteResult.Transient)
    }

    @Test fun networkAndUnknownExceptionsAreTransient() {
        assertTrue(mapFirestoreError(FirebaseNetworkException("sem rede")) is RemoteResult.Transient)
        assertTrue(mapFirestoreError(IllegalStateException("boom")) is RemoteResult.Transient)
    }
}
