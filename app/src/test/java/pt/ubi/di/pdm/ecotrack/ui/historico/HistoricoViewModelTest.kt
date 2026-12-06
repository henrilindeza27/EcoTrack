package pt.ubi.di.pdm.ecotrack.ui.historico

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import pt.ubi.di.pdm.ecotrack.data.SyncSummary
import pt.ubi.di.pdm.ecotrack.domain.ActionType
import pt.ubi.di.pdm.ecotrack.domain.Category
import pt.ubi.di.pdm.ecotrack.domain.SyncState
import pt.ubi.di.pdm.ecotrack.ui.FakeActionRepository
import pt.ubi.di.pdm.ecotrack.ui.MainDispatcherRule
import pt.ubi.di.pdm.ecotrack.ui.action
import pt.ubi.di.pdm.ecotrack.ui.sync.SyncBannerKind
import java.time.Clock
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.ZonedDateTime

@OptIn(ExperimentalCoroutinesApi::class)
class HistoricoViewModelTest {
    @get:Rule val main = MainDispatcherRule()

    private val zone = ZoneId.of("Europe/Lisbon")
    private val now = ZonedDateTime.of(2026, 11, 26, 10, 0, 0, 0, zone)
    private val clock = Clock.fixed(now.toInstant(), zone)
    private val online = MutableStateFlow(true)
    private val repo = FakeActionRepository()

    private fun millis(day: Int, month: Int, h: Int, m: Int) =
        ZonedDateTime.of(2026, month, day, h, m, 0, 0, zone).toInstant().toEpochMilli()

    private fun TestScope.vm(): HistoricoViewModel {
        val vm = HistoricoViewModel(repo, online, clock)
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.state.collect {} }
        return vm
    }

    @Test fun groupsByDay() = runTest {
        repo.actions.value = listOf(
            action("old", ActionType.BICICLETA, occurredAt = millis(12, 11, 18, 5)),
            action("today2", occurredAt = millis(26, 11, 8, 42), syncState = SyncState.PENDING),
            action("yest", occurredAt = millis(25, 11, 23, 30)),
            action("today1", ActionType.DUCHE_CURTO, 1.0, occurredAt = millis(26, 11, 9, 15)),
        )
        val items = vm().state.value.items
        assertEquals(
            listOf(
                HistoricoItem.Header(LocalDate.of(2026, 11, 26), RelativeDay.TODAY),
                "today1", "today2",
                HistoricoItem.Header(LocalDate.of(2026, 11, 25), RelativeDay.YESTERDAY),
                "yest",
                HistoricoItem.Header(LocalDate.of(2026, 11, 12), RelativeDay.OTHER),
                "old",
            ),
            items.map { if (it is HistoricoItem.Row) it.id else it },
        )
        val row = items[2] as HistoricoItem.Row
        assertEquals(LocalTime.of(8, 42), row.time)
        assertEquals(SyncState.PENDING, row.syncState)
    }

    @Test fun filterByCategory() = runTest {
        repo.actions.value = listOf(
            action("walk", occurredAt = millis(26, 11, 8, 0)),
            action("shower", ActionType.DUCHE_CURTO, 1.0, occurredAt = millis(26, 11, 9, 0)),
        )
        val vm = vm()
        vm.setFilter(Category.AGUA)
        val s = vm.state.value
        assertEquals(Category.AGUA, s.filter)
        assertEquals(listOf("shower"), s.items.filterIsInstance<HistoricoItem.Row>().map { it.id })
        vm.setFilter(null)
        assertEquals(2, vm.state.value.items.filterIsInstance<HistoricoItem.Row>().size)
    }

    @Test fun deletedNeverShown() = runTest {
        repo.actions.value = listOf(
            action("gone", deleted = true, occurredAt = millis(26, 11, 8, 0)),
            action("kept", occurredAt = millis(26, 11, 9, 0)),
        )
        assertEquals(listOf("kept"), vm().state.value.items.filterIsInstance<HistoricoItem.Row>().map { it.id })
    }

    @Test fun emptyNeverSyncedOffline() = runTest {
        repo.summary.value = SyncSummary(0, 0, null, null)
        online.value = false
        assertEquals(HistoricoEmpty.NEVER_SYNCED_OFFLINE, vm().state.value.empty)
    }

    @Test fun emptyNeverSyncedButOnlineIsPlainEmpty() = runTest {
        repo.summary.value = SyncSummary(0, 0, null, null)
        assertEquals(HistoricoEmpty.NO_ACTIONS, vm().state.value.empty)
    }

    @Test fun emptyAfterSyncOffline() = runTest {
        online.value = false
        assertEquals(HistoricoEmpty.NO_ACTIONS, vm().state.value.empty)
    }

    @Test fun emptyFilter() = runTest {
        repo.actions.value = listOf(action("walk", occurredAt = millis(26, 11, 8, 0)))
        val vm = vm()
        assertNull(vm.state.value.empty)
        vm.setFilter(Category.ENERGIA)
        assertEquals(HistoricoEmpty.FILTER_EMPTY, vm.state.value.empty)
    }

    @Test fun bannerFollowsSummaryAndConnectivity() = runTest {
        repo.summary.value = SyncSummary(2, 0, 1L, null)
        online.value = false
        val vm = vm()
        assertEquals(SyncBannerKind.OFFLINE, vm.state.value.banner?.kind)
        online.value = true
        assertEquals(SyncBannerKind.SYNCING, vm.state.value.banner?.kind)
    }

    @Test fun deleteCallsRepository() = runTest {
        vm().delete("abc")
        assertEquals(listOf("abc"), repo.deleted)
    }
}
