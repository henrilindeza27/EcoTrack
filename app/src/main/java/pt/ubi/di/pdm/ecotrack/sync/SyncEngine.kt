package pt.ubi.di.pdm.ecotrack.sync

import androidx.room.withTransaction
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import pt.ubi.di.pdm.ecotrack.data.local.AppDatabase
import pt.ubi.di.pdm.ecotrack.data.local.OpError
import pt.ubi.di.pdm.ecotrack.data.local.OpState
import pt.ubi.di.pdm.ecotrack.data.local.OpType
import pt.ubi.di.pdm.ecotrack.data.local.PendingOpEntity
import pt.ubi.di.pdm.ecotrack.data.local.SyncMetaEntity
import pt.ubi.di.pdm.ecotrack.data.local.refreshSyncState
import pt.ubi.di.pdm.ecotrack.data.remote.RemoteApi
import pt.ubi.di.pdm.ecotrack.data.remote.RemoteResult
import pt.ubi.di.pdm.ecotrack.data.remote.toEntity
import pt.ubi.di.pdm.ecotrack.data.remote.toRemote
import pt.ubi.di.pdm.ecotrack.domain.SyncState

/**
 * Envia a fila `pending_ops` para o servidor e depois descarrega o estado do servidor.
 *
 * CONTRATO (implementar exatamente isto):
 *
 * Só corre uma passagem de cada vez (Mutex). Uma chamada concorrente espera pela anterior.
 *
 * PUSH. Repetir até não haver op elegível: escolher o op PENDING com menor `seq` cuja ação não
 * tenha nenhum op em NEEDS_ATTENTION (uma ação bloqueada não bloqueia as outras). Voltar a ler a
 * fila em cada iteração, para apanhar ops criados durante a passagem. Para o op escolhido, ler a
 * linha atual da ação (tombstones incluídos):
 * - linha inexistente: apagar o op sem enviar.
 * - linha com `deleted = true`: enviar na mesma. Os dados continuam na linha e é este envio que
 *   devolve a versão de que o DELETE seguinte precisa (um CREATE cuja resposta se perdeu pode já
 *   estar no servidor).
 * - CREATE: `remote.createAction(op.opId, row.toRemote())`.
 * - UPDATE: `remote.updateAction(op.opId, row.toRemote(), row.serverVersion)`.
 * - DELETE: `remote.deleteAction(op.opId, actionId, row.serverVersion)`.
 * Resultado (cada um aplicado numa única transação):
 * - Success (CREATE/UPDATE): apagar o op, gravar a `version` devolvida em `serverVersion` da linha
 *   relida dentro da transação (sem tocar nos outros campos, que podem ter edições locais mais
 *   recentes) e chamar `refreshSyncState`.
 * - Success ou NotFound (DELETE): apagar o op, os restantes ops da ação e a linha.
 * - Conflict: op -> NEEDS_ATTENTION, errorKind CONFLICT, `serverCopy` = cópia recebida; refreshSyncState.
 *   Se o op for DELETE, repor `deleted = false` na linha: a ação volta a aparecer marcada como
 *   "requer atenção", porque apagar deitaria fora uma alteração feita noutro dispositivo e essa
 *   escolha é do utilizador.
 * - NotFound (UPDATE): op -> NEEDS_ATTENTION, errorKind NOT_FOUND; refreshSyncState.
 * - Invalid: op -> NEEDS_ATTENTION, errorKind INVALID, errorMessage; refreshSyncState.
 * - Conflict/NotFound/Invalid num CREATE/UPDATE cuja linha está `deleted`: apagar esse op e
 *   continuar, sem NEEDS_ATTENTION. Um tombstone não aparece na UI, por isso ficaria preso sem
 *   saída; o DELETE que vem a seguir resolve (ou entra ele em conflito, visível).
 * - Transient: `attempts + 1` no op, gravar lastOutcome = RETRY e devolver RETRY de imediato.
 * - Unauthorized: gravar lastOutcome = AUTH_REQUIRED e devolver AUTH_REQUIRED de imediato.
 * Nenhum erro apaga ou altera os dados da linha em `actions`.
 *
 * PULL (só se o push não parou por Transient/Unauthorized): `remote.listActions()`.
 * Transient -> RETRY; Unauthorized -> AUTH_REQUIRED (gravando lastOutcome). Em Success, numa
 * transação (a fila é lida dentro dela, para não pisar uma escrita local feita durante o pedido):
 * - ações com qualquer op na fila ficam intocadas (o local pendente ganha até ser resolvido; é
 *   isto que impede um registo apagado offline de reaparecer);
 * - as restantes do servidor: upsert via `toEntity(photoUri da linha local, se existir)`;
 * - linhas locais SYNCED sem ops que não vêm na lista: apagar (foram apagadas noutro dispositivo);
 * - gravar `lastPullAt = now()` e lastOutcome = DONE.
 * Devolver DONE.
 */
