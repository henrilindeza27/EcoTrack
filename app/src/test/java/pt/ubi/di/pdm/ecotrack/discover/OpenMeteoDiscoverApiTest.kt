package pt.ubi.di.pdm.ecotrack.discover

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

// Robolectric porque org.json é do Android.
@RunWith(RobolectricTestRunner::class)
class OpenMeteoDiscoverApiTest {
    @Test fun parsesCurrentEuropeanAqi() {
        val body = """{"latitude":40.28,"current":{"time":"2026-12-06T22:00","interval":3600,"european_aqi":32.6}}"""
        assertEquals(AirQuality(AirLevel.BOA, 33), airFromOpenMeteo(body))
    }

    @Test fun missingOrInvalidValueIsNull() {
        assertNull(airFromOpenMeteo("""{"current":{"european_aqi":null}}"""))
        assertNull(airFromOpenMeteo("""{"error":true,"reason":"x"}"""))
        assertNull(airFromOpenMeteo("não é json"))
    }

    @Test fun levelsFollowEuropeanScale() {
        assertEquals(AirLevel.BOA, airLevel(40))
        assertEquals(AirLevel.MODERADA, airLevel(41))
        assertEquals(AirLevel.MODERADA, airLevel(60))
        assertEquals(AirLevel.MA, airLevel(61))
    }
}
