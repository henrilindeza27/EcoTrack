package pt.ubi.di.pdm.ecotrack.reminders

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import pt.ubi.di.pdm.ecotrack.settings.Settings
import java.time.Duration
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime

class ReminderLogicTest {
    // 2026-11-25 é quarta-feira (dia escolhido por omissão)
    private val wednesday = LocalDate.of(2026, 11, 25)
    private val saturday = LocalDate.of(2026, 11, 28)
    private val settings = Settings()

    private fun message(
        s: Settings = settings, today: LocalDate = wednesday, permitted: Boolean = true,
        days: Set<LocalDate> = emptySet(),
    ) = reminderMessage(s, today, permitted, days)

    @Test fun notifiesOnAChosenDayWithoutActionToday() {
        assertEquals(ReminderMessage.Simple, message())
    }

    @Test fun silentOnANonChosenDay() = assertNull(message(today = saturday))

    @Test fun silentWhenNotificationsOffReminderOffOrNoPermission() {
        assertNull(message(settings.copy(notificationsEnabled = false)))
        assertNull(message(settings.copy(dailyReminder = false)))
        assertNull(message(permitted = false))
    }

    @Test fun actionTodayStillNotifiesWithItsOwnText() {
        assertEquals(ReminderMessage.Done, message(days = setOf(wednesday, wednesday.minusDays(1))))
        assertNull(message(today = saturday, days = setOf(saturday)))
    }

    @Test fun streakAtRiskUsesTheStreakMessage() {
        val days = setOf(wednesday.minusDays(1), wednesday.minusDays(2), wednesday.minusDays(3))
        assertEquals(ReminderMessage.Streak(3), message(days = days))
    }

    @Test fun streakAlertOffOrNoStreakFallsBackToTheSimpleText() {
        val days = setOf(wednesday.minusDays(1))
        assertEquals(ReminderMessage.Simple, message(settings.copy(streakAlert = false), days = days))
        assertEquals(ReminderMessage.Simple, message(days = setOf(wednesday.minusDays(2)))) // streak já quebrado
    }

    @Test fun streakCountsConsecutiveDaysFromTodayOrYesterday() {
        assertEquals(0, currentStreak(emptySet(), wednesday))
        assertEquals(2, currentStreak(setOf(wednesday, wednesday.minusDays(1), wednesday.minusDays(3)), wednesday))
        assertEquals(1, currentStreak(setOf(wednesday.minusDays(1)), wednesday))
        assertEquals(0, currentStreak(setOf(wednesday.minusDays(2)), wednesday))
    }

    private val zone = ZoneId.of("UTC")
    private fun at(h: Int, m: Int, day: Int = 25) = ZonedDateTime.of(2026, 11, day, h, m, 0, 0, zone)

    @Test fun delayIsToTodayWhenTheTimeIsStillAhead() =
        assertEquals(Duration.ofHours(2), initialDelay(at(18, 0), 20, 0))

    @Test fun delayIsToTomorrowWhenTheTimeHasPassedOrIsNow() {
        assertEquals(Duration.ofHours(23), initialDelay(at(21, 0), 20, 0))
        assertEquals(Duration.ofHours(24), initialDelay(at(20, 0), 20, 0))
    }

    @Test fun delayCrossesMidnight() =
        assertEquals(Duration.ofMinutes(40), initialDelay(at(23, 30), 0, 10))
}
