package pt.ubi.di.pdm.ecotrack.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import pt.ubi.di.pdm.ecotrack.data.local.ActionEntity
import pt.ubi.di.pdm.ecotrack.ui.inicio.LISBON
import pt.ubi.di.pdm.ecotrack.ui.inicio.TODAY
import pt.ubi.di.pdm.ecotrack.ui.inicio.act
import pt.ubi.di.pdm.ecotrack.ui.inicio.streakOf
import java.time.LocalDate
import java.time.ZoneId

class ProgressTest {
    private fun d(day: Int, month: Int = 11) = LocalDate.of(2026, month, day)
    private fun unlocked(actions: List<ActionEntity>) = Progress.unlockedMedals(actions, LISBON)
    private fun xp(total: Int) = listOf(act("x", TODAY, xp = total))

    // --- nível e XP ---

    @Test fun levelAndXpAtBoundaries() {
        assertEquals(1 to 0, Progress.level(emptyList()) to Progress.xpInLevel(emptyList()))
        assertEquals(1 to 499, Progress.level(xp(499)) to Progress.xpInLevel(xp(499)))
        assertEquals(2 to 0, Progress.level(xp(500)) to Progress.xpInLevel(xp(500)))
        assertEquals(3 to 340, Progress.level(xp(1340)) to Progress.xpInLevel(xp(1340)))
    }

    @Test fun xpIsSumAndIgnoresDeleted() {
        val list = listOf(act("a", TODAY, xp = 25), act("b", TODAY, xp = 25), act("c", TODAY, xp = 100, deleted = true))
        assertEquals(50, Progress.totalXp(list))
    }

    // --- streak ---

    @Test fun streakEmptyIsZero() = assertEquals(0, Progress.currentStreak(emptyList(), TODAY, LISBON))

    @Test fun streakEndingToday() =
        assertEquals(3, Progress.currentStreak(streakOf(3), TODAY, LISBON))

    @Test fun streakSurvivesWhenOnlyYesterday() =
        assertEquals(2, Progress.currentStreak(streakOf(2, last = TODAY.minusDays(1)), TODAY, LISBON))

    @Test fun streakBreaksAfterAWholeDayWithoutActions() =
        assertEquals(0, Progress.currentStreak(streakOf(5, last = TODAY.minusDays(2)), TODAY, LISBON))

    @Test fun gapBeforeTodayEndsTheRun() {
        val list = listOf(act("t", TODAY), act("old1", TODAY.minusDays(2)), act("old2", TODAY.minusDays(3)))
        assertEquals(1, Progress.currentStreak(list, TODAY, LISBON))
    }

    @Test fun severalActionsSameDayCountOnce() {
        val list = listOf(act("a", TODAY, hour = 8), act("b", TODAY, hour = 9), act("c", TODAY.minusDays(1)))
        assertEquals(2, Progress.currentStreak(list, TODAY, LISBON))
    }

    @Test fun streakCrossesMonthBoundary() {
        val list = listOf(act("a", d(30, 10)), act("b", d(31, 10)), act("c", d(1)))
        assertEquals(3, Progress.currentStreak(list, d(1), LISBON))
    }

    @Test fun deletedActionsDoNotCountForStreak() {
        val list = listOf(act("a", TODAY, deleted = true), act("b", TODAY.minusDays(1)))
        assertEquals(1, Progress.currentStreak(list, TODAY, LISBON))
    }

    @Test fun dayIsDecidedByTheGivenZone() {
        // 2026-11-25T20:00Z já é dia 26 em Tóquio, mas ainda dia 25 em Lisboa.
        val a = act("a", d(25), hour = 20).copy(occurredAt = java.time.Instant.parse("2026-11-25T20:00:00Z").toEpochMilli())
        assertEquals(1, Progress.currentStreak(listOf(a), d(26), ZoneId.of("Asia/Tokyo")))
        assertEquals(1, Progress.currentStreak(listOf(a), d(25), LISBON))
        assertEquals(0, Progress.currentStreak(listOf(a), d(28), ZoneId.of("Asia/Tokyo")))
    }

