package pt.ubi.di.pdm.ecotrack.discover

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime

class RelativeTimeTest {
    private val zone = ZoneId.of("Europe/Lisbon")
    private val now = ZonedDateTime.of(2026, 11, 26, 10, 0, 0, 0, zone).toInstant().toEpochMilli()
    private val minute = 60_000L
    private val hour = 60 * minute

    private fun at(agoMs: Long) = relativeTime(now, now - agoMs, zone)

    @Test fun lessThanAMinuteIsNow() {
        assertEquals(RelativeTime.Now, at(0))
        assertEquals(RelativeTime.Now, at(minute - 1))
    }

    @Test fun futureTimestampIsNow() = assertEquals(RelativeTime.Now, at(-5 * minute))

    @Test fun minutesUpToTheLastBeforeAnHour() {
        assertEquals(RelativeTime.Minutes(1), at(minute))
        assertEquals(RelativeTime.Minutes(5), at(5 * minute))
        assertEquals(RelativeTime.Minutes(59), at(hour - 1))
    }

    @Test fun hoursUpToTheLastBeforeADay() {
        assertEquals(RelativeTime.Hours(1), at(hour))
        assertEquals(RelativeTime.Hours(2), at(2 * hour + 30 * minute))
        assertEquals(RelativeTime.Hours(23), at(24 * hour - 1))
    }

    @Test fun aDayAgoOnYesterdaysDateIsYesterday() {
        assertEquals(RelativeTime.Yesterday, at(24 * hour)) // 25/11 10:00
        assertEquals(RelativeTime.Yesterday, at(34 * hour)) // 25/11 00:00
    }

    @Test fun olderThanYesterdayIsTheDate() {
        assertEquals(RelativeTime.On(LocalDate.of(2026, 11, 24)), at(35 * hour)) // 24/11 23:00
        assertEquals(RelativeTime.On(LocalDate.of(2026, 11, 19)), at(7 * 24 * hour))
    }
}
