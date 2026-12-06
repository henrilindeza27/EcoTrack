package pt.ubi.di.pdm.ecotrack.discover

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class DiscoverRepositoryTest {
    @get:Rule val tmp = TemporaryFolder()

    private var now = 10_000_000L
    private val api = FakeDiscoverApi()
    private val hour = 60 * 60 * 1000L

    /** Cada chamada é como arrancar a app de novo: cria um repositório sobre a mesma pasta. */
    private fun repo(a: DiscoverApi = api) = DiscoverRepository(tmp.root, a, { now }, Dispatchers.Unconfined)

    @Test fun firstFetchStoresDataAndTime() = runTest {
        val store = repo().forUser("u1")
        assertNull(store.state.value.data)
        assertTrue(store.isStale())

        store.refresh()

        val s = store.state.value
        assertEquals(FakeDiscoverApi.DEMO, s.data)
        assertEquals(now, s.fetchedAt)
        assertTrue(s.justFetched)
        assertFalse(s.refreshing)
        assertNull(s.error)
    }

    @Test fun failureWithoutCacheRecordsErrorAndNoData() = runTest {
        api.failNext = 1
        val store = repo().forUser("u1")

        store.refresh()

        val s = store.state.value
        assertNull(s.data)
        assertNull(s.fetchedAt)
        assertEquals("503", s.error)
        assertFalse(s.refreshing)
        assertTrue(store.isStale())
    }

    @Test fun failureWithCacheKeepsDataAndRecordsError() = runTest {
        val store = repo().forUser("u1")
        store.refresh()
        val fetchedAt = now
        now += 2 * hour
        api.offline = true

        store.refresh()

        val s = store.state.value
        assertEquals(FakeDiscoverApi.DEMO, s.data)
        assertEquals(fetchedAt, s.fetchedAt)
        assertEquals("offline", s.error)
        assertFalse(s.justFetched)
        // O ficheiro também não foi apagado: uma instância nova ainda a tem.
        assertEquals(FakeDiscoverApi.DEMO, repo().forUser("u1").state.value.data)
    }

    @Test fun successAfterErrorClearsError() = runTest {
        val store = repo().forUser("u1")
        api.failNext = 1
        store.refresh()
        assertNotNull(store.state.value.error)

        store.refresh()

        assertNull(store.state.value.error)
        assertEquals(FakeDiscoverApi.DEMO, store.state.value.data)
    }

    @Test fun cacheSurvivesNewInstance() = runTest {
        repo().forUser("u1").refresh()
        val fetchedAt = now
        now += 5 * 60 * 1000L

        val reborn = repo(FakeDiscoverApi().apply { offline = true }).forUser("u1")

        val s = reborn.state.value
        assertEquals(FakeDiscoverApi.DEMO, s.data)
        assertEquals(fetchedAt, s.fetchedAt)
        assertFalse(s.justFetched)
        assertNull(s.error)
    }

    @Test fun cacheOfOneAccountIsNotShownToAnother() = runTest {
        repo().forUser("u1").refresh()

        val other = repo().forUser("u2")
        assertNull(other.state.value.data)
        assertTrue(other.isStale())
        // Voltar à primeira conta continua a mostrar a sua cache.
        assertEquals(FakeDiscoverApi.DEMO, repo().forUser("u1").state.value.data)
    }

    @Test fun staleMeansMoreThanOneHour() = runTest {
        val store = repo().forUser("u1")
        store.refresh()
        assertEquals(1, api.calls)

        now += hour
        store.refreshIfStale()
        assertEquals("exatamente 1 h ainda não é mais de 1 h", 1, api.calls)

        now += 1
        store.refreshIfStale()
        assertEquals(2, api.calls)
        assertEquals(now, store.state.value.fetchedAt)
    }

    @Test fun unreadableCacheFileIsTreatedAsNoCache() = runTest {
        repo().forUser("u1").refresh()
        tmp.root.listFiles { f -> f.name.startsWith("discover_") }!!.single().writeText("{not json")

        val s = repo().forUser("u1").state.value

        assertNull(s.data)
        assertNull(s.fetchedAt)
    }

    @Test fun overlappingRefreshIsIgnored() = runTest {
        val slow = FakeDiscoverApi(delayMs = 1000)
        val store = repo(slow).forUser("u1")
        val first = launch { store.refresh() }
        testScheduler.runCurrent()
        assertTrue(store.state.value.refreshing)

        store.refresh() // já há uma a decorrer

        testScheduler.advanceUntilIdle()
        first.join()
        assertEquals(1, slow.calls)
    }
}
