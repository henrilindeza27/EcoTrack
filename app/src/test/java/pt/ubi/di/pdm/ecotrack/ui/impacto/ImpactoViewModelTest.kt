package pt.ubi.di.pdm.ecotrack.ui.impacto

import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import pt.ubi.di.pdm.ecotrack.domain.ActionType
import pt.ubi.di.pdm.ecotrack.domain.Period
import pt.ubi.di.pdm.ecotrack.ui.FakeActionRepository
import pt.ubi.di.pdm.ecotrack.ui.MainDispatcherRule
import pt.ubi.di.pdm.ecotrack.ui.inicio.TODAY
import pt.ubi.di.pdm.ecotrack.ui.inicio.act
import pt.ubi.di.pdm.ecotrack.ui.inicio.collecting
import pt.ubi.di.pdm.ecotrack.ui.inicio.fixedClock
import java.time.LocalDate

class ImpactoViewModelTest {
    @get:Rule val main = MainDispatcherRule()

    private val repo = FakeActionRepository()

    private fun d(day: Int, month: Int = 11, year: Int = 2026) = LocalDate.of(year, month, day)

    /** 10 km a caminhar = 2,4 kg CO2. */
    private fun walk(id: String, date: LocalDate) = act(id, date, ActionType.CAMINHAR, 10.0)

    private fun TestScope.vm() = ImpactoViewModel(repo, fixedClock()).also { collecting(it.state) }

    @Test fun weekIsTheDefaultWithSevenDailyBars() = runTest {
        repo.actions.value = listOf(walk("mon", d(23)), walk("thu", d(26)), walk("prev", d(18)), walk("oct", d(1, 10)))
        val s = vm().state.value
        assertEquals(Period.WEEK, s.period)
        assertEquals(4.8, s.co2Kg, 1e-9)
        assertEquals(listOf(2.4, 0.0, 0.0, 2.4, 0.0, 0.0, 0.0), s.bars.map { Math.round(it.co2Kg * 10) / 10.0 })
        assertEquals(100, s.changePercent) // semana anterior: 2,4 kg
    }

    @Test fun negativeChange() = runTest {
        repo.actions.value = listOf(walk("now", TODAY), walk("p1", d(17)), walk("p2", d(18)))
        assertEquals(-50, vm().state.value.changePercent)
    }

    @Test fun noChangeWhenPreviousPeriodIsEmpty() = runTest {
        repo.actions.value = listOf(walk("now", TODAY))
        assertNull(vm().state.value.changePercent)
    }

    @Test fun monthHasOneBarPerWeekOfTheMonth() = runTest {
        repo.actions.value = listOf(walk("a", d(3)), walk("b", d(26)), walk("c", d(30)), walk("oct", d(20, 10)))
        val vm = vm()
        vm.select(Period.MONTH)
        val s = vm.state.value
        assertEquals(Period.MONTH, s.period)
        assertEquals(7.2, s.co2Kg, 1e-9)
        assertEquals(listOf(2.4, 0.0, 0.0, 2.4, 2.4), s.bars.map { Math.round(it.co2Kg * 10) / 10.0 })
        assertEquals(200, s.changePercent) // outubro: 2,4 kg
    }

    @Test fun totalCountsEverythingButBarsShowOnlyTheLastSixMonths() = runTest {
        repo.actions.value = listOf(walk("nov", d(26)), walk("sep", d(5, 9)), walk("jan", d(5, 1)))
        val vm = vm()
        vm.select(Period.TOTAL)
        val s = vm.state.value
        assertEquals(7.2, s.co2Kg, 1e-9)
        assertEquals(6, s.bars.size)
        assertEquals(listOf(0.0, 0.0, 0.0, 2.4, 0.0, 2.4), s.bars.map { Math.round(it.co2Kg * 10) / 10.0 })
        assertEquals(d(1, 6), s.bars.first().range.from)
        assertNull(s.changePercent)
    }

    @Test fun waterAndVegetarianMealsFollowThePeriod() = runTest {
        repo.actions.value = listOf(
            act("s1", TODAY, ActionType.DUCHE_CURTO, 1.0),
            act("s2", TODAY, ActionType.DUCHE_CURTO, 1.0),
            act("s3", d(24), ActionType.DUCHE_CURTO, 1.0),
            act("v", TODAY, ActionType.PRATO_VEGETARIANO, 3.0),
            act("old", d(1, 10), ActionType.DUCHE_CURTO, 1.0),
        )
        val vm = vm()
        val week = vm.state.value
        assertEquals(135.0, week.waterL, 1e-9)
        assertEquals(3, week.vegMeals)
        assertEquals(7.5, week.vegCo2Kg, 1e-9)
        vm.select(Period.TOTAL)
        assertEquals(180.0, vm.state.value.waterL, 1e-9)
    }

    @Test fun noDataMeansZeroBarsAndNoBarData() = runTest {
        val s = vm().state.value
        assertEquals(List(7) { 0.0 }, s.bars.map { Math.round(it.co2Kg * 10) / 10.0 })
        assertFalse(s.hasBarData)
        assertEquals(0.0, s.co2Kg, 1e-9)
        assertEquals(0, s.vegMeals)
    }

    @Test fun hasBarDataWhenThereIsCo2() = runTest {
        repo.actions.value = listOf(walk("a", TODAY))
        assertTrue(vm().state.value.hasBarData)
    }

    @Test fun deletedActionsAreIgnored() = runTest {
        repo.actions.value = listOf(act("gone", TODAY, deleted = true), walk("kept", TODAY))
        assertEquals(2.4, vm().state.value.co2Kg, 1e-9)
    }

    @Test fun updatesWhenHistoryChanges() = runTest {
        val vm = vm()
        assertEquals(0.0, vm.state.value.co2Kg, 1e-9)
        repo.actions.value = listOf(walk("a", TODAY))
        assertEquals(2.4, vm.state.value.co2Kg, 1e-9)
    }
}
