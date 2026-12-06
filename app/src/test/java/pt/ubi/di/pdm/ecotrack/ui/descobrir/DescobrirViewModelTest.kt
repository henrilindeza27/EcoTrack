package pt.ubi.di.pdm.ecotrack.ui.descobrir

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import pt.ubi.di.pdm.ecotrack.discover.DiscoverRepository
import pt.ubi.di.pdm.ecotrack.discover.FakeDiscoverApi
import pt.ubi.di.pdm.ecotrack.discover.Notice
import pt.ubi.di.pdm.ecotrack.discover.RelativeTime
import pt.ubi.di.pdm.ecotrack.discover.ScreenMode
import pt.ubi.di.pdm.ecotrack.ui.MainDispatcherRule
import java.time.ZoneId

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class DescobrirViewModelTest {
    @get:Rule val main = MainDispatcherRule()
    @get:Rule val tmp = TemporaryFolder()

    private val hour = 60 * 60 * 1000L
    private val now = 100 * hour
    private val api = FakeDiscoverApi(delayMs = 1_000)
    private val online = MutableStateFlow(true)

    private fun repo(clockMs: Long = now) = DiscoverRepository(tmp.root, api, { clockMs }, Dispatchers.Unconfined)

    /** Deixa na cache a resposta obtida há `agoMs`, como se fosse de uma execução anterior. */
    private suspend fun seed(agoMs: Long) {
        DiscoverRepository(tmp.root, FakeDiscoverApi(), { now - agoMs }, Dispatchers.Unconfined).forUser("u").refresh()
    }

    private fun TestScope.vm(): DescobrirViewModel {
        val vm = DescobrirViewModel(repo().forUser("u"), online, { now }, ZoneId.of("Europe/Lisbon"))
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.state.collect {} }
        return vm
    }

    @Test fun firstTimeWithoutCacheShowsLoading() = runTest {
        val vm = vm()

        val s = vm.state.value
        assertEquals(ScreenMode.LOADING, s.mode)
        assertNull(s.data)
        assertTrue(s.refreshing)
        assertNull(s.notice)
    }

    @Test fun afterLoadingShowsContentAsJustUpdated() = runTest {
        val vm = vm()
        advanceUntilIdle()

        val s = vm.state.value
        assertEquals(ScreenMode.CONTENT, s.mode)
        assertEquals(FakeDiscoverApi.DEMO, s.data)
        assertFalse(s.refreshing)
        assertTrue(s.fresh)
        assertEquals(RelativeTime.Now, s.updated)
        assertNull(s.notice)
    }

    @Test fun staleCacheIsShownWhileRefreshing() = runTest {
        seed(agoMs = 2 * hour)

        val vm = vm()

        val s = vm.state.value
        assertEquals(ScreenMode.CONTENT, s.mode)
        assertEquals(FakeDiscoverApi.DEMO, s.data)
        assertTrue("indicador de atualização", s.refreshing)
        assertFalse(s.fresh)
        assertEquals(RelativeTime.Hours(2), s.updated)
        assertNull(s.notice)
    }

    @Test fun errorWithCacheKeepsContentAndShowsNoResponseNotice() = runTest {
        seed(agoMs = 2 * hour)
        api.failNext = 1
        val vm = vm()
        advanceUntilIdle()

        val s = vm.state.value
        assertEquals(ScreenMode.CONTENT, s.mode)
        assertEquals(FakeDiscoverApi.DEMO, s.data)
        assertFalse(s.refreshing)
        assertEquals(Notice.NO_RESPONSE, s.notice)
        assertFalse(s.fresh)
        assertEquals(RelativeTime.Hours(2), s.updated)
    }

    @Test fun errorWithoutCacheShowsEmptyState() = runTest {
        api.failNext = 1
        val vm = vm()
        advanceUntilIdle()

        val s = vm.state.value
        assertEquals(ScreenMode.EMPTY, s.mode)
        assertNull(s.data)
        assertNull(s.notice)
        assertNull(s.updated)
    }

    @Test fun offlineWithCacheShowsOfflineNoticeInsteadOfNoResponse() = runTest {
        seed(agoMs = 2 * hour)
        api.offline = true
        online.value = false
        val vm = vm()
        advanceUntilIdle()

        val s = vm.state.value
        assertEquals(ScreenMode.CONTENT, s.mode)
        assertEquals(Notice.OFFLINE, s.notice)
    }

    @Test fun freshCacheIsShownWithoutAskingTheServer() = runTest {
        seed(agoMs = 5 * 60 * 1000L)

        val vm = vm()
        advanceUntilIdle()

        val s = vm.state.value
        assertEquals(0, api.calls)
        assertEquals(ScreenMode.CONTENT, s.mode)
        assertFalse(s.refreshing)
        assertFalse(s.fresh)
        assertEquals(RelativeTime.Minutes(5), s.updated)
    }

    @Test fun retryAsksAgainAndRecovers() = runTest {
        api.failNext = 1
        val vm = vm()
        advanceUntilIdle()
        assertEquals(ScreenMode.EMPTY, vm.state.value.mode)
        assertEquals(1, api.calls)

        vm.retry()
        assertEquals("a tentar outra vez mostra o carregamento", ScreenMode.LOADING, vm.state.value.mode)
        advanceUntilIdle()

        assertEquals(2, api.calls)
        assertEquals(ScreenMode.CONTENT, vm.state.value.mode)
        assertNull(vm.state.value.notice)
    }

    @Test fun filterDefaultsToTipsAndCanChange() = runTest {
        val vm = vm()
        assertEquals(DiscoverFilter.DICAS, vm.state.value.filter)

        vm.setFilter(DiscoverFilter.AR)

        assertEquals(DiscoverFilter.AR, vm.state.value.filter)
    }
}
