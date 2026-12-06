package pt.ubi.di.pdm.ecotrack.data

import androidx.room.withTransaction
import java.util.UUID
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import pt.ubi.di.pdm.ecotrack.data.local.ActionEntity
import pt.ubi.di.pdm.ecotrack.data.local.AppDatabase
import pt.ubi.di.pdm.ecotrack.data.local.OpError
import pt.ubi.di.pdm.ecotrack.data.local.OpState
import pt.ubi.di.pdm.ecotrack.data.local.OpType
import pt.ubi.di.pdm.ecotrack.data.local.PendingOpEntity
import pt.ubi.di.pdm.ecotrack.data.local.refreshSyncState
import pt.ubi.di.pdm.ecotrack.data.remote.toEntity
import pt.ubi.di.pdm.ecotrack.domain.Impact
import pt.ubi.di.pdm.ecotrack.domain.SyncState
import pt.ubi.di.pdm.ecotrack.sync.SyncScheduler

/** Implementação de [ActionRepository] sobre Room. Ver o contrato na interface. */
class OfflineActionRepository(
    private val db: AppDatabase,
    private val scheduler: SyncScheduler,
    private val now: () -> Long = System::currentTimeMillis,
) : ActionRepository {
    private val actions get() = db.actionDao()
    private val ops get() = db.pendingOpDao()

    override fun observeActions(): Flow<List<ActionEntity>> = actions.observeVisible()

    override fun observeAction(id: String): Flow<ActionEntity?> = actions.observe(id)

    override fun observeAttention(actionId: String): Flow<PendingOpEntity?> = ops.observeAttention(actionId)

    override fun observeSyncSummary(): Flow<SyncSummary> = combine(
        actions.observeCount(SyncState.PENDING),
        actions.observeCount(SyncState.NEEDS_ATTENTION),
        db.syncMetaDao().observe(),
    ) { pending, attention, meta -> SyncSummary(pending, attention, meta?.lastPullAt, meta?.lastOutcome) }

    override suspend fun create(draft: ActionDraft): String {
        requireValid(draft)
        val id = newId()
        val t = now()
        db.withTransaction {
            actions.upsert(
                ActionEntity(
                    id = id, type = draft.type, quantity = draft.quantity,
                    co2Kg = Impact.co2Kg(draft.type, draft.quantity),
                    waterL = Impact.waterL(draft.type, draft.quantity),
                    xp = Impact.XP_PER_ACTION, occurredAt = t, source = draft.source,
                    photoUri = draft.photoUri, updatedAt = t,
                ),
            )
            ops.insert(PendingOpEntity(opId = newId(), actionId = id, type = OpType.CREATE, createdAt = t))
            db.refreshSyncState(id)
        }
        scheduler.requestSync()
        return id
    }

    override suspend fun update(id: String, draft: ActionDraft) {
        requireValid(draft)
        val changed = db.withTransaction {
            val row = visible(id) ?: return@withTransaction false
            val t = now()
            actions.upsert(
                row.copy(
                    type = draft.type, quantity = draft.quantity,
                    co2Kg = Impact.co2Kg(draft.type, draft.quantity),
                    waterL = Impact.waterL(draft.type, draft.quantity),
                    xp = Impact.XP_PER_ACTION, source = draft.source,
                    photoUri = draft.photoUri, updatedAt = t,
                ),
            )
            val invalid = ops.forAction(id).firstOrNull {
                it.state == OpState.NEEDS_ATTENTION && it.errorKind == OpError.INVALID
            }
            if (invalid != null) ops.update(invalid.requeued())
            else ops.insert(PendingOpEntity(opId = newId(), actionId = id, type = OpType.UPDATE, createdAt = t))
            db.refreshSyncState(id)
            true
        }
        if (changed) scheduler.requestSync()
    }

    override suspend fun delete(id: String) {
        val changed = db.withTransaction {
            val row = visible(id) ?: return@withTransaction false
            val t = now()
            // Apagar passa por cima do que estava à espera de decisão: esses ops saem, senão o
            // tombstone ficava invisível atrás deles. Se era um DELETE em conflito, apagar outra
            // vez é a mesma escolha que "apagar mesmo assim" e usa a versão que o servidor mostrou.
            val stuck = ops.forAction(id).filter { it.state == OpState.NEEDS_ATTENTION }
            stuck.forEach { ops.delete(it.seq) }
            val base = stuck.firstOrNull { it.type == OpType.DELETE }?.serverCopy?.version ?: row.serverVersion
            actions.upsert(row.copy(deleted = true, updatedAt = t, serverVersion = base))
            ops.insert(PendingOpEntity(opId = newId(), actionId = id, type = OpType.DELETE, createdAt = t))
            db.refreshSyncState(id)
            true
        }
        if (changed) scheduler.requestSync()
    }

    override suspend fun keepMine(actionId: String) {
        val changed = db.withTransaction {
            val row = actions.get(actionId) ?: return@withTransaction false
            val op = attentionOp(actionId) ?: return@withTransaction false
            when (op.errorKind) {
                OpError.CONFLICT -> {
                    actions.upsert(
                        row.copy(
                            serverVersion = op.serverCopy?.version ?: row.serverVersion,
                            deleted = row.deleted || op.type == OpType.DELETE,
                        ),
                    )
                    // O registo já existe no servidor: repetir um CREATE daria conflito para sempre.
                    ops.update(op.requeued().copy(type = if (op.type == OpType.CREATE) OpType.UPDATE else op.type))
                }
                OpError.NOT_FOUND -> {
                    actions.upsert(row.copy(serverVersion = null))
                    ops.update(op.requeued().copy(type = OpType.CREATE))
                }
                else -> ops.update(op.requeued())
            }
            db.refreshSyncState(actionId)
            true
        }
        if (changed) scheduler.requestSync()
    }

    override suspend fun useServer(actionId: String) {
        val changed = db.withTransaction {
            val row = actions.get(actionId) ?: return@withTransaction false
            val op = attentionOp(actionId) ?: return@withTransaction false
            val copy = op.serverCopy
            ops.deleteForAction(actionId)
            when {
                copy != null -> actions.upsert(copy.toEntity(photoUri = row.photoUri))
                row.serverVersion == null || op.errorKind == OpError.NOT_FOUND -> actions.deleteById(actionId)
                else -> db.refreshSyncState(actionId)
            }
            true
        }
        if (changed) scheduler.requestSync()
    }

    /** Uma ação já apagada (tombstone) não se edita nem se apaga outra vez. */
    private suspend fun visible(id: String) = actions.get(id)?.takeUnless { it.deleted }

    private suspend fun attentionOp(actionId: String) =
        ops.forAction(actionId).firstOrNull { it.state == OpState.NEEDS_ATTENTION }

    private fun PendingOpEntity.requeued() = copy(
        opId = newId(), state = OpState.PENDING, attempts = 0,
        errorKind = null, errorMessage = null, serverCopy = null,
    )

    private fun requireValid(draft: ActionDraft) =
        require(draft.quantity > 0) { "quantity tem de ser > 0" }

    private fun newId() = UUID.randomUUID().toString()
}
