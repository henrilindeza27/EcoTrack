package pt.ubi.di.pdm.ecotrack.discover

import kotlinx.coroutines.delay
import org.json.JSONArray
import org.json.JSONObject

data class Tip(val title: String, val text: String)

enum class AirLevel { BOA, MODERADA, MA }

data class AirQuality(val level: AirLevel, val index: Int)

data class DiscoverData(val tips: List<Tip>, val air: AirQuality)

/** Fonte de dicas e qualidade do ar: [OpenMeteoDiscoverApi] na app, [FakeDiscoverApi] nos testes. */
interface DiscoverApi {
    suspend fun fetch(): FetchResult<DiscoverData>
}

/**
 * SIMULAÇÃO para os testes: devolve sempre o mesmo conteúdo (o índice do ar NÃO é uma medição).
 * `isReachable` deixa a app ligar isto ao estado da rede, para o simulado também falhar sem ligação.
 */
class FakeDiscoverApi(
    private val delayMs: Long = 0,
    private val isReachable: () -> Boolean = { true },
) : DiscoverApi {
    @Volatile var offline = false

    /** Os próximos N pedidos falham. */
    @Volatile var failNext = 0

    /** Nº de pedidos recebidos. */
    @Volatile var calls = 0

    override suspend fun fetch(): FetchResult<DiscoverData> {
        calls++
        if (delayMs > 0) delay(delayMs)
        if (offline || !isReachable()) return FetchResult.Unavailable("offline")
        if (failNext > 0) {
            failNext--
            return FetchResult.Unavailable("503")
        }
        return FetchResult.Success(DEMO)
    }

    companion object {
        val DEMO = DiscoverData(
            tips = TIPS,
            air = AirQuality(AirLevel.BOA, 32),
        )
    }
}

/** Dicas fixas: fazem parte da app, não vêm de nenhum servidor. */
val TIPS = listOf(
    Tip("Tomada em standby", "Desliga os aparelhos e poupa até 10% de energia."),
    Tip("Garrafa reutilizável", "Evita centenas de plásticos por ano."),
    Tip("Duche mais curto", "Menos alguns minutos de duche poupam muitos litros de água."),
    Tip("Transporte público", "Uma viagem de autocarro emite menos CO2 por pessoa do que de carro."),
    Tip("Refeição vegetariana", "Um dia por semana sem carne reduz a tua pegada alimentar."),
    Tip("Lâmpadas LED", "Gastam muito menos energia do que as lâmpadas incandescentes."),
)

fun DiscoverData.toJson(): JSONObject = JSONObject()
    .put("tips", JSONArray().also { a -> tips.forEach { a.put(JSONObject().put("title", it.title).put("text", it.text)) } })
    .put("air", JSONObject().put("level", air.level.name).put("index", air.index))

fun discoverFromJson(o: JSONObject): DiscoverData {
    val a = o.getJSONArray("tips")
    val air = o.getJSONObject("air")
    return DiscoverData(
        tips = (0 until a.length()).map { a.getJSONObject(it).let { t -> Tip(t.getString("title"), t.getString("text")) } },
        air = AirQuality(AirLevel.valueOf(air.getString("level")), air.getInt("index")),
    )
}
