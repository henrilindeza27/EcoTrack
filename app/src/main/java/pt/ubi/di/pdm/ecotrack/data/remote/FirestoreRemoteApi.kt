package pt.ubi.di.pdm.ecotrack.data.remote

import com.google.firebase.Timestamp
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.Source
import com.google.firebase.firestore.Transaction
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withTimeoutOrNull
import pt.ubi.di.pdm.ecotrack.cloud.await
import pt.ubi.di.pdm.ecotrack.data.remote.ServerRules.Decision
import pt.ubi.di.pdm.ecotrack.domain.ActionSource
import pt.ubi.di.pdm.ecotrack.domain.ActionType
import java.util.Date

/**
 * [RemoteApi] sobre o Cloud Firestore, para UMA conta. É a metade "cloud" da solução
 * Room (local) + Firestore (cloud): o Room continua a ser a fonte da UI e do uso offline, e esta
 * classe só é chamada pelo `SyncEngine`.
 *
 * CONTRATO
 *
 * Estrutura no Firestore (tudo debaixo do utilizador, para as regras de segurança serem só
 * "cada conta acede ao que é seu", ver `firestore.rules` na raiz do projeto):
 * - `users/{uid}/actions/{actionId}`: um documento por ação, com os campos de [RemoteAction]
 *   (`type` e `source` guardados como nome do enum, `version` como número).
 * - `users/{uid}/ops/{opId}`: uma marca por operação de escrita ACEITE (idempotência): `version`
 *   resultante, `at` (timestamp do servidor) e `expireAt` (30 dias depois; apagada pela app em [listActions]).
 *
 * Escritas (create/update/delete), cada uma numa única `runTransaction`:
 * 1. Validação com as mesmas regras do servidor simulado ([ServerRules]) ANTES de qualquer pedido:
 *    dados inválidos devolvem Invalid sem gastar leituras/escritas.
 * 2. Ler `ops/{opId}`. Se existir, a operação já foi aplicada (a resposta perdeu-se): devolver
 *    Success com a `version` guardada e não escrever nada.
 * 3. Ler `actions/{id}` e decidir com [ServerRules] (as mesmas regras de versão/conflito/não
 *    encontrado que o `FakeRemoteApi` usa, para a simulação e a cloud nunca divergirem).
 * 4. Só em caso de sucesso: gravar/apagar o documento da ação e gravar `ops/{opId}`.
 *    Conflict/NotFound/Invalid não escrevem nada (não gastam quota e o cliente gera um opId novo
 *    quando o utilizador resolve).
 *
 * Leituras: [listActions] lê a coleção com `Source.SERVER`. Nunca usar a cache do SDK: offline
 * tem de falhar (Transient), não devolver dados antigos como se fossem o estado do servidor.
 *
 * Erros: nenhuma exceção sai daqui; tudo é convertido em [RemoteResult]:
 * - sem rede, timeout (20 s por pedido), ABORTED, UNAVAILABLE, DEADLINE_EXCEEDED, CANCELLED,
 *   INTERNAL, UNKNOWN, e RESOURCE_EXHAUSTED (limite diário do plano gratuito) -> Transient;
 * - UNAUTHENTICATED e PERMISSION_DENIED -> Unauthorized;
 * - INVALID_ARGUMENT, FAILED_PRECONDITION, OUT_OF_RANGE -> Invalid.
 * Um pedido que expira pode ainda ter sido aplicado: é o caso "resposta perdida", coberto pelo passo 2.
 *
 * Documentos ilegíveis (ex.: um `type` que esta versão da app não conhece) são ignorados em
 * [listActions], sem rebentar.
 */
