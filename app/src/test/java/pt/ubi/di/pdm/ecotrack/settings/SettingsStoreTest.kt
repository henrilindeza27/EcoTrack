package pt.ubi.di.pdm.ecotrack.settings

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.DayOfWeek

@RunWith(RobolectricTestRunner::class)
class SettingsStoreTest {
    private val context: Context = ApplicationProvider.getApplicationContext()

    @Test fun defaultsMatchTheMockup() {
        val s = SettingsStore(context).state.value
        assertEquals(true, s.dailyReminder)
        assertEquals(true, s.notificationsEnabled)
        assertEquals(20, s.reminderHour)
        assertEquals(0, s.reminderMinute)
        assertEquals(
            setOf(DayOfWeek.MONDAY, DayOfWeek.TUESDAY, DayOfWeek.WEDNESDAY, DayOfWeek.THURSDAY, DayOfWeek.FRIDAY),
            s.reminderDays,
        )
        assertEquals(false, s.wifiOnly)
        assertEquals(true, s.streakAlert)
        assertEquals(5, s.weeklyGoal)
    }

    @Test fun valuesSurviveANewInstance() {
        SettingsStore(context).update {
            it.copy(
                notificationsEnabled = false, dailyReminder = false, reminderHour = 7, reminderMinute = 45,
                reminderDays = setOf(DayOfWeek.SUNDAY), wifiOnly = true, streakAlert = false, weeklyGoal = 12,
            )
        }
        val s = SettingsStore(context).state.value
        assertEquals(false, s.notificationsEnabled)
        assertEquals(false, s.dailyReminder)
        assertEquals(7 to 45, s.reminderHour to s.reminderMinute)
        assertEquals(setOf(DayOfWeek.SUNDAY), s.reminderDays)
        assertEquals(true, s.wifiOnly)
        assertEquals(false, s.streakAlert)
        assertEquals(12, s.weeklyGoal)
    }

    @Test fun emptyDaySetIsKeptNotReplacedByTheDefault() {
        SettingsStore(context).update { it.copy(reminderDays = emptySet()) }
        assertEquals(emptySet<DayOfWeek>(), SettingsStore(context).state.value.reminderDays)
    }

    @Test fun flowEmitsOnChangeAndCallbackFires() = runTest {
        val seen = mutableListOf<Settings>()
        val store = SettingsStore(context) { seen += it }
        store.update { it.copy(weeklyGoal = 9) }
        assertEquals(9, store.state.first().weeklyGoal)
        assertEquals(listOf(9), seen.map { it.weeklyGoal })
        store.update { it.copy(weeklyGoal = 9) } // sem alteração: nada a avisar
        assertEquals(1, seen.size)
    }

    @Test fun weeklyGoalStaysBetween1And21() {
        val store = SettingsStore(context)
        store.update { it.copy(weeklyGoal = 99) }
        assertEquals(21, store.state.value.weeklyGoal)
        store.update { it.copy(weeklyGoal = 0) }
        assertEquals(1, store.state.value.weeklyGoal)
    }
}
