package pt.ubi.di.pdm.ecotrack.discover

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/** Resultado de ler uma fonte remota. */
sealed interface FetchResult<out T> {
    data class Success<T>(val value: T) : FetchResult<T>

    /** Sem rede, timeout ou erro do servidor. */
    data class Unavailable(val message: String) : FetchResult<Nothing>
}

/**
 * O que o ecrã vê de uma fonte remota.
 * `data`/`fetchedAt` vêm da cache em ficheiro (ou da última resposta); `error` é o último erro e só
 * é limpo por um sucesso; `justFetched` = a resposta chegou do remoto nesta execução e não houve erro depois.
 */
data class CacheState<out T>(
    val data: T? = null,
    val fetchedAt: Long? = null,
    val refreshing: Boolean = false,
    val error: String? = null,
    val justFetched: Boolean = false,
)

/** Cache de UMA fonte para UMA conta, num ficheiro JSON. Nunca apaga a cache por causa de um erro. */
class CachedStore<T : Any>(
    private val file: File,
    private val clock: () -> Long,
    private val toJson: (T) -> JSONObject,
    private val fromJson: (JSONObject) -> T,
    private val io: CoroutineDispatcher,
    private val fetch: suspend () -> FetchResult<T>,
) {
    private val mutex = Mutex()
    private val _state = MutableStateFlow(load())
    val state: StateFlow<CacheState<T>> = _state.asStateFlow()

    /** Mais de 1 hora, ou nunca obtida. */
    fun isStale(): Boolean {
        val at = _state.value.fetchedAt ?: return true
        return clock() - at > STALE_AFTER_MS
    }

    suspend fun refreshIfStale() {
        if (isStale()) refresh()
    }

    /** Sem efeito se já houver uma atualização a decorrer. */
    suspend fun refresh() {
        if (!mutex.tryLock()) return
        try {
            _state.update { it.copy(refreshing = true) }
            when (val result = fetch()) {
                is FetchResult.Success -> {
                    val at = clock()
                    withContext(io) { write(at, result.value) }
                    _state.value = CacheState(result.value, at, justFetched = true)
                }
                is FetchResult.Unavailable ->
                    _state.update { it.copy(refreshing = false, error = result.message, justFetched = false) }
            }
        } finally {
            _state.update { it.copy(refreshing = false) } // também se for cancelado a meio
            mutex.unlock()
        }
    }

    // shortcut: leitura síncrona no arranque (ficheiro de poucos KB); mover para IO se a cache crescer.
    private fun load(): CacheState<T> = try {
        val root = JSONObject(file.readText())
        CacheState(fromJson(root.getJSONObject("data")), root.getLong("fetchedAt"))
    } catch (_: Exception) {
        CacheState() // sem ficheiro ou ficheiro ilegível: como se não houvesse cache
    }

    private fun write(at: Long, value: T) {
        runCatching {
            val tmp = File(file.parentFile, file.name + ".tmp")
            tmp.writeText(JSONObject().put("fetchedAt", at).put("data", toJson(value)).toString())
            if (!tmp.renameTo(file)) { file.writeText(tmp.readText()); tmp.delete() }
        } // falhar a gravar não deve estragar a resposta que já temos em memória
    }

    companion object {
        const val STALE_AFTER_MS = 60 * 60 * 1000L
    }
}

/** Uma cache por conta: o ficheiro leva o `userId`, por isso uma conta nunca vê a cache de outra. */
class CachedRepository<T : Any>(
    private val dir: File,
    private val name: String,
    private val clock: () -> Long,
    private val toJson: (T) -> JSONObject,
    private val fromJson: (JSONObject) -> T,
    private val io: CoroutineDispatcher = Dispatchers.IO,
    private val fetch: suspend () -> FetchResult<T>,
) {
    private val stores = ConcurrentHashMap<String, CachedStore<T>>()

    fun forUser(userId: String): CachedStore<T> = stores.getOrPut(userId) {
        val safe = userId.replace(Regex("[^A-Za-z0-9_-]"), "_")
        CachedStore(File(dir, "${name}_$safe.json"), clock, toJson, fromJson, io, fetch)
    }
}

/** O que mostrar no corpo do ecrã. */
enum class ScreenMode { LOADING, EMPTY, CONTENT }

enum class Notice { OFFLINE, NO_RESPONSE }

fun screenMode(s: CacheState<*>): ScreenMode = when {
    s.data != null -> ScreenMode.CONTENT
    s.error != null && !s.refreshing -> ScreenMode.EMPTY
    else -> ScreenMode.LOADING
}

/** Faixa com cache: "Sem ligação" tem prioridade sobre "Sem resposta do servidor". */
fun notice(s: CacheState<*>, online: Boolean): Notice? = when {
    s.data == null -> null
    !online -> Notice.OFFLINE
    s.error != null && !s.refreshing -> Notice.NO_RESPONSE
    else -> null
}