    @Test fun bestStreakIsLongestRunEver() {
        val list = streakOf(3, last = d(3)) + streakOf(5, last = d(20)).map { it.copy(id = "z" + it.id) }
        assertEquals(5, Progress.bestStreak(list, LISBON))
        assertEquals(0, Progress.bestStreak(emptyList(), LISBON))
    }

    // --- semana ---

    @Test fun weekIsMondayToSunday() {
        val list = listOf(act("mon", d(23)), act("thu", d(26)), act("nextWeek", d(30)), act("prevSun", d(22)))
        assertEquals(
            listOf(true, false, false, true, false, false, false),
            Progress.weekDays(list, TODAY, LISBON),
        )
    }

    @Test fun sundayBelongsToTheWeekThatStartedOnMonday() {
        assertEquals(d(23), Progress.weekStart(d(29)))
        assertEquals(listOf(true) + List(6) { false }, Progress.weekDays(listOf(act("m", d(23))), d(29), LISBON))
    }

    // --- medalhas, cada regra no limite exato ---

    @Test fun primeiroPasso() {
        assertFalse(Medal.PRIMEIRO_PASSO in unlocked(emptyList()))
        assertTrue(Medal.PRIMEIRO_PASSO in unlocked(listOf(act("a", TODAY))))
    }

    @Test fun seteDias() {
        assertFalse(Medal.SETE_DIAS in unlocked(streakOf(6)))
        assertTrue(Medal.SETE_DIAS in unlocked(streakOf(7)))
    }

    @Test fun trintaDias() {
        assertFalse(Medal.TRINTA_DIAS in unlocked(streakOf(29)))
        assertTrue(Medal.TRINTA_DIAS in unlocked(streakOf(30)))
    }

    @Test fun seteDiasUsesBestStreakNotCurrent() {
        val old = streakOf(7, last = d(10))
        assertTrue(Medal.SETE_DIAS in unlocked(old))
    }

    @Test fun aguaAmiga() {
        fun showers(n: Int) = (0 until n).map { act("w$it", TODAY, ActionType.DUCHE_CURTO, 1.0) }
        assertFalse(Medal.AGUA_AMIGA in unlocked(showers(4)))
        assertTrue(Medal.AGUA_AMIGA in unlocked(showers(5)))
    }

    @Test fun vegetariano() {
        assertFalse(Medal.VEGETARIANO in unlocked(listOf(act("v", TODAY, ActionType.PRATO_VEGETARIANO, 2.0))))
        assertTrue(Medal.VEGETARIANO in unlocked(listOf(act("v", TODAY, ActionType.PRATO_VEGETARIANO, 3.0))))
        val split = listOf(act("a", TODAY, ActionType.PRATO_VEGETARIANO, 1.0), act("b", TODAY, ActionType.PRATO_VEGETARIANO, 2.0))
        assertTrue(Medal.VEGETARIANO in unlocked(split))
    }

    @Test fun peLeve() {
        assertFalse(Medal.PE_LEVE in unlocked(listOf(act("a", TODAY, ActionType.CAMINHAR, 49.9))))
        assertTrue(Medal.PE_LEVE in unlocked(listOf(act("a", TODAY, ActionType.CAMINHAR, 50.0))))
        // outros transportes não contam
        assertFalse(Medal.PE_LEVE in unlocked(listOf(act("a", TODAY, ActionType.BICICLETA, 80.0))))
    }

    @Test fun reciclador() {
        fun glass(n: Int) = (0 until n).map { act("g$it", TODAY, ActionType.RECICLAGEM_VIDRO, 1.0) }
        assertFalse(Medal.RECICLADOR in unlocked(glass(9)))
        assertTrue(Medal.RECICLADOR in unlocked(glass(10)))
    }

    @Test fun bikeHero() {
        assertFalse(Medal.BIKE_HERO in unlocked(listOf(act("a", TODAY, ActionType.BICICLETA, 99.0))))
        assertTrue(Medal.BIKE_HERO in unlocked(listOf(act("a", TODAY, ActionType.BICICLETA, 100.0))))
    }

    @Test fun ecoHeroi() {
        assertFalse(Medal.ECO_HEROI in unlocked(xp(1999)))
        assertTrue(Medal.ECO_HEROI in unlocked(xp(2000)))
    }

