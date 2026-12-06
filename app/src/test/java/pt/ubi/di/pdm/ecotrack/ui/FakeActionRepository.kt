package pt.ubi.di.pdm.ecotrack.ui

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.TestDispatcher
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.rules.TestWatcher
import org.junit.runner.Description
import pt.ubi.di.pdm.ecotrack.data.ActionDraft
import pt.ubi.di.pdm.ecotrack.data.ActionRepository
import pt.ubi.di.pdm.ecotrack.data.SyncSummary
import pt.ubi.di.pdm.ecotrack.data.local.ActionEntity
import pt.ubi.di.pdm.ecotrack.data.local.PendingOpEntity
import pt.ubi.di.pdm.ecotrack.domain.ActionSource
import pt.ubi.di.pdm.ecotrack.domain.ActionType
import pt.ubi.di.pdm.ecotrack.domain.Impact
import pt.ubi.di.pdm.ecotrack.domain.SyncState

/** Repositório em memória: só emite o que o real emitiria (sem tombstones). Regista as chamadas. */
class FakeActionRepository(initial: List<ActionEntity> = emptyList()) : ActionRepository {
    val actions = MutableStateFlow(initial)
    val attention = MutableStateFlow<PendingOpEntity?>(null)
    val summary = MutableStateFlow(SyncSummary(0, 0, 1L, null))

    val created = mutableListOf<ActionDraft>()
    val updated = mutableListOf<Pair<String, ActionDraft>>()
    val deleted = mutableListOf<String>()
    val keptMine = mutableListOf<String>()
    val usedServer = mutableListOf<String>()

    override fun observeActions(): Flow<List<ActionEntity>> = actions.map { l -> l.filter { !it.deleted } }
    override fun observeAction(id: String): Flow<ActionEntity?> =
        actions.map { l -> l.firstOrNull { it.id == id && !it.deleted } }

    override fun observeAttention(actionId: String): Flow<PendingOpEntity?> = attention
    override fun observeSyncSummary(): Flow<SyncSummary> = summary

    override suspend fun create(draft: ActionDraft): String {
        created += draft
        return "new"
    }

    override suspend fun update(id: String, draft: ActionDraft) {
        updated += id to draft
    }

    override suspend fun delete(id: String) {
        deleted += id
    }

    override suspend fun keepMine(actionId: String) {
        keptMine += actionId
    }

    override suspend fun useServer(actionId: String) {
        usedServer += actionId
    }
}

fun action(
    id: String = "a1",
    type: ActionType = ActionType.CAMINHAR,
    quantity: Double = 5.0,
    occurredAt: Long = 0L,
    syncState: SyncState = SyncState.SYNCED,
    deleted: Boolean = false,
    source: ActionSource = ActionSource.MANUAL,
    photoUri: String? = null,
) = ActionEntity(
    id = id, type = type, quantity = quantity,
    co2Kg = Impact.co2Kg(type, quantity), waterL = Impact.waterL(type, quantity),
    xp = Impact.XP_PER_ACTION, occurredAt = occurredAt, source = source, photoUri = photoUri,
    updatedAt = occurredAt, syncState = syncState, deleted = deleted,
)

@OptIn(ExperimentalCoroutinesApi::class)
class MainDispatcherRule(private val dispatcher: TestDispatcher = UnconfinedTestDispatcher()) : TestWatcher() {
    override fun starting(description: Description) = Dispatchers.setMain(dispatcher)
    override fun finished(description: Description) = Dispatchers.resetMain()
}
