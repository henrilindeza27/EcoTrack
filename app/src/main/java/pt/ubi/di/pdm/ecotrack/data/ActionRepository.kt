package pt.ubi.di.pdm.ecotrack.data

import kotlinx.coroutines.flow.Flow
import pt.ubi.di.pdm.ecotrack.data.local.ActionEntity
import pt.ubi.di.pdm.ecotrack.data.local.PendingOpEntity
import pt.ubi.di.pdm.ecotrack.domain.ActionSource
import pt.ubi.di.pdm.ecotrack.domain.ActionType
import pt.ubi.di.pdm.ecotrack.sync.SyncOutcome

/** O que o utilizador preenche. co2/água/xp são calculados pelo repositório com [pt.ubi.di.pdm.ecotrack.domain.Impact]. */
data class ActionDraft(
    val type: ActionType,
    val quantity: Double,
    val source: ActionSource = ActionSource.MANUAL,
    val photoUri: String? = null,
)

data class SyncSummary(
    /** Ações guardadas só neste dispositivo (inclui eliminações por enviar). */
    val pending: Int,
    val needsAttention: Int,
    /** null = este dispositivo nunca descarregou dados do servidor (primeiro arranque). */
    val lastPullAt: Long?,
    val lastOutcome: SyncOutcome?,
)

/**
 * Única porta de entrada da UI para ações. A UI lê sempre da base local; nenhuma chamada daqui
 * espera pela rede.
 *
 * CONTRATO das escritas: a alteração na tabela `actions`, o `pending_op` correspondente e o
 * `refreshSyncState` acontecem na MESMA transação Room; só depois do commit se chama
 * `SyncScheduler.requestSync()`.
 */
interface ActionRepository {
    /** Sem tombstones, mais recentes primeiro. */
    fun observeActions(): Flow<List<ActionEntity>>

    /** null se não existir ou estiver apagada. */
    fun observeAction(id: String): Flow<ActionEntity?>

    /** O op desta ação que espera decisão do utilizador, se houver. */
    fun observeAttention(actionId: String): Flow<PendingOpEntity?>

    fun observeSyncSummary(): Flow<SyncSummary>

    /** Cria com id UUID novo, `occurredAt`/`updatedAt` = agora, op CREATE. Devolve o id. `quantity` tem de ser > 0. */
    suspend fun create(draft: ActionDraft): String

    /**
     * Altera tipo/quantidade/fonte/foto e recalcula o impacto; mantém `occurredAt`, `serverVersion`.
     * Se a ação tiver um op NEEDS_ATTENTION com errorKind INVALID, esta edição é a correção: esse op
     * volta a PENDING com opId novo e erro limpo, sem criar outro op. Caso contrário, novo op UPDATE.
     */
    suspend fun update(id: String, draft: ActionDraft)

    /**
     * Marca `deleted = true` (tombstone) e cria op DELETE. A linha só sai quando o servidor confirmar.
     * Ops desta ação em NEEDS_ATTENTION são apagados (a eliminação substitui a decisão pendente);
     * se o servidor tiver uma versão mais recente, o DELETE entra em conflito e a ação reaparece
     * a pedir decisão, por isso nada de outro dispositivo é deitado fora em silêncio.
     */
    suspend fun delete(id: String)

    /**
     * Resolve o op em NEEDS_ATTENTION mantendo a versão local. O op volta a PENDING com opId novo:
     * - CONFLICT: `serverVersion` da linha = versão da cópia do servidor (a próxima tentativa passa por cima dela);
     *   se o op for DELETE, a linha volta a `deleted = true` (o motor de sync tinha-a reposto visível);
     * - NOT_FOUND: o op passa a CREATE e `serverVersion` = null (recria o registo no servidor).
     */
    suspend fun keepMine(actionId: String)

    /**
     * Resolve o op em NEEDS_ATTENTION descartando as alterações locais por enviar desta ação
     * (todos os seus ops são apagados):
     * - há `serverCopy`: a linha passa a ser a cópia do servidor (SYNCED, preserva photoUri);
     * - sem cópia e `serverVersion == null` (o servidor nunca teve o registo) ou errorKind NOT_FOUND: apaga a linha;
     * - caso contrário: a linha fica SYNCED e o próximo pull repõe os dados do servidor.
     */
    suspend fun useServer(actionId: String)
}