class SyncEngine(
    private val db: AppDatabase,
    private val remote: RemoteApi,
    private val now: () -> Long = System::currentTimeMillis,
) {
    private val mutex = Mutex()

    suspend fun sync(): SyncOutcome = mutex.withLock { push() ?: pull() }

    /** null = fila esgotada (nada parou a passagem). */
    private suspend fun push(): SyncOutcome? {
        val ops = db.pendingOpDao()
        val actions = db.actionDao()
        while (true) {
            val queue = ops.all()
            val blocked = queue.filter { it.state == OpState.NEEDS_ATTENTION }.map { it.actionId }.toSet()
            val op = queue.firstOrNull { it.state == OpState.PENDING && it.actionId !in blocked } ?: return null
            val row = actions.get(op.actionId)
            if (row == null) {
                ops.delete(op.seq)
                continue
            }
            val stop: SyncOutcome? = when (op.type) {
                OpType.CREATE -> applySave(op, remote.createAction(op.opId, row.toRemote()))
                OpType.UPDATE -> applySave(op, remote.updateAction(op.opId, row.toRemote(), row.serverVersion))
                OpType.DELETE -> when (val r = remote.deleteAction(op.opId, op.actionId, row.serverVersion)) {
                    is RemoteResult.Success, RemoteResult.NotFound -> {
                        db.withTransaction {
                            ops.deleteForAction(op.actionId)
                            actions.deleteById(op.actionId)
                        }
                        null
                    }
                    else -> applyFailure(op, r)
                }
            }
            if (stop != null) return stop
        }
    }

    private suspend fun applySave(op: PendingOpEntity, r: RemoteResult<pt.ubi.di.pdm.ecotrack.data.remote.RemoteAction>): SyncOutcome? {
        if (r !is RemoteResult.Success) return applyFailure(op, r)
        db.withTransaction {
            db.pendingOpDao().delete(op.seq)
            db.actionDao().get(op.actionId)?.let { db.actionDao().upsert(it.copy(serverVersion = r.value.version)) }
            db.refreshSyncState(op.actionId)
        }
        return null
    }

    /** Aplica um resultado que não é Success; devolve o desfecho se a passagem tem de parar. */
    private suspend fun applyFailure(op: PendingOpEntity, r: RemoteResult<*>): SyncOutcome? {
        when (r) {
            is RemoteResult.Transient -> db.withTransaction {
                db.pendingOpDao().update(op.copy(attempts = op.attempts + 1))
                setOutcome(SyncOutcome.RETRY)
            }.let { return SyncOutcome.RETRY }
            RemoteResult.Unauthorized -> {
                db.withTransaction { setOutcome(SyncOutcome.AUTH_REQUIRED) }
                return SyncOutcome.AUTH_REQUIRED
            }
            is RemoteResult.Conflict -> attention(op, OpError.CONFLICT, null, r.server)
            RemoteResult.NotFound -> attention(op, OpError.NOT_FOUND, null, null)
            is RemoteResult.Invalid -> attention(op, OpError.INVALID, r.message, null)
            is RemoteResult.Success -> error("Success tratado pelo chamador")
        }
        return null
    }

    private suspend fun attention(
        op: PendingOpEntity,
        kind: OpError,
        message: String?,
        server: pt.ubi.di.pdm.ecotrack.data.remote.RemoteAction?,
    ) = db.withTransaction {
        val row = db.actionDao().get(op.actionId)
        if (op.type != OpType.DELETE && row?.deleted == true) {
            // O utilizador já apagou a ação: a falha de um CREATE/UPDATE anterior deixou de interessar.
            // Larga-se o op em vez de prender um registo que a UI não mostra; o DELETE seguinte decide.
            db.pendingOpDao().delete(op.seq)
            return@withTransaction
        }
        db.pendingOpDao().update(
            op.copy(state = OpState.NEEDS_ATTENTION, errorKind = kind, errorMessage = message, serverCopy = server),
        )
        // Um DELETE que não passou volta a mostrar a ação, para o utilizador poder decidir.
        if (op.type == OpType.DELETE && row != null) db.actionDao().upsert(row.copy(deleted = false))
        db.refreshSyncState(op.actionId)
    }

    private suspend fun pull(): SyncOutcome {
        val list = when (val r = remote.listActions()) {
            is RemoteResult.Success -> r.value
            is RemoteResult.Unauthorized -> return finish(SyncOutcome.AUTH_REQUIRED)
            else -> return finish(SyncOutcome.RETRY)
        }
        db.withTransaction {
            val withOps = db.pendingOpDao().all().map { it.actionId }.toSet()
            val local = db.actionDao().all().associateBy { it.id }
            list.filter { it.id !in withOps }.forEach { db.actionDao().upsert(it.toEntity(local[it.id]?.photoUri)) }
            val serverIds = list.map { it.id }.toSet()
            local.values
                .filter { it.syncState == SyncState.SYNCED && it.id !in withOps && it.id !in serverIds }
                .forEach { db.actionDao().deleteById(it.id) }
            val meta = db.syncMetaDao().get() ?: SyncMetaEntity()
            db.syncMetaDao().upsert(meta.copy(lastPullAt = now(), lastOutcome = SyncOutcome.DONE))
        }
        return SyncOutcome.DONE
    }

    private suspend fun finish(o: SyncOutcome): SyncOutcome {
        db.withTransaction { setOutcome(o) }
        return o
    }

    private suspend fun setOutcome(o: SyncOutcome) {
        val meta = db.syncMetaDao().get() ?: SyncMetaEntity()
        db.syncMetaDao().upsert(meta.copy(lastOutcome = o))
    }
}
