package pt.ubi.di.pdm.ecotrack.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Update
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow
import pt.ubi.di.pdm.ecotrack.domain.SyncState

@Dao
interface ActionDao {
    @Query("SELECT * FROM actions WHERE deleted = 0 ORDER BY occurredAt DESC")
    fun observeVisible(): Flow<List<ActionEntity>>

    @Query("SELECT * FROM actions WHERE id = :id AND deleted = 0")
    fun observe(id: String): Flow<ActionEntity?>

    /** Inclui tombstones. */
    @Query("SELECT * FROM actions WHERE id = :id")
    suspend fun get(id: String): ActionEntity?

    /** Inclui tombstones. */
    @Query("SELECT * FROM actions")
    suspend fun all(): List<ActionEntity>

    @Upsert
    suspend fun upsert(action: ActionEntity)

    @Query("DELETE FROM actions WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("UPDATE actions SET syncState = :state WHERE id = :id")
    suspend fun setSyncState(id: String, state: SyncState)

    /** Conta também tombstones: uma eliminação por enviar é trabalho pendente. */
    @Query("SELECT COUNT(*) FROM actions WHERE syncState = :state")
    fun observeCount(state: SyncState): Flow<Int>
}

@Dao
interface PendingOpDao {
    @Insert
    suspend fun insert(op: PendingOpEntity): Long

    @Update
    suspend fun update(op: PendingOpEntity)

    @Query("SELECT * FROM pending_ops ORDER BY seq")
    suspend fun all(): List<PendingOpEntity>

    @Query("SELECT * FROM pending_ops WHERE actionId = :actionId ORDER BY seq")
    suspend fun forAction(actionId: String): List<PendingOpEntity>

    @Query("SELECT * FROM pending_ops WHERE actionId = :actionId AND state = 'NEEDS_ATTENTION' ORDER BY seq LIMIT 1")
    fun observeAttention(actionId: String): Flow<PendingOpEntity?>

    @Query("DELETE FROM pending_ops WHERE seq = :seq")
    suspend fun delete(seq: Long)

    @Query("DELETE FROM pending_ops WHERE actionId = :actionId")
    suspend fun deleteForAction(actionId: String)
}

@Dao
interface SyncMetaDao {
    @Query("SELECT * FROM sync_meta WHERE id = 0")
    fun observe(): Flow<SyncMetaEntity?>

    @Query("SELECT * FROM sync_meta WHERE id = 0")
    suspend fun get(): SyncMetaEntity?

    @Upsert
    suspend fun upsert(meta: SyncMetaEntity)
}
