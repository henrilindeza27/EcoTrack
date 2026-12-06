package pt.ubi.di.pdm.ecotrack.community

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

class FirestoreCommunityApiTest {
    @Test fun rankingExcludesMeSkipsBadDocsAndSortsDescending() {
        val docs = listOf(
            "me" to mapOf("name" to "Eu", "co2Kg" to 99.0),
            "a" to mapOf("name" to "Ana", "co2Kg" to 2L),
            "b" to mapOf("name" to "Rui", "co2Kg" to 7.5),
            "c" to mapOf<String, Any?>("name" to "Sem valor"),
            "d" to null,
        )
        assertEquals(listOf(RankEntry("Rui", 7.5), RankEntry("Ana", 2.0)), rankingFrom(docs, "me"))
    }

    @Test fun rankingCarriesPhotoWhenPresent() {
        val docs = listOf(
            "a" to mapOf("name" to "Ana", "co2Kg" to 3.0, "photo" to "abc"),
            "b" to mapOf("name" to "Rui", "co2Kg" to 2.0, "photo" to ""),
        )
        assertEquals(listOf(RankEntry("Ana", 3.0, "abc"), RankEntry("Rui", 2.0, null)), rankingFrom(docs, "me"))
    }

    @Test fun rankingKeepsOnlyTop() {
        val docs = (1..60).map { "u$it" to mapOf<String, Any?>("name" to "P$it", "co2Kg" to it.toDouble()) }
        val r = rankingFrom(docs, "me")
        assertEquals(FirestoreCommunityApi.TOP, r.size)
        assertEquals(60.0, r.first().co2Kg, 0.0)
    }

    @Test fun weekIdIsMondayInTheGivenZone() {
        val zone = ZoneId.of("Europe/Lisbon")
        val sunday = ZonedDateTime.of(2026, 12, 13, 23, 30, 0, 0, zone).toInstant().toEpochMilli()
        val monday = ZonedDateTime.of(2026, 12, 14, 0, 0, 0, 0, zone).toInstant().toEpochMilli()
        assertEquals("2026-12-07", weekId(sunday, zone))
        assertEquals("2026-12-14", weekId(monday, zone))
    }
}
