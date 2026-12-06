package pt.ubi.di.pdm.ecotrack.data.remote

import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject
import pt.ubi.di.pdm.ecotrack.domain.ActionSource
import pt.ubi.di.pdm.ecotrack.domain.ActionType
import java.io.File

/**
 * SIMULAÇÃO do backend, usada na app e nos testes enquanto não houver API real.
 * Validar um fluxo com esta classe não equivale a validar a sincronização com um servidor.
 *
 * CONTRATO:
 * - Cumpre os requisitos descritos em [RemoteApi] (idempotência por opId para create/update/delete,
 *   versões, Conflict/NotFound).
 * - createAction de um id que já existe com outro opId devolve Conflict com a cópia do servidor.
 * - Validação: `quantity` fora de ]0, Impact.MAX_QUANTITY] devolve Invalid.
 * - Se `store` não for null, o estado (registos e opIds já processados) é lido no arranque e
 *   gravado a cada escrita, para o "servidor" sobreviver ao reinício da app. Usar org.json.
 * - Seguro para chamadas concorrentes (Mutex).
 *
 * Injeção de falhas (ordem de avaliação em cada pedido: unauthorized, offline,
 * failNextWithTransient, validação/aplicação, dropNextResponses):
 */
class FakeRemoteApi(
    private val store: File? = null,
    @Suppress("unused") private val now: () -> Long = System::currentTimeMillis,
) : RemoteApi {
    /** Todos os pedidos devolvem Transient sem serem aplicados. */
    @Volatile var offline = false

    /** Todos os pedidos devolvem Unauthorized sem serem aplicados. */
    @Volatile var unauthorized = false

    /** Os próximos N pedidos devolvem Transient sem serem aplicados (ex.: 503). */
    @Volatile var failNextWithTransient = 0

    /** As próximas N escritas SÃO aplicadas mas devolvem Transient (resposta perdida a meio). */
    @Volatile var dropNextResponses = 0

    /** Resultado guardado de um opId. `kind`: ok, conflict, notfound, invalid. */
    private data class Stored(val kind: String, val action: RemoteAction?, val message: String?)

    private val mutex = Mutex()
    private val records = LinkedHashMap<String, RemoteAction>()
    private val processed = HashMap<String, Stored>()
    private val received = java.util.concurrent.CopyOnWriteArrayList<String>()

    init {
        if (store != null && store.exists()) load(store)
    }

    /** opIds das escritas que chegaram à lógica do servidor, por ordem, incluindo repetições
     *  (pedidos recusados antes por unauthorized/offline/failNextWithTransient não contam). */
    val receivedOpIds: List<String> get() = received.toList()

    /** Estado atual do servidor (sem apagados). */
    fun serverActions(): List<RemoteAction> = runBlocking { mutex.withLock { records.values.toList() } }

    /** Simula uma edição feita noutro dispositivo: aplica `edit` e sobe a versão. */
    fun editOnServer(id: String, edit: (RemoteAction) -> RemoteAction): Unit = runBlocking {
        mutex.withLock {
            val cur = requireNotNull(records[id]) { "registo $id não existe no servidor" }
            records[id] = edit(cur).copy(id = id, version = cur.version + 1)
            persist()
        }
    }

    /** Simula uma eliminação feita noutro dispositivo. */
    fun deleteOnServer(id: String): Unit = runBlocking {
        mutex.withLock {
            records.remove(id)
            persist()
        }
    }

    /** Falhas comuns a todos os pedidos; null = o pedido segue para a lógica do servidor. */
    private fun fault(): RemoteResult<Nothing>? {
        if (unauthorized) return RemoteResult.Unauthorized
        if (offline) return RemoteResult.Transient("offline")
        if (failNextWithTransient > 0) {
            failNextWithTransient--
            return RemoteResult.Transient("503")
        }
        return null
    }

    /** Aplica a escrita (ou repete o resultado guardado) e depois simula a perda da resposta. */
    private fun write(opId: String, apply: () -> Stored): Stored? {
        received += opId
        val result = processed[opId] ?: apply().also { processed[opId] = it; persist() }
        if (dropNextResponses > 0) {
            dropNextResponses--
            return null
        }
        return result
    }

    /** Aplica a decisão de [ServerRules] ao estado e devolve o resultado a guardar para o opId. */
    private fun commit(id: String, d: ServerRules.Decision): Stored = when (d) {
        is ServerRules.Decision.Apply -> {
            if (d.saved != null) records[id] = d.saved else records.remove(id)
            Stored("ok", d.saved, null)
        }
        is ServerRules.Decision.Conflict -> Stored("conflict", d.server, null)
        ServerRules.Decision.NotFound -> Stored("notfound", null, null)
        is ServerRules.Decision.Invalid -> Stored("invalid", null, d.message)
    }

    private fun toAction(s: Stored?): RemoteResult<RemoteAction> = when {
        s == null -> RemoteResult.Transient("resposta perdida")
        s.kind == "ok" -> RemoteResult.Success(s.action!!)
        else -> toFailure(s)
    }

    private fun toFailure(s: Stored): RemoteResult<Nothing> = when (s.kind) {
        "conflict" -> RemoteResult.Conflict(s.action!!)
        "notfound" -> RemoteResult.NotFound
        else -> RemoteResult.Invalid(s.message.orEmpty())
    }

    override suspend fun createAction(opId: String, action: RemoteAction): RemoteResult<RemoteAction> = mutex.withLock {
        fault()?.let { return it }
        toAction(write(opId) { commit(action.id, ServerRules.create(records[action.id], action)) })
    }

    override suspend fun updateAction(opId: String, action: RemoteAction, baseVersion: Long?): RemoteResult<RemoteAction> = mutex.withLock {
        fault()?.let { return it }
        toAction(write(opId) { commit(action.id, ServerRules.update(records[action.id], action, baseVersion)) })
    }

    override suspend fun deleteAction(opId: String, id: String, baseVersion: Long?): RemoteResult<Unit> = mutex.withLock {
        fault()?.let { return it }
        val s = write(opId) { commit(id, ServerRules.delete(records[id], baseVersion)) }
        when {
            s == null -> RemoteResult.Transient("resposta perdida")
            s.kind == "ok" -> RemoteResult.Success(Unit)
            else -> toFailure(s)
        }
    }

    override suspend fun listActions(): RemoteResult<List<RemoteAction>> = mutex.withLock {
        fault() ?: RemoteResult.Success(records.values.toList())
    }

    // --- persistência (org.json) ---

    private fun persist() {
        val f = store ?: return
        val root = JSONObject()
            .put("records", JSONArray().also { arr -> records.values.forEach { arr.put(it.toJson()) } })
            .put(
                "processed",
                JSONObject().also { o ->
                    processed.forEach { (k, v) ->
                        o.put(k, JSONObject().put("kind", v.kind).put("message", v.message).put("action", v.action?.toJson()))
                    }
                },
            )
        val tmp = File(f.parentFile, f.name + ".tmp")
        tmp.writeText(root.toString())
        if (!tmp.renameTo(f)) { f.writeText(root.toString()); tmp.delete() }
    }

    private fun load(f: File) {
        val root = JSONObject(f.readText())
        val arr = root.getJSONArray("records")
        for (i in 0 until arr.length()) arr.getJSONObject(i).toAction().let { records[it.id] = it }
        val p = root.getJSONObject("processed")
        p.keys().forEach { k ->
            val o = p.getJSONObject(k)
            processed[k] = Stored(
                o.getString("kind"),
                o.optJSONObject("action")?.toAction(),
                if (o.isNull("message")) null else o.getString("message"),
            )
        }
    }

    private fun RemoteAction.toJson() = JSONObject()
        .put("id", id).put("type", type.name).put("quantity", quantity).put("co2Kg", co2Kg)
        .put("waterL", waterL).put("xp", xp).put("occurredAt", occurredAt).put("source", source.name)
        .put("updatedAt", updatedAt).put("version", version)

    private fun JSONObject.toAction() = RemoteAction(
        id = getString("id"), type = ActionType.valueOf(getString("type")), quantity = getDouble("quantity"),
        co2Kg = getDouble("co2Kg"), waterL = getDouble("waterL"), xp = getInt("xp"),
        occurredAt = getLong("occurredAt"), source = ActionSource.valueOf(getString("source")),
        updatedAt = getLong("updatedAt"), version = getLong("version"),
    )
}
