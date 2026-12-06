package pt.ubi.di.pdm.ecotrack.community

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import pt.ubi.di.pdm.ecotrack.discover.FetchResult
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class CommunityRepositoryTest {
    @get:Rule val tmp = TemporaryFolder()

    private val api = FakeCommunityApi()
    private fun repo(a: CommunityApi = api) = CommunityRepository(tmp.root, a, { 1_000L }, Dispatchers.Unconfined)

    @Test fun eachScopeHasItsOwnCacheAndItSurvivesRestart() = runTest {
        val r = repo()
        r.forUser("u1", RankScope.AMIGOS).refresh()

        val reborn = repo(FakeCommunityApi().apply { offline = true })
        assertEquals(FakeCommunityApi.AMIGOS, reborn.forUser("u1", RankScope.AMIGOS).state.value.data)
        assertNull(reborn.forUser("u1", RankScope.GLOBAL).state.value.data)

        reborn.forUser("u1", RankScope.GLOBAL).refresh()
        assertEquals("sem ligação: não mexe na cache de Amigos", FakeCommunityApi.AMIGOS,
            reborn.forUser("u1", RankScope.AMIGOS).state.value.data)
    }

    @Test fun photosSurviveTheCache() = runTest {
        val withPhotos = listOf(RankEntry("Ana", 1.0, "xyz"), RankEntry("Rui", 2.0))
        val online = object : CommunityApi {
            override suspend fun weeklyRanking(scope: RankScope) = FetchResult.Success(withPhotos)
            override suspend fun myFriendCode() = null
            override suspend fun addFriend(code: String) = AddFriendResult.FAILED
            override suspend fun removeFriend(id: String) = false
        }
        repo(online).forUser("u1", RankScope.GLOBAL).refresh()

        val reborn = repo(FakeCommunityApi().apply { offline = true })
        assertEquals(withPhotos, reborn.forUser("u1", RankScope.GLOBAL).state.value.data)
    }

    @Test fun cacheOfOneAccountIsNotShownToAnother() = runTest {
        repo().forUser("u1", RankScope.GLOBAL).refresh()

        assertEquals(FakeCommunityApi.GLOBAL, repo().forUser("u1", RankScope.GLOBAL).state.value.data)
        assertNull(repo().forUser("u2", RankScope.GLOBAL).state.value.data)
    }

    @Test fun failureKeepsCachedRanking() = runTest {
        val store = repo().forUser("u1", RankScope.AMIGOS)
        store.refresh()
        api.failNext = 1

        store.refresh()

        assertEquals(FakeCommunityApi.AMIGOS, store.state.value.data)
        assertEquals("503", store.state.value.error)
    }
}
