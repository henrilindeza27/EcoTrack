package pt.ubi.di.pdm.ecotrack.community

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import org.json.JSONArray
import org.json.JSONObject
import pt.ubi.di.pdm.ecotrack.AppContainer
import pt.ubi.di.pdm.ecotrack.discover.CachedRepository
import pt.ubi.di.pdm.ecotrack.discover.CachedStore
import pt.ubi.di.pdm.ecotrack.discover.FetchResult
import pt.ubi.di.pdm.ecotrack.discover.isOnlineNow
import java.io.File

enum class RankScope { AMIGOS, GLOBAL }

/** Outra pessoa no ranking semanal (CO2 evitado esta semana, em kg). O utilizador não vem daqui. */
data class RankEntry(val name: String, val co2Kg: Double)

/** Fonte remota do ranking semanal. Ainda não existe backend: só há [FakeCommunityApi]. */
interface CommunityApi {
    suspend fun weeklyRanking(scope: RankScope): FetchResult<List<RankEntry>>
}

/** SIMULAÇÃO: pessoas e valores inventados. O ecrã marca-os como dados de demonstração. */
class FakeCommunityApi(
    private val delayMs: Long = 0,
    private val isReachable: () -> Boolean = { true },
) : CommunityApi {
    @Volatile var offline = false

    /** Os próximos N pedidos falham. */
    @Volatile var failNext = 0

    /** Nº de pedidos recebidos. */
    @Volatile var calls = 0

    override suspend fun weeklyRanking(scope: RankScope): FetchResult<List<RankEntry>> {
        calls++
        if (delayMs > 0) delay(delayMs)
        if (offline || !isReachable()) return FetchResult.Unavailable("offline")
        if (failNext > 0) {
            failNext--
            return FetchResult.Unavailable("503")
        }
        return FetchResult.Success(if (scope == RankScope.AMIGOS) AMIGOS else GLOBAL)
    }

    companion object {
        val AMIGOS = listOf(
            RankEntry("Rita", 9.4), RankEntry("João", 8.1), RankEntry("Miguel", 6.1),
            RankEntry("Ana", 5.2), RankEntry("Pedro", 3.9),
        )
        val GLOBAL = listOf(
            RankEntry("Sofia", 21.3), RankEntry("Tiago", 18.7), RankEntry("Inês", 16.2),
            RankEntry("Rita", 9.4), RankEntry("João", 8.1), RankEntry("Miguel", 6.1),
            RankEntry("Ana", 5.2), RankEntry("Pedro", 3.9),
        )
    }
}

private fun List<RankEntry>.toJson() = JSONObject().put(
    "entries",
    JSONArray().also { a -> forEach { a.put(JSONObject().put("name", it.name).put("co2Kg", it.co2Kg)) } },
)

private fun rankingFromJson(o: JSONObject): List<RankEntry> = o.getJSONArray("entries").let { a ->
    (0 until a.length()).map { a.getJSONObject(it).let { e -> RankEntry(e.getString("name"), e.getDouble("co2Kg")) } }
}

/** Cache local do ranking, um ficheiro por conta e por âmbito. */
class CommunityRepository(
    dir: File,
    api: CommunityApi,
    clock: () -> Long = System::currentTimeMillis,
    io: CoroutineDispatcher = Dispatchers.IO,
) {
    private val caches = RankScope.entries.associateWith { scope ->
        CachedRepository(dir, "community_${scope.name.lowercase()}", clock, List<RankEntry>::toJson, ::rankingFromJson, io) {
            api.weeklyRanking(scope)
        }
    }

    fun forUser(userId: String, scope: RankScope): CachedStore<List<RankEntry>> =
        caches.getValue(scope).forUser(userId)
}

/** SIMULADO: trocar [FakeCommunityApi] pela implementação real quando existir backend. */
val AppContainer.communityRepository: CommunityRepository
    get() = single(CommunityRepository::class.java) { ctx ->
        CommunityRepository(ctx.filesDir, FakeCommunityApi(delayMs = 600, isReachable = { ctx.isOnlineNow() }))
    }
