package pt.ubi.di.pdm.ecotrack.ui.inicio

import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import pt.ubi.di.pdm.ecotrack.domain.ActionType
import pt.ubi.di.pdm.ecotrack.domain.Medal
import pt.ubi.di.pdm.ecotrack.domain.SyncState
import pt.ubi.di.pdm.ecotrack.ui.FakeActionRepository
import pt.ubi.di.pdm.ecotrack.ui.MainDispatcherRule
import java.time.LocalDate

class AcaoRegistadaViewModelTest {
    @get:Rule val main = MainDispatcherRule()

    private val repo = FakeActionRepository()

    private fun TestScope.ready(id: String): AcaoRegistadaUiState.Ready =
        collecting(AcaoRegistadaViewModel(repo, id, fixedClock()).state).value as AcaoRegistadaUiState.Ready

    private fun yesterday(n: Int) = TODAY.minusDays(n.toLong())

    @Test fun showsXpAndImpactOfTheAction() = runTest {
        repo.actions.value = listOf(act("a", TODAY, ActionType.CAMINHAR, 5.0, xp = 25))
        val s = ready("a")
        assertEquals(25, s.xp)
        assertEquals(1.2, s.co2Kg, 1e-9)
        assertEquals(0.0, s.waterL, 1e-9)
    }

    @Test fun waterActionHasWaterImpact() = runTest {
        repo.actions.value = listOf(act("a", TODAY, ActionType.DUCHE_CURTO, 1.0))
        assertEquals(45.0, ready("a").waterL, 1e-9)
    }

    @Test fun newRecordWhenThisActionExtendsTheBestStreak() = runTest {
        repo.actions.value = listOf(act("y2", yesterday(2)), act("y1", yesterday(1)), act("a", TODAY))
        val s = ready("a")
        assertEquals(3, s.streak)
        assertTrue(s.newRecord)
    }

    @Test fun noRecordWhenAnOlderStreakIsLonger() = runTest {
        val old = streakOf(10, last = LocalDate.of(2026, 11, 10))
        repo.actions.value = old + listOf(act("y1", yesterday(1)), act("a", TODAY))
        val s = ready("a")
        assertEquals(2, s.streak)
        assertFalse(s.newRecord)
    }

    @Test fun noRecordWhenStreakDidNotGrow() = runTest {
        // segunda ação no mesmo dia: o streak (2) já era o melhor antes dela
        repo.actions.value = listOf(act("y1", yesterday(1)), act("first", TODAY, hour = 8), act("second", TODAY, hour = 9))
        val s = ready("second")
        assertEquals(2, s.streak)
        assertFalse(s.newRecord)
    }

    @Test fun firstEverActionIsNotARecordButUnlocksPrimeiroPasso() = runTest {
        repo.actions.value = listOf(act("a", TODAY))
        val s = ready("a")
        assertEquals(1, s.streak)
        assertFalse(s.newRecord)
        assertEquals(Medal.PRIMEIRO_PASSO, s.unlockedMedal)
    }

    @Test fun medalAlreadyOwnedIsNotReannounced() = runTest {
        repo.actions.value = listOf(act("old", yesterday(3)), act("a", TODAY))
        assertNull(ready("a").unlockedMedal)
    }

    @Test fun medalUnlockedByThisActionOnly() = runTest {
        val showers = (1..4).map { act("w$it", yesterday(it + 5), ActionType.DUCHE_CURTO, 1.0) }
        repo.actions.value = showers + act("fifth", TODAY, ActionType.DUCHE_CURTO, 1.0)
        assertEquals(Medal.AGUA_AMIGA, ready("fifth").unlockedMedal)
        // a mesma medalha não é "desta" ação se já existia sem ela
        repo.actions.value = showers + act("fifth", yesterday(1), ActionType.DUCHE_CURTO, 1.0) + act("sixth", TODAY, ActionType.DUCHE_CURTO, 1.0)
        assertNull(ready("sixth").unlockedMedal)
    }

    @Test fun severalUnlockedShowsTheFirstInMedalOrder() = runTest {
        // 6 dias seguidos (ontem para trás) com 4 duches + hoje o 5.º duche: desbloqueia "7 dias" e "Água amiga"
        val before = (1..6).map { n ->
            act("d$n", yesterday(n), if (n <= 4) ActionType.DUCHE_CURTO else ActionType.CAMINHAR, if (n <= 4) 1.0 else 5.0)
        }
        repo.actions.value = before + act("today", TODAY, ActionType.DUCHE_CURTO, 1.0)
        assertEquals(Medal.SETE_DIAS, ready("today").unlockedMedal)
    }

    @Test fun unknownIdIsNotFound() = runTest {
        repo.actions.value = listOf(act("a", TODAY))
        val state = collecting(AcaoRegistadaViewModel(repo, "nope", fixedClock()).state).value
        assertEquals(AcaoRegistadaUiState.NotFound, state)
    }

    @Test fun deletedActionIsNotFound() = runTest {
        repo.actions.value = listOf(act("a", TODAY, deleted = true))
        assertEquals(AcaoRegistadaUiState.NotFound, collecting(AcaoRegistadaViewModel(repo, "a", fixedClock()).state).value)
    }

    @Test fun syncStateFollowsTheRepository() = runTest {
        repo.actions.value = listOf(act("a", TODAY, syncState = SyncState.PENDING))
        val state = collecting(AcaoRegistadaViewModel(repo, "a", fixedClock()).state)
        assertEquals(SyncState.PENDING, (state.value as AcaoRegistadaUiState.Ready).syncState)
        repo.actions.value = listOf(act("a", TODAY, syncState = SyncState.SYNCED))
        assertEquals(SyncState.SYNCED, (state.value as AcaoRegistadaUiState.Ready).syncState)
        repo.actions.value = listOf(act("a", TODAY, syncState = SyncState.NEEDS_ATTENTION))
        assertEquals(SyncState.NEEDS_ATTENTION, (state.value as AcaoRegistadaUiState.Ready).syncState)
    }
}