    @Test fun deletedActionsUnlockNothing() {
        assertTrue(unlocked(listOf(act("a", TODAY, deleted = true))).isEmpty())
    }

    @Test fun nineMedalsInOrder() {
        assertEquals(
            listOf(
                Medal.PRIMEIRO_PASSO, Medal.SETE_DIAS, Medal.AGUA_AMIGA, Medal.VEGETARIANO, Medal.PE_LEVE,
                Medal.TRINTA_DIAS, Medal.RECICLADOR, Medal.BIKE_HERO, Medal.ECO_HEROI,
            ),
            Medal.entries,
        )
    }

    // --- totais ---

    private val mixed = listOf(
        act("walk", d(25), ActionType.CAMINHAR, 5.0),
        act("shower", d(26), ActionType.DUCHE_CURTO, 1.0),
        act("veg", d(26), ActionType.PRATO_VEGETARIANO, 2.0),
        act("late", d(27), ActionType.CAMINHAR, 10.0),
        act("gone", d(26), ActionType.CAMINHAR, 100.0, deleted = true),
    )

    @Test fun totalsForSingleDay() {
        val t = Progress.totals(mixed, DateRange(d(26), d(27)), LISBON)
        assertEquals(5.0, t.co2Kg, 1e-9)
        assertEquals(45.0, t.waterL, 1e-9)
        assertEquals(2, t.vegMeals)
        assertEquals(5.0, t.vegCo2Kg, 1e-9)
    }

    @Test fun totalsRangeEndIsExclusive() {
        assertEquals(1.2, Progress.totals(mixed, DateRange(d(25), d(26)), LISBON).co2Kg, 1e-9)
    }

    @Test fun totalsWithoutRangeCoverEverything() {
        val t = Progress.totals(mixed, null, LISBON)
        assertEquals(1.2 + 5.0 + 2.4, t.co2Kg, 1e-9)
    }

    @Test fun co2PerDayOverTheWeek() {
        val week = Progress.periodRange(Period.WEEK, TODAY)!!
        assertEquals(DateRange(d(23), d(30)), week)
        val perDay = Progress.co2PerDay(mixed, week, LISBON)
        assertEquals(listOf(0.0, 0.0, 1.2, 5.0, 2.4, 0.0, 0.0), perDay.map { Math.round(it * 10) / 10.0 })
    }

    // --- períodos e comparação ---

    @Test fun changePercent() {
        assertEquals(20, Progress.changePercent(12.0, 10.0))
        assertEquals(-20, Progress.changePercent(8.0, 10.0))
        assertEquals(0, Progress.changePercent(10.0, 10.0))
        assertNull(Progress.changePercent(5.0, 0.0))
    }

    @Test fun previousRanges() {
        assertEquals(DateRange(d(16), d(23)), Progress.previousRange(Period.WEEK, TODAY))
        assertEquals(DateRange(d(1, 10), d(1)), Progress.previousRange(Period.MONTH, TODAY))
        assertNull(Progress.previousRange(Period.TOTAL, TODAY))
        assertNull(Progress.periodRange(Period.TOTAL, TODAY))
    }

    @Test fun monthBarsAreWeeksOfTheMonth() {
        val bars = Progress.barRanges(Period.MONTH, TODAY)
        assertEquals(5, bars.size)
        assertEquals(DateRange(d(1), d(8)), bars.first())
        assertEquals(DateRange(d(29), d(1, 12)), bars.last())
    }

    @Test fun totalBarsAreTheLastSixMonths() {
        val bars = Progress.barRanges(Period.TOTAL, TODAY)
        assertEquals(6, bars.size)
        assertEquals(d(1, 6), bars.first().from)
        assertEquals(d(1, 11), bars.last().from)
        assertEquals(d(1, 12), bars.last().toExclusive)
    }

    @Test fun weekBarsAreSevenDays() {
        val bars = Progress.barRanges(Period.WEEK, TODAY)
        assertEquals(7, bars.size)
        assertEquals(d(23), bars.first().from)
        assertEquals(d(29), bars.last().from)
    }
}
