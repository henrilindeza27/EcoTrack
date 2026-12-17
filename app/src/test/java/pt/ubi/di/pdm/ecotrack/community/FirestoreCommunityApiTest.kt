package pt.ubi.di.pdm.ecotrack.community

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

class FirestoreCommunityApiTest {
    @Test fun rankingExcludesMeSkipsBadDocsAndSortsDescending() {
        val docs = listOf(
            "me" to mapOf("name" to "Eu", "co2Kg" to 99.0, "week" to "2026-11-23"),
            "a" to mapOf("name" to "Ana", "co2Kg" to 2L, "week" to "2026-11-23"),
            "b" to mapOf("name" to "Rui", "co2Kg" to 7.5, "week" to "2026-11-23"),
            "c" to mapOf<String, Any?>("name" to "Sem valor", "week" to "2026-11-23"),
            "d" to null,
        )
        assertEquals(listOf(RankEntry("Rui", 7.5, id = "b"), RankEntry("Ana", 2.0, id = "a")), rankingFrom(docs, "me", "2026-11-23"))
    }

    @Test fun rankingShowsAccountsWithoutValueThisWeekAsZero() {
        val docs = listOf(
            "a" to mapOf("name" to "Ana", "co2Kg" to 0.0, "week" to "2026-11-23"),
            "b" to mapOf("name" to "Rui", "co2Kg" to 9.0, "week" to "2026-11-16"),
            "c" to mapOf("name" to "Eva", "co2Kg" to 1.0, "week" to "2026-11-23"),
        )
        assertEquals(
            listOf(RankEntry("Eva", 1.0, id = "c"), RankEntry("Ana", 0.0, id = "a"), RankEntry("Rui", 0.0, id = "b")),
            rankingFrom(docs, "me", "2026-11-23"),
        )
    }

    @Test fun rankingCarriesPhotoWhenPresent() {
        val docs = listOf(
            "a" to mapOf("name" to "Ana", "co2Kg" to 3.0, "week" to "2026-11-23", "photo" to "abc"),
            "b" to mapOf("name" to "Rui", "co2Kg" to 2.0, "week" to "2026-11-23", "photo" to ""),
        )
        assertEquals(listOf(RankEntry("Ana", 3.0, "abc", "a"), RankEntry("Rui", 2.0, null, "b")), rankingFrom(docs, "me", "2026-11-23"))
    }

    @Test fun friendsUseThisWeekValueOrZeroAndPreferLeaderboardName() {
        val friends = listOf("a" to "Ana", "b" to "Rui", "c" to "Sem entrada")
        val board = mapOf(
            "a" to mapOf<String, Any?>("name" to "Ana Maria", "co2Kg" to 4.0, "week" to "2026-11-23", "photo" to "p"),
            "b" to mapOf<String, Any?>("name" to "Rui", "co2Kg" to 9.0, "week" to "2026-11-16"),
        )
        assertEquals(
            listOf(RankEntry("Ana Maria", 4.0, "p", "a"), RankEntry("Rui", 0.0, null, "b"), RankEntry("Sem entrada", 0.0, null, "c")),
            friendsFrom(friends, board, "2026-11-23"),
        )
    }

    @Test fun friendCodeIsNormalizedAndValidated() {
        assertEquals("ABC234", normalizeFriendCode("  abc-234 "))
        assertEquals(null, normalizeFriendCode("ABC23"))
        assertEquals(null, normalizeFriendCode("ABC10O")) // 0, 1 e O não fazem parte do alfabeto
    }

    @Test fun rankingKeepsOnlyTop() {
        val docs = (1..60).map { "u$it" to mapOf<String, Any?>("name" to "P$it", "co2Kg" to it.toDouble(), "week" to "2026-11-23") }
        val r = rankingFrom(docs, "me", "2026-11-23")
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
