package pt.ubi.di.pdm.ecotrack.ui.conquistas

import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import pt.ubi.di.pdm.ecotrack.domain.ActionType
import pt.ubi.di.pdm.ecotrack.domain.Medal
import pt.ubi.di.pdm.ecotrack.ui.FakeActionRepository
import pt.ubi.di.pdm.ecotrack.ui.MainDispatcherRule
import pt.ubi.di.pdm.ecotrack.ui.inicio.TODAY
import pt.ubi.di.pdm.ecotrack.ui.inicio.act
import pt.ubi.di.pdm.ecotrack.ui.inicio.collecting
import pt.ubi.di.pdm.ecotrack.ui.inicio.fixedClock
import pt.ubi.di.pdm.ecotrack.ui.inicio.streakOf
import java.time.LocalDate

class ConquistasViewModelTest {
    @get:Rule val main = MainDispatcherRule()

    private val repo = FakeActionRepository()

    private fun TestScope.state() = collecting(ConquistasViewModel(repo, fixedClock()).state)

    @Test fun emptyHasNineLockedMedals() = runTest {
        val s = state().value
        assertEquals(Medal.entries, s.medals.map { it.medal })
        assertEquals(9, s.medals.size)
        assertEquals(List(9) { false }, s.medals.map { it.unlocked })
        assertEquals(1, s.level)
        assertEquals(0, s.streak)
        assertEquals(0, s.bestStreak)
    }

    @Test fun unlockedFlagsFollowTheRules() = runTest {
        repo.actions.value = streakOf(7)
        val unlocked = state().value.medals.filter { it.unlocked }.map { it.medal }
        assertEquals(listOf(Medal.PRIMEIRO_PASSO, Medal.SETE_DIAS), unlocked)
    }

    @Test fun streakAndBestStreakAreIndependent() = runTest {
        // melhor sequência de 5 dias em outubro; atualmente 2 dias (ontem e hoje)
        repo.actions.value = streakOf(5, last = LocalDate.of(2026, 10, 10)).map { it.copy(id = "o" + it.id) } +
            listOf(act("y", TODAY.minusDays(1)), act("t", TODAY))
        val s = state().value
        assertEquals(2, s.streak)
        assertEquals(5, s.bestStreak)
    }

    @Test fun streakSurvivesUntilEndOfToday() = runTest {
        repo.actions.value = streakOf(3, last = TODAY.minusDays(1))
        val s = state().value
        assertEquals(3, s.streak)
        assertEquals(3, s.bestStreak)
    }

    @Test fun levelCardNumbers() = runTest {
        repo.actions.value = listOf(act("a", TODAY, xp = 1340))
        val s = state().value
        assertEquals(3, s.level)
        assertEquals(340, s.xpInLevel)
    }

    @Test fun moreMedalsAsHistoryGrows() = runTest {
        val state = state()
        repo.actions.value = listOf(act("a", TODAY, ActionType.BICICLETA, 100.0))
        assertEquals(
            listOf(Medal.PRIMEIRO_PASSO, Medal.BIKE_HERO),
            state.value.medals.filter { it.unlocked }.map { it.medal },
        )
    }
}
