package pt.ubi.di.pdm.ecotrack.ui.inicio

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import pt.ubi.di.pdm.ecotrack.data.SyncSummary
import pt.ubi.di.pdm.ecotrack.domain.ActionType
import pt.ubi.di.pdm.ecotrack.ui.FakeActionRepository
import pt.ubi.di.pdm.ecotrack.ui.MainDispatcherRule
import pt.ubi.di.pdm.ecotrack.ui.sync.SyncBannerKind
import java.time.LocalDate

class InicioViewModelTest {
    @get:Rule val main = MainDispatcherRule()

    private val repo = FakeActionRepository()
    private val name = MutableStateFlow<String?>("ana")
    private val online = MutableStateFlow(true)

    private fun kotlinx.coroutines.test.TestScope.vm() =
        collecting(InicioViewModel(repo, name, online, fixedClock()).state)

    @Test fun todaysImpactOnlyCountsToday() = runTest {
        repo.actions.value = listOf(
            act("walk", TODAY, ActionType.CAMINHAR, 5.0),
            act("shower", TODAY, ActionType.DUCHE_CURTO, 1.0),
            act("yesterday", TODAY.minusDays(1), ActionType.CAMINHAR, 50.0),
        )
        val s = vm().value
        assertEquals(1.2, s.todayCo2Kg, 1e-9)
        assertEquals(45.0, s.todayWaterL, 1e-9)
    }

    @Test fun emptyState() = runTest {
        val s = vm().value
        assertEquals(emptyList<RecentAction>(), s.recent)
        assertEquals(0, s.streak)
        assertEquals(1, s.level)
        assertEquals(0, s.xpInLevel)
        assertEquals(List(7) { false }, s.week)
        assertNull(s.weekChangePercent)
    }

    @Test fun recentAreNewestFirstAndCapped() = runTest {
        repo.actions.value = (1..6).map { act("a$it", TODAY, hour = it) }
        val s = vm().value
        assertEquals(listOf("a6", "a5", "a4", "a3"), s.recent.map { it.id })
        assertEquals(listOf("a6", "a5", "a4"), s.recent.take(InicioUiState.PHONE_RECENT).map { it.id })
    }

    @Test fun deletedNeverAppears() = runTest {
        repo.actions.value = listOf(act("gone", TODAY, deleted = true), act("kept", TODAY.minusDays(1)))
        assertEquals(listOf("kept"), vm().value.recent.map { it.id })
    }

    @Test fun relativeTimes() = runTest {
        // relógio fixo: 26/11 às 10:00
        repo.actions.value = listOf(
            act("min", TODAY, hour = 9, minute = 55),
            act("hours", TODAY, hour = 8),
            act("yest", TODAY.minusDays(1), hour = 23, minute = 30),
            act("old", LocalDate.of(2026, 11, 12)),
        )
        val byId = vm().value.recent.associate { it.id to it.time }
        assertEquals(RelativeTime.Minutes(5), byId["min"])
        assertEquals(RelativeTime.Hours(2), byId["hours"])
        assertEquals(RelativeTime.Yesterday, byId["yest"])
        assertEquals(RelativeTime.Date(LocalDate.of(2026, 11, 12)), byId["old"])
    }

    @Test fun justNowIsAtLeastOneMinute() {
        val clock = fixedClock()
        assertEquals(RelativeTime.Minutes(1), relativeTime(clock.millis(), clock))
        assertEquals(RelativeTime.Minutes(1), relativeTime(clock.millis() + 60_000, clock))
    }

    @Test fun streakWeekLevelAndXp() = runTest {
        // 2 ações recentes (50 XP) + 51 de 25 XP + 1 de 15 XP = 1340 XP: nível 3, 340 no nível
        val old = (1..51).map { act("x$it", TODAY.minusDays(30), xp = 25) } + act("y", TODAY.minusDays(30), xp = 15)
        repo.actions.value = streakOf(2) + old
        val s = vm().value
        assertEquals(2, s.streak)
        assertEquals(listOf(false, false, true, true, false, false, false), s.week)
        assertEquals(3, s.level)
        assertEquals(340, s.xpInLevel)
    }

    @Test fun weekCo2AndChangeAgainstPreviousWeek() = runTest {
        repo.actions.value = listOf(
            act("now1", TODAY, quantity = 10.0),
            act("now2", TODAY.minusDays(1), quantity = 10.0),
            act("prev", TODAY.minusDays(7), quantity = 10.0),
        )
        val s = vm().value
        assertEquals(4.8, s.weekCo2Kg, 1e-9)
        assertEquals(100, s.weekChangePercent)
        assertEquals(listOf(0.0, 0.0, 2.4, 2.4, 0.0, 0.0, 0.0), s.weekBars.map { Math.round(it.co2Kg * 10) / 10.0 })
    }

    @Test fun firstNameFromSessionName() = runTest {
        assertEquals("ana", vm().value.firstName)
        name.value = "  bruno silva"
        assertEquals("bruno", vm().value.firstName)
        name.value = null
        assertEquals("", vm().value.firstName)
    }

    @Test fun bannerFollowsSyncSummary() = runTest {
        repo.summary.value = SyncSummary(2, 0, 1L, null)
        online.value = false
        val vm = vm()
        assertEquals(SyncBannerKind.OFFLINE, vm.value.banner?.kind)
        repo.summary.value = SyncSummary(0, 0, 1L, null)
        assertNull(vm.value.banner)
    }

    @Test fun updatesWhenHistoryChanges() = runTest {
        val vm = vm()
        assertEquals(0.0, vm.value.todayCo2Kg, 1e-9)
        repo.actions.value = listOf(act("a", TODAY))
        assertEquals(1.2, vm.value.todayCo2Kg, 1e-9)
        assertEquals(1, vm.value.streak)
    }
}
