package pt.ubi.di.pdm.ecotrack.data.local

import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import pt.ubi.di.pdm.ecotrack.data.remote.RemoteAction
import pt.ubi.di.pdm.ecotrack.domain.ActionSource
import pt.ubi.di.pdm.ecotrack.domain.ActionType
import pt.ubi.di.pdm.ecotrack.domain.SyncState
import pt.ubi.di.pdm.ecotrack.sync.SyncOutcome

@Entity(tableName = "actions")
data class ActionEntity(
    /** UUID gerado no cliente; é também o id no servidor. */
    @PrimaryKey val id: String,
    val type: ActionType,
    val quantity: Double,
    val co2Kg: Double,
    val waterL: Double,
    val xp: Int,
    val occurredAt: Long,
    val source: ActionSource,
    val photoUri: String? = null,
    val updatedAt: Long,
    /** Última versão confirmada pelo servidor; null = o servidor ainda não conhece o registo. */
    val serverVersion: Long? = null,
    /** Derivado dos pending_ops, ver [refreshSyncState]. */
    val syncState: SyncState = SyncState.PENDING,
    /** Tombstone: apagado localmente, à espera que o servidor confirme. Nunca mostrar na UI. */
    val deleted: Boolean = false,
)

enum class OpType { CREATE, UPDATE, DELETE }
enum class OpState { PENDING, NEEDS_ATTENTION }
enum class OpError { CONFLICT, NOT_FOUND, INVALID }

/**
 * Fila de operações por enviar (outbox). `seq` dá a ordem; ops da mesma ação são enviados por
 * ordem, ops de ações diferentes são independentes. O op não guarda payload: no envio lê-se o
 * estado atual da linha em `actions`.
 */
@Entity(tableName = "pending_ops", indices = [Index("actionId")])
data class PendingOpEntity(
    @PrimaryKey(autoGenerate = true) val seq: Long = 0,
    /** Chave de idempotência. Só muda quando o utilizador resolve um NEEDS_ATTENTION. */
    val opId: String,
    val actionId: String,
    val type: OpType,
    val state: OpState = OpState.PENDING,
    val attempts: Int = 0,
    val errorKind: OpError? = null,
    val errorMessage: String? = null,
    /** Cópia do servidor recebida num conflito, para o utilizador comparar e escolher. */
    @Embedded(prefix = "srv_") val serverCopy: RemoteAction? = null,
    val createdAt: Long,
)

/** Linha única (id = 0) com o estado global da sincronização. */
@Entity(tableName = "sync_meta")
data class SyncMetaEntity(
    @PrimaryKey val id: Int = 0,
    /** Último download completo com sucesso; null = este dispositivo nunca carregou dados. */
    val lastPullAt: Long? = null,
    val lastOutcome: SyncOutcome? = null,
)
