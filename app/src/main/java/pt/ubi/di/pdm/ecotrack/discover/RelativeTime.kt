package pt.ubi.di.pdm.ecotrack.discover

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

sealed interface RelativeTime {
    data object Now : RelativeTime
    data class Minutes(val n: Int) : RelativeTime
    data class Hours(val n: Int) : RelativeTime
    data object Yesterday : RelativeTime
    data class On(val date: LocalDate) : RelativeTime
}

/** Menos de 1 min (ou no futuro): agora; menos de 1 h: minutos; menos de 24 h: horas; depois ontem ou a data. */
fun relativeTime(nowMs: Long, thenMs: Long, zone: ZoneId): RelativeTime {
    val minutes = (nowMs - thenMs) / 60_000
    return when {
        minutes < 1 -> RelativeTime.Now
        minutes < 60 -> RelativeTime.Minutes(minutes.toInt())
        minutes < 24 * 60 -> RelativeTime.Hours((minutes / 60).toInt())
        else -> {
            val then = Instant.ofEpochMilli(thenMs).atZone(zone).toLocalDate()
            if (then == Instant.ofEpochMilli(nowMs).atZone(zone).toLocalDate().minusDays(1)) RelativeTime.Yesterday
            else RelativeTime.On(then)
        }
    }
}
