package pt.ubi.di.pdm.ecotrack.ui.inicio

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import pt.ubi.di.pdm.ecotrack.data.local.ActionEntity
import pt.ubi.di.pdm.ecotrack.domain.ActionType
import pt.ubi.di.pdm.ecotrack.domain.SyncState
import pt.ubi.di.pdm.ecotrack.ui.action
import java.time.Clock
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime

/** Suporte comum aos testes do painel (Início, Impacto, Conquistas, Ação registada). */

val LISBON: ZoneId = ZoneId.of("Europe/Lisbon")

/** Quinta-feira, 26 de novembro de 2026, 10:00. A semana vai de 23 a 29. */
val TODAY: LocalDate = LocalDate.of(2026, 11, 26)

fun fixedClock(): Clock = Clock.fixed(ZonedDateTime.of(2026, 11, 26, 10, 0, 0, 0, LISBON).toInstant(), LISBON)

fun millisOf(date: LocalDate, hour: Int = 12, minute: Int = 0): Long =
    ZonedDateTime.of(date, java.time.LocalTime.of(hour, minute), LISBON).toInstant().toEpochMilli()

fun act(
    id: String,
    date: LocalDate,
    type: ActionType = ActionType.CAMINHAR,
    quantity: Double = 5.0,
    hour: Int = 12,
    minute: Int = 0,
    xp: Int = 25,
    syncState: SyncState = SyncState.SYNCED,
    deleted: Boolean = false,
): ActionEntity =
    action(id, type, quantity, millisOf(date, hour, minute), syncState, deleted).copy(xp = xp)

/** [n] dias seguidos a terminar em [last], um por dia. */
fun streakOf(n: Int, last: LocalDate = TODAY, type: ActionType = ActionType.CAMINHAR): List<ActionEntity> =
    (0 until n).map { act("s$it", last.minusDays(it.toLong()), type) }

@OptIn(ExperimentalCoroutinesApi::class)
fun <T> TestScope.collecting(flow: StateFlow<T>): StateFlow<T> {
    backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { flow.collect {} }
    return flow
}
