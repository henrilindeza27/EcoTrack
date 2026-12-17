package pt.ubi.di.pdm.ecotrack.community

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import org.json.JSONArray
import org.json.JSONObject
import pt.ubi.di.pdm.ecotrack.AppContainer
import pt.ubi.di.pdm.ecotrack.discover.CachedRepository
import pt.ubi.di.pdm.ecotrack.discover.CachedStore
import pt.ubi.di.pdm.ecotrack.discover.FetchResult
import pt.ubi.di.pdm.ecotrack.discover.isOnlineNow
import pt.ubi.di.pdm.ecotrack.data.local.ActionEntity
import pt.ubi.di.pdm.ecotrack.profile.profilePhotos
import java.io.File
import java.time.DayOfWeek
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.temporal.TemporalAdjusters

enum class RankScope { AMIGOS, GLOBAL }

/**
 * Outra pessoa no ranking semanal (CO2 evitado esta semana, em kg). O utilizador não vem daqui.
 * `photo`: JPEG pequeno em base64, ou null se a pessoa não escolheu foto.
 */
data class RankEntry(val name: String, val co2Kg: Double, val photo: String? = null, val id: String? = null)

enum class AddFriendResult { ADDED, NOT_FOUND, SELF, FAILED }

/** Fonte remota do ranking semanal e dos amigos: [FirestoreCommunityApi] com cloud, [FakeCommunityApi] em demonstração. */
interface CommunityApi {
    suspend fun weeklyRanking(scope: RankScope): FetchResult<List<RankEntry>>

    /** Publica o valor desta conta sem ler o ranking (melhor esforço: nunca falha). Nada a fazer na simulação. */
    suspend fun publishMine() = Unit

    /** Código curto desta conta, para outra pessoa a adicionar; null se agora não for possível obtê-lo. */
    suspend fun myFriendCode(): String?

    /** Amizade nos dois sentidos: quem adiciona também aparece nos Amigos do outro. */
    suspend fun addFriend(code: String): AddFriendResult

    /** Desfaz a amizade dos dois lados. */
    suspend fun removeFriend(id: String): Boolean
}

/** Letras e números sem os que se confundem (0/O, 1/I/L). */
const val FRIEND_CODE_ALPHABET = "ABCDEFGHJKMNPQRSTUVWXYZ23456789"
const val FRIEND_CODE_LENGTH = 6

/** "  ab c12x " -> "ABC12X"; null se não tiver o formato de um código. */
fun normalizeFriendCode(raw: String): String? =
    raw.filterNot { it.isWhitespace() || it == '-' }.uppercase()
        .takeIf { c -> c.length == FRIEND_CODE_LENGTH && c.all { it in FRIEND_CODE_ALPHABET } }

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
        return FetchResult.Success(if (scope == RankScope.AMIGOS) friends.toList() else GLOBAL)
    }

    private val friends = AMIGOS.toMutableList()

    override suspend fun myFriendCode(): String? = if (offline || !isReachable()) null else MY_CODE

    override suspend fun addFriend(code: String): AddFriendResult {
        if (offline || !isReachable()) return AddFriendResult.FAILED
        val c = normalizeFriendCode(code) ?: return AddFriendResult.NOT_FOUND
        if (c == MY_CODE) return AddFriendResult.SELF
        val entry = CODES[c] ?: return AddFriendResult.NOT_FOUND
        if (friends.none { it.id == entry.id }) friends += entry
        return AddFriendResult.ADDED
    }

    override suspend fun removeFriend(id: String): Boolean {
        if (offline || !isReachable()) return false
        friends.removeAll { it.id == id }
        return true
    }

    companion object {
        const val MY_CODE = "ECA234"
        val AMIGOS = listOf(
            RankEntry("Rita", 9.4, id = "rita"), RankEntry("João", 8.1, id = "joao"), RankEntry("Miguel", 6.1, id = "miguel"),
            RankEntry("Ana", 5.2, id = "ana"), RankEntry("Pedro", 3.9, id = "pedro"),
        )

        /** Códigos que existem na demonstração. */
        val CODES = mapOf("CARTA7" to RankEntry("Carla", 4.4, id = "carla"))
        val GLOBAL = listOf(
            RankEntry("Sofia", 21.3), RankEntry("Tiago", 18.7), RankEntry("Inês", 16.2),
            RankEntry("Rita", 9.4), RankEntry("João", 8.1), RankEntry("Miguel", 6.1),
            RankEntry("Ana", 5.2), RankEntry("Pedro", 3.9),
        )
    }
}

private fun List<RankEntry>.toJson() = JSONObject().put(
    "entries",
    JSONArray().also { a -> forEach { a.put(JSONObject().put("name", it.name).put("co2Kg", it.co2Kg).put("photo", it.photo).put("id", it.id)) } },
)

private fun rankingFromJson(o: JSONObject): List<RankEntry> = o.getJSONArray("entries").let { a ->
    (0 until a.length()).map { a.getJSONObject(it).let { e -> RankEntry(e.getString("name"), e.getDouble("co2Kg"), e.optString("photo").ifEmpty { null }, e.optString("id").ifEmpty { null }) } }
}

/** Cache local do ranking, um ficheiro por conta e por âmbito. */
class CommunityRepository(
    dir: File,
    val api: CommunityApi,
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

/** Firestore se a cloud estiver configurada; senão SIMULADO com [FakeCommunityApi]. */
val AppContainer.communityRepository: CommunityRepository
    get() = single(CommunityRepository::class.java) { ctx ->
        val api = if (cloudEnabled) {
            FirestoreCommunityApi(
                db = firestore,
                session = { authRepository.session.value },
                actions = { actionRepository.observeActions().first() },
                photo = { profilePhotos.base64(it) },
            )
        } else {
            FakeCommunityApi(delayMs = 600, isReachable = { ctx.isOnlineNow() })
        }
        CommunityRepository(ctx.filesDir, api)
    }

/** Segunda-feira 00:00 da semana de [now], no fuso [zone]. */
internal fun weekStart(now: Long, zone: ZoneId): ZonedDateTime =
    Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
        .with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)).atStartOfDay(zone)

/** Id da semana no ranking: a data da segunda-feira, ex. "2026-12-07". */
fun weekId(now: Long, zone: ZoneId): String = weekStart(now, zone).toLocalDate().toString()

/** CO2 das ações de segunda a domingo da semana de [now] (fuso [zone]). */
fun weekCo2(list: List<ActionEntity>, now: Long, zone: ZoneId): Double {
    val start = weekStart(now, zone)
    val from = start.toInstant().toEpochMilli()
    val to = start.plusWeeks(1).toInstant().toEpochMilli()
    return list.filter { !it.deleted && it.occurredAt in from until to }.sumOf { it.co2Kg }
}
