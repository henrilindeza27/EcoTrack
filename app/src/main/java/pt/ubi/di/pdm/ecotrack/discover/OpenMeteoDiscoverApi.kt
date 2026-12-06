package pt.ubi.di.pdm.ecotrack.discover

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Dicas fixas ([TIPS]) + qualidade do ar real da Open-Meteo (gratuita, sem chave):
 * índice europeu (European AQI) atual em [location], ou na Covilhã se não houver localização.
 * As coordenadas vão arredondadas a 2 casas (~1 km) para não enviar a posição exata.
 */
class OpenMeteoDiscoverApi(
    private val location: suspend () -> Pair<Double, Double>?,
    private val baseUrl: String = "https://air-quality-api.open-meteo.com/v1/air-quality",
) : DiscoverApi {
    override suspend fun fetch(): FetchResult<DiscoverData> {
        val (lat, lon) = location() ?: COVILHA
        return request(lat, lon)
    }

    private suspend fun request(lat: Double, lon: Double): FetchResult<DiscoverData> = withContext(Dispatchers.IO) {
        val url = String.format(Locale.US, "%s?latitude=%.2f&longitude=%.2f&current=european_aqi", baseUrl, lat, lon)
        try {
            val conn = URL(url).openConnection() as HttpURLConnection
            conn.connectTimeout = TIMEOUT_MS
            conn.readTimeout = TIMEOUT_MS
            try {
                if (conn.responseCode != 200) return@withContext FetchResult.Unavailable("HTTP ${conn.responseCode}")
                val air = airFromOpenMeteo(conn.inputStream.bufferedReader().use { it.readText() })
                    ?: return@withContext FetchResult.Unavailable("resposta sem european_aqi")
                FetchResult.Success(DiscoverData(TIPS, air))
            } finally {
                conn.disconnect()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            FetchResult.Unavailable(e.message ?: e.javaClass.simpleName)
        }
    }

    companion object {
        val COVILHA = 40.28 to -7.50
        private const val TIMEOUT_MS = 15_000
    }
}

/** `{"current":{"european_aqi":32,...}}` -> [AirQuality]; null se faltar o valor ou o JSON for inválido. */
internal fun airFromOpenMeteo(body: String): AirQuality? = try {
    val current = JSONObject(body).getJSONObject("current")
    if (current.isNull("european_aqi")) null
    else current.getDouble("european_aqi").roundToInt().let { AirQuality(airLevel(it), it) }
} catch (_: Exception) {
    null
}

/** Escala do European AQI: 0–40 bom/razoável, 40–60 moderado, acima de 60 mau. */
internal fun airLevel(aqi: Int): AirLevel = when {
    aqi <= 40 -> AirLevel.BOA
    aqi <= 60 -> AirLevel.MODERADA
    else -> AirLevel.MA
}
