package pt.ubi.di.pdm.ecotrack.data.local

import androidx.room.Database
import androidx.room.RoomDatabase
import pt.ubi.di.pdm.ecotrack.domain.SyncState

// shortcut: exportSchema desligado e sem migrações enquanto a versão for 1; ligar antes da primeira alteração de schema publicada.
@Database(
    entities = [ActionEntity::class, PendingOpEntity::class, SyncMetaEntity::class],
    version = 1,
    exportSchema = false,
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun actionDao(): ActionDao
    abstract fun pendingOpDao(): PendingOpDao
    abstract fun syncMetaDao(): SyncMetaDao
}

/**
 * Recalcula `actions.syncState` a partir da fila: NEEDS_ATTENTION se algum op da ação estiver
 * nesse estado, PENDING se houver ops, SYNCED se não houver nenhum.
 * Chamar dentro da mesma transação que alterou os ops.
 */
suspend fun AppDatabase.refreshSyncState(actionId: String) {
    val ops = pendingOpDao().forAction(actionId)
    val state = when {
        ops.any { it.state == OpState.NEEDS_ATTENTION } -> SyncState.NEEDS_ATTENTION
        ops.isNotEmpty() -> SyncState.PENDING
        else -> SyncState.SYNCED
    }
    actionDao().setSyncState(actionId, state)
}
