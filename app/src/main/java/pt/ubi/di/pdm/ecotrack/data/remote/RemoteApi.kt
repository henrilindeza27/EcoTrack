package pt.ubi.di.pdm.ecotrack.data.remote

import pt.ubi.di.pdm.ecotrack.data.local.ActionEntity
import pt.ubi.di.pdm.ecotrack.domain.ActionSource
import pt.ubi.di.pdm.ecotrack.domain.ActionType
import pt.ubi.di.pdm.ecotrack.domain.SyncState

/** Cópia de uma ação tal como o servidor a conhece. `version` sobe 1 a cada escrita aceite. */
data class RemoteAction(
    val id: String,
    val type: ActionType,
    val quantity: Double,
    val co2Kg: Double,
    val waterL: Double,
    val xp: Int,
    val occurredAt: Long,
    val source: ActionSource,
    val updatedAt: Long,
    val version: Long = 0,
)

sealed interface RemoteResult<out T> {
    data class Success<T>(val value: T) : RemoteResult<T>

    /** O registo mudou no servidor desde `baseVersion` (409). */
    data class Conflict(val server: RemoteAction) : RemoteResult<Nothing>

    /** O registo não existe (ou já foi apagado) no servidor (404/410). */
    data object NotFound : RemoteResult<Nothing>

    /** O servidor rejeitou os dados (400/422). Repetir sem alterar não resolve. */
    data class Invalid(val message: String) : RemoteResult<Nothing>

    /** Sessão expirada ou inválida (401). */
    data object Unauthorized : RemoteResult<Nothing>

    /** Rede em baixo, timeout, 5xx, 429. Repetir mais tarde. */
    data class Transient(val message: String) : RemoteResult<Nothing>
}

/**
 * Contrato da camada remota. Implementações: [FirestoreRemoteApi] (Firebase) e [FakeRemoteApi]
 * (modo de demonstração e testes).
 *
 * Requisitos que cada implementação tem de cumprir para as garantias da sincronização valerem:
 * - `opId` é uma chave de idempotência: repetir um pedido com o mesmo `opId` devolve o resultado
 *   da primeira vez e não volta a aplicar a escrita.
 * - o `id` da ação é gerado no cliente (UUID) e é o id do recurso no servidor.
 * - update/delete usam concorrência otimista: se `baseVersion` não for a versão atual devolve
 *   [RemoteResult.Conflict] com a cópia do servidor.
 * - update/delete de um registo que não existe devolve [RemoteResult.NotFound].
 * - [listActions] não devolve registos apagados.
 */
interface RemoteApi {
    suspend fun createAction(opId: String, action: RemoteAction): RemoteResult<RemoteAction>
    suspend fun updateAction(opId: String, action: RemoteAction, baseVersion: Long?): RemoteResult<RemoteAction>
    suspend fun deleteAction(opId: String, id: String, baseVersion: Long?): RemoteResult<Unit>
    suspend fun listActions(): RemoteResult<List<RemoteAction>>
}

fun ActionEntity.toRemote() = RemoteAction(
    id = id, type = type, quantity = quantity, co2Kg = co2Kg, waterL = waterL, xp = xp,
    occurredAt = occurredAt, source = source, updatedAt = updatedAt, version = serverVersion ?: 0,
)

/** `photoUri` é só local (não há upload sem backend), por isso vem da linha existente. */
fun RemoteAction.toEntity(photoUri: String? = null) = ActionEntity(
    id = id, type = type, quantity = quantity, co2Kg = co2Kg, waterL = waterL, xp = xp,
    occurredAt = occurredAt, source = source, photoUri = photoUri, updatedAt = updatedAt,
    serverVersion = version, syncState = SyncState.SYNCED,
)
