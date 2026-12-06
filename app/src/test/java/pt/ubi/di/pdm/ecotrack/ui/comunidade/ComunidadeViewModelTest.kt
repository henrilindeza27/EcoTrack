package pt.ubi.di.pdm.ecotrack.ui.comunidade

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import pt.ubi.di.pdm.ecotrack.community.AddFriendResult
import pt.ubi.di.pdm.ecotrack.community.CommunityRepository
import pt.ubi.di.pdm.ecotrack.community.FakeCommunityApi
import pt.ubi.di.pdm.ecotrack.community.RankScope
import pt.ubi.di.pdm.ecotrack.data.local.ActionEntity
import pt.ubi.di.pdm.ecotrack.discover.Notice
import pt.ubi.di.pdm.ecotrack.discover.ScreenMode
import pt.ubi.di.pdm.ecotrack.ui.FakeActionRepository
import pt.ubi.di.pdm.ecotrack.ui.MainDispatcherRule
import pt.ubi.di.pdm.ecotrack.ui.action
import java.time.ZoneId
import java.time.ZonedDateTime

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class ComunidadeViewModelTest {
    @get:Rule val main = MainDispatcherRule()
    @get:Rule val tmp = TemporaryFolder()

    private val zone = ZoneId.of("Europe/Lisbon")
    private val hour = 60 * 60 * 1000L

    // Quinta-feira 26/11/2026: a semana vai de segunda 23/11 00:00 a segunda 30/11 00:00.
    private val now = ZonedDateTime.of(2026, 11, 26, 10, 0, 0, 0, zone).toInstant().toEpochMilli()
    private val api = FakeCommunityApi(delayMs = 1_000)
    private val online = MutableStateFlow(true)
    private val actions = FakeActionRepository()

    private fun ms(day: Int, month: Int, h: Int, m: Int) =
        ZonedDateTime.of(2026, month, day, h, m, 0, 0, zone).toInstant().toEpochMilli()

    /** Uma ação desta semana que vale exatamente `co2` kg. */
    private fun act(id: String, co2: Double, at: Long = now - hour): ActionEntity = action(id, occurredAt = at).copy(co2Kg = co2)

    private fun repo() = CommunityRepository(tmp.root, api, { now }, Dispatchers.Unconfined)

    private suspend fun seed(scope: RankScope, agoMs: Long) {
        CommunityRepository(tmp.root, FakeCommunityApi(), { now - agoMs }, Dispatchers.Unconfined).forUser("u", scope).refresh()
    }

    private fun TestScope.vm(): ComunidadeViewModel {
        val r = repo()
        val vm = ComunidadeViewModel({ r.forUser("u", it) }, actions, online, { now }, zone, friends = api)
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.state.collect {} }
        return vm
    }

    private fun ComunidadeUiState.all() = podium + rest

    @Test fun userInPodiumWhenAmongTopThree() = runTest {
        actions.actions.value = listOf(act("a", 7.0))
        val vm = vm()
        advanceUntilIdle()

        val s = vm.state.value
        assertEquals(listOf("Rita", "João", "Tu"), s.podium.map { if (it.isMe) "Tu" else it.name })
        assertEquals(listOf("Miguel", "Ana", "Pedro"), s.rest.map { it.name })
        assertEquals(listOf(4, 5, 6), s.rest.map { it.position })
        assertEquals(3, s.podium.single { it.isMe }.position)
        assertEquals(7.0, s.podium.single { it.isMe }.co2Kg, 1e-9)
    }

    @Test fun userInListWhenBelowTopThree() = runTest {
        actions.actions.value = listOf(act("a", 4.5))
        val vm = vm()
        advanceUntilIdle()

        val s = vm.state.value
        assertEquals(listOf("Rita", "João", "Miguel"), s.podium.map { it.name })
        assertEquals(listOf("Ana", "Tu", "Pedro"), s.rest.map { if (it.isMe) "Tu" else it.name })
        assertEquals(5, s.rest.single { it.isMe }.position)
    }

    @Test fun userWithNoActionsIsLastWithZero() = runTest {
        val vm = vm()
        advanceUntilIdle()

        val me = vm.state.value.rest.last()
        assertEquals(true, me.isMe)
        assertEquals(6, me.position)
        assertEquals(0.0, me.co2Kg, 1e-9)
    }

    @Test fun userAppearsExactlyOnceInEveryScope() = runTest {
        actions.actions.value = listOf(act("a", 7.0))
        val vm = vm()
        advanceUntilIdle()
        assertEquals(1, vm.state.value.all().count { it.isMe })
        assertEquals(6, vm.state.value.all().size)

        vm.setScope(RankScope.GLOBAL)
        advanceUntilIdle()

        assertEquals(1, vm.state.value.all().count { it.isMe })
        assertEquals(FakeCommunityApi.GLOBAL.size + 1, vm.state.value.all().size)
    }

    @Test fun tieKeepsOtherPersonAhead() = runTest {
        actions.actions.value = listOf(act("a", 9.4))
        val vm = vm()
        advanceUntilIdle()

        assertEquals(listOf("Rita", "Tu", "João"), vm.state.value.podium.map { if (it.isMe) "Tu" else it.name })
    }

    @Test fun onlyActionsOfThisWeekCount() = runTest {
        actions.actions.value = listOf(
            act("domingo-anterior", 100.0, ms(22, 11, 23, 59)), // fora: semana passada
            act("segunda", 1.0, ms(23, 11, 0, 0)), // dentro: início da semana
            act("hoje", 2.0, now),
            act("segunda-seguinte", 100.0, ms(30, 11, 0, 0)), // fora: próxima semana
            act("apagada", 100.0).copy(deleted = true), // fora: apagada
        )
        val vm = vm()
        advanceUntilIdle()

        assertEquals(3.0, vm.state.value.all().single { it.isMe }.co2Kg, 1e-9)
    }

    @Test fun rankingFollowsNewActionsLive() = runTest {
        val vm = vm()
        advanceUntilIdle()
        assertEquals(6, vm.state.value.all().single { it.isMe }.position)

        actions.actions.value = listOf(act("a", 20.0))

        assertEquals(1, vm.state.value.podium.first().position)
        assertEquals(true, vm.state.value.podium.first().isMe)
    }

    @Test fun switchingScopeShowsThatScopeAndAsksItsServer() = runTest {
        val vm = vm()
        advanceUntilIdle()
        assertEquals(RankScope.AMIGOS, vm.state.value.scope)
        assertEquals(1, api.calls)

        vm.setScope(RankScope.GLOBAL)
        advanceUntilIdle()

        val s = vm.state.value
        assertEquals(RankScope.GLOBAL, s.scope)
        assertEquals(2, api.calls)
        assertEquals("Sofia", s.podium.first().name)
        assertEquals(FakeCommunityApi.GLOBAL.size + 1, s.all().size)
    }

    @Test fun chipIsRefreshingWhileLoadingThenSynced() = runTest {
        val vm = vm()
        assertEquals(ScreenMode.LOADING, vm.state.value.mode)
        assertEquals(RankChip.REFRESHING, vm.state.value.chip)

        advanceUntilIdle()

        assertEquals(RankChip.SYNCED, vm.state.value.chip)
        assertNull(vm.state.value.notice)
    }

    @Test fun chipIsCachedForOldCacheThatNeedsNoRefresh() = runTest {
        seed(RankScope.AMIGOS, agoMs = 10 * 60 * 1000L)
        seed(RankScope.GLOBAL, agoMs = 10 * 60 * 1000L)
        val vm = vm()
        advanceUntilIdle()
        assertEquals("Amigos atualiza sempre ao abrir", 1, api.calls)

        vm.setScope(RankScope.GLOBAL)
        advanceUntilIdle()
        assertEquals("Global com cache recente não volta a pedir", 1, api.calls)
        assertEquals(ScreenMode.CONTENT, vm.state.value.mode)
        assertEquals(RankChip.CACHED, vm.state.value.chip)
    }

    @Test fun chipShowsRefreshingOverStaleCache() = runTest {
        seed(RankScope.AMIGOS, agoMs = 2 * hour)
        val vm = vm()

        assertEquals(ScreenMode.CONTENT, vm.state.value.mode)
        assertEquals(RankChip.REFRESHING, vm.state.value.chip)
    }

    @Test fun errorWithCacheKeepsRankingChipCachedAndShowsNotice() = runTest {
        seed(RankScope.AMIGOS, agoMs = 2 * hour)
        api.failNext = 1
        val vm = vm()
        advanceUntilIdle()

        val s = vm.state.value
        assertEquals(ScreenMode.CONTENT, s.mode)
        assertEquals(6, s.all().size)
        assertEquals(RankChip.CACHED, s.chip)
        assertEquals(Notice.NO_RESPONSE, s.notice)
    }

    @Test fun offlineChipAndNotice() = runTest {
        seed(RankScope.AMIGOS, agoMs = 2 * hour)
        api.offline = true
        online.value = false
        val vm = vm()
        advanceUntilIdle()

        assertEquals(RankChip.OFFLINE, vm.state.value.chip)
        assertEquals(Notice.OFFLINE, vm.state.value.notice)
        assertEquals(6, vm.state.value.all().size)
    }

    @Test fun errorWithoutCacheShowsEmptyStateAndRetryRecovers() = runTest {
        api.failNext = 1
        val vm = vm()
        advanceUntilIdle()

        assertEquals(ScreenMode.EMPTY, vm.state.value.mode)
        assertEquals(emptyList<RankRow>(), vm.state.value.all())
        assertNull(vm.state.value.chip)

        vm.retry()
        advanceUntilIdle()

        assertEquals(ScreenMode.CONTENT, vm.state.value.mode)
        assertEquals(RankChip.SYNCED, vm.state.value.chip)
        assertEquals(2, api.calls)
    }

    @Test fun friendCodeAddAndRemove() = runTest {
        val vm = vm()
        vm.setScope(RankScope.GLOBAL)
        advanceUntilIdle()
        assertEquals(FakeCommunityApi.MY_CODE, vm.friendCode.value)

        val results = mutableListOf<AddFriendResult>()
        vm.addFriend(FakeCommunityApi.MY_CODE) { results += it }
        vm.addFriend("ZZZZZZ") { results += it }
        vm.addFriend(" carta7 ") { results += it }
        advanceUntilIdle()
        assertEquals(listOf(AddFriendResult.SELF, AddFriendResult.NOT_FOUND, AddFriendResult.ADDED), results)
        assertEquals("depois de adicionar mostra os Amigos", RankScope.AMIGOS, vm.state.value.scope)
        assertEquals("carla", vm.state.value.all().single { it.name == "Carla" }.id)

        var removed = false
        vm.removeFriend("carla") { removed = it }
        advanceUntilIdle()
        assertEquals(true, removed)
        assertEquals(null, vm.state.value.all().firstOrNull { it.name == "Carla" })
    }
}
