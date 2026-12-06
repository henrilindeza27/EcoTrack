package pt.ubi.di.pdm.ecotrack.ui.perfil

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import pt.ubi.di.pdm.ecotrack.auth.FakeAuthRepository
import pt.ubi.di.pdm.ecotrack.data.SyncSummary
import pt.ubi.di.pdm.ecotrack.settings.SettingsStore
import pt.ubi.di.pdm.ecotrack.sync.SyncOutcome
import pt.ubi.di.pdm.ecotrack.ui.FakeActionRepository
import pt.ubi.di.pdm.ecotrack.ui.MainDispatcherRule
import pt.ubi.di.pdm.ecotrack.ui.action

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class PerfilViewModelTest {
    @get:Rule val main = MainDispatcherRule()

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val auth = FakeAuthRepository(context.getSharedPreferences("auth-perfil", Context.MODE_PRIVATE))
    private val repo = FakeActionRepository()
    private val online = MutableStateFlow(true)
    private val store = SettingsStore(context)

    private suspend fun TestScope.vm(): PerfilViewModel {
        auth.signUp("Ana", "ana@ecotrack.pt", "12345678")
        val vm = PerfilViewModel(auth, repo, store, online)
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.state.collect {} }
        return vm
    }

    private fun summary(pending: Int = 0, attention: Int = 0, last: Long? = 5L, outcome: SyncOutcome? = null) =
        SyncSummary(pending, attention, last, outcome)

    @Test fun nameLevelAndXpComeFromTheActions() = runTest {
        // 1340 XP no total = nível 3 com 340 XP (mockup)
        repo.actions.value = List(53) { action("a$it").copy(xp = 25) } + action("b").copy(xp = 15)
        val s = vm().state.value!!
        assertEquals("Ana", s.name)
        assertEquals(3, s.level)
        assertEquals(340, s.xpInLevel)
    }

    @Test fun syncLineInEachState() = runTest {
        val vm = vm()
        repo.summary.value = summary(last = 7L)
        assertEquals(SyncLine.Synced(7L), vm.state.value!!.sync)
        repo.summary.value = summary(last = null)
        assertEquals(SyncLine.Synced(null), vm.state.value!!.sync)
        repo.summary.value = summary(pending = 3)
        assertEquals(SyncLine.Pending(3, offline = false), vm.state.value!!.sync)
        online.value = false
        assertEquals(SyncLine.Pending(3, offline = true), vm.state.value!!.sync)
        repo.summary.value = summary(pending = 3, attention = 2)
        assertEquals(SyncLine.Attention(2), vm.state.value!!.sync)
        repo.summary.value = summary(outcome = SyncOutcome.AUTH_REQUIRED)
        assertEquals(SyncLine.AuthRequired, vm.state.value!!.sync)
    }

    @Test fun exitWarnsOnlyWhenSomethingWouldBeLost() = runTest {
        val vm = vm()
        repo.summary.value = summary()
        assertEquals(0, vm.exit.unsyncedCount())
        repo.summary.value = summary(pending = 2, attention = 1)
        assertEquals(3, vm.exit.unsyncedCount())
    }

    @Test fun signOutEndsTheSessionAndSignalsTheScreen() = runTest {
        val vm = vm()
        vm.exit.signOut()
        assertEquals(null, auth.session.value)
        assertEquals(true, vm.exit.finished.value)
    }

    @Test fun switchesWriteToTheStore() = runTest {
        val vm = vm()
        vm.setNotifications(false)
        vm.setDailyReminder(false)
        vm.setWeeklyGoal(8)
        val s = vm.state.value!!.settings
        assertEquals(Triple(false, false, 8), Triple(s.notificationsEnabled, s.dailyReminder, s.weeklyGoal))
    }
}