class FirestoreRemoteApi(
    private val db: FirebaseFirestore,
    private val userId: String,
) : RemoteApi {
    private val user get() = db.collection("users").document(userId)
    private val actions get() = user.collection("actions")
    private val ops get() = user.collection("ops")

    override suspend fun createAction(opId: String, action: RemoteAction): RemoteResult<RemoteAction> {
        ServerRules.validate(action)?.let { return RemoteResult.Invalid(it) }
        return commit(opId, action.id, replay = { Decision.Apply(action.copy(version = it)) }) {
            ServerRules.create(it, action)
        }.toActionResult()
    }

    override suspend fun updateAction(opId: String, action: RemoteAction, baseVersion: Long?): RemoteResult<RemoteAction> {
        ServerRules.validate(action)?.let { return RemoteResult.Invalid(it) }
        return commit(opId, action.id, replay = { Decision.Apply(action.copy(version = it)) }) {
            ServerRules.update(it, action, baseVersion)
        }.toActionResult()
    }

    override suspend fun deleteAction(opId: String, id: String, baseVersion: Long?): RemoteResult<Unit> =
        commit(opId, id, replay = { Decision.Apply(null) }) { ServerRules.delete(it, baseVersion) }
            .map { RemoteResult.Success(Unit) }

    // shortcut: lê a coleção inteira em cada sincronização (uma leitura por ação); passar a
    // incremental (por updatedAt/versão, com tombstones para apagados) quando o volume o justificar.
    override suspend fun listActions(): RemoteResult<List<RemoteAction>> = guarded {
        // Source.SERVER: offline tem de falhar, não devolver cache como se fosse o servidor.
        val snap = actions.get(Source.SERVER).await()
        RemoteResult.Success(snap.documents.mapNotNull { actionFromMap(it.data) })
    }.also { if (it is RemoteResult.Success) pruneExpiredOps() }

    /**
     * Apaga as marcas `ops` cujo `expireAt` já passou (no máximo [MAX_BATCH] por sincronização).
     * Substitui a política TTL, que exige faturação ativa no projeto. É só arrumação: qualquer
     * falha é ignorada para não estragar a sincronização, e o que ficar sai na próxima.
     */
    private suspend fun pruneExpiredOps() {
        try {
            withTimeoutOrNull(TIMEOUT_MS) {
                val old = ops.whereLessThan("expireAt", Timestamp.now()).limit(MAX_BATCH.toLong())
                    .get(Source.SERVER).await().documents
                if (old.isEmpty()) return@withTimeoutOrNull
                val batch = db.batch()
                old.forEach { batch.delete(it.reference) }
                batch.commit().await()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // ignorado de propósito: ver KDoc
        }
    }

    /**
     * Apaga TODOS os documentos desta conta (`actions` e `ops`), em lotes. Usado ao eliminar a conta.
     * Lança exceção se não conseguir (quem chama não pode dizer ao utilizador que apagou).
     */
    suspend fun deleteAllData() {
        for (collection in listOf(actions, ops)) {
            collection.get(Source.SERVER).await().documents.chunked(MAX_BATCH).forEach { chunk ->
                val batch = db.batch()
                chunk.forEach { batch.delete(it.reference) }
                batch.commit().await()
            }
        }
    }

    /** Uma transação por escrita: ler tudo, decidir com [ServerRules], e só então gravar. */
    private suspend fun commit(
        opId: String,
        id: String,
        replay: (version: Long) -> Decision,
        decide: (RemoteAction?) -> Decision,
    ): RemoteResult<Decision.Apply> = guarded {
        val opRef = ops.document(opId)
        val ref = actions.document(id)
        val decision = db.runTransaction(
            Transaction.Function { tx ->
                val op = tx.get(opRef)
                if (op.exists()) return@Function replay(op.getLong("version") ?: 0)
                val snap = tx.get(ref)
                val current = if (snap.exists()) actionFromMap(snap.data) else null
                if (snap.exists() && current == null) return@Function Decision.Invalid("documento ilegível no servidor")
                decide(current).also { d ->
                    if (d is Decision.Apply) {
                        if (d.saved != null) tx.set(ref, d.saved.toMap()) else tx.delete(ref)
                        // Apagadas por pruneExpiredOps() depois de `expireAt` (sem política TTL: exige faturação).
                        tx.set(
                            opRef,
                            mapOf(
                                "version" to (d.saved?.version ?: 0L),
                                "at" to FieldValue.serverTimestamp(),
                                "expireAt" to Timestamp(Date(System.currentTimeMillis() + OP_TTL_MS)),
                            ),
                        )
                    }
                }
            },
        ).await()
        when (decision) {
            is Decision.Apply -> RemoteResult.Success(decision)
            is Decision.Conflict -> RemoteResult.Conflict(decision.server)
            Decision.NotFound -> RemoteResult.NotFound
            is Decision.Invalid -> RemoteResult.Invalid(decision.message)
        }
    }

    private fun RemoteResult<Decision.Apply>.toActionResult(): RemoteResult<RemoteAction> =
        map { RemoteResult.Success(it.saved!!) }

    /** Executa com timeout e converte qualquer exceção em [RemoteResult]. */
    private suspend fun <T> guarded(block: suspend () -> RemoteResult<T>): RemoteResult<T> =
        try {
            withTimeoutOrNull(TIMEOUT_MS) { block() } ?: RemoteResult.Transient("timeout")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            mapFirestoreError(e)
        }

    private companion object {
        const val TIMEOUT_MS = 20_000L
        const val MAX_BATCH = 450
        const val OP_TTL_MS = 30L * 24 * 60 * 60 * 1000
    }
}

// Só Success transporta T; as outras variantes são RemoteResult<Nothing>, por isso o cast é seguro.
@Suppress("UNCHECKED_CAST")
private inline fun <T, R> RemoteResult<T>.map(onSuccess: (T) -> RemoteResult<R>): RemoteResult<R> =
    if (this is RemoteResult.Success) onSuccess(value) else this as RemoteResult<R>

/** Código do Firestore (ou erro de rede/outro) -> resultado. Desconhecidos são Transient (repetir é seguro). */
internal fun mapFirestoreError(e: Throwable): RemoteResult<Nothing> {
    val message = e.message ?: e.javaClass.simpleName
    if (e !is FirebaseFirestoreException) return RemoteResult.Transient(message)
    return when (e.code) {
        FirebaseFirestoreException.Code.UNAUTHENTICATED,
        FirebaseFirestoreException.Code.PERMISSION_DENIED -> RemoteResult.Unauthorized
        FirebaseFirestoreException.Code.INVALID_ARGUMENT,
        FirebaseFirestoreException.Code.FAILED_PRECONDITION,
        FirebaseFirestoreException.Code.OUT_OF_RANGE -> RemoteResult.Invalid(message)
        // ABORTED, UNAVAILABLE, DEADLINE_EXCEEDED, CANCELLED, INTERNAL, UNKNOWN, RESOURCE_EXHAUSTED
        // e o resto (NOT_FOUND também: pode ser "base de dados não criada", não um registo em falta).
        else -> RemoteResult.Transient(message)
    }
}

internal fun RemoteAction.toMap(): Map<String, Any?> = mapOf(
    "id" to id, "type" to type.name, "quantity" to quantity, "co2Kg" to co2Kg, "waterL" to waterL,
    "xp" to xp, "occurredAt" to occurredAt, "source" to source.name, "updatedAt" to updatedAt,
    "version" to version,
)

/** null se faltar um campo, tiver tipo errado ou o enum for desconhecido. Números podem vir como Long ou Double. */
internal fun actionFromMap(m: Map<String, Any?>?): RemoteAction? {
    if (m == null) return null
    return RemoteAction(
        id = m["id"] as? String ?: return null,
        type = (m["type"] as? String)?.let { n -> ActionType.values().firstOrNull { it.name == n } } ?: return null,
        quantity = (m["quantity"] as? Number)?.toDouble() ?: return null,
        co2Kg = (m["co2Kg"] as? Number)?.toDouble() ?: return null,
        waterL = (m["waterL"] as? Number)?.toDouble() ?: return null,
        xp = (m["xp"] as? Number)?.toInt() ?: return null,
        occurredAt = (m["occurredAt"] as? Number)?.toLong() ?: return null,
        source = (m["source"] as? String)?.let { n -> ActionSource.values().firstOrNull { it.name == n } } ?: return null,
        updatedAt = (m["updatedAt"] as? Number)?.toLong() ?: return null,
        version = (m["version"] as? Number)?.toLong() ?: return null,
    )
}
