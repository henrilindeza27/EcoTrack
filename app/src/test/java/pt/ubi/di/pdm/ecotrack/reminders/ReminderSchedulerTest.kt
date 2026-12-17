package pt.ubi.di.pdm.ecotrack.reminders

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration
import androidx.work.NetworkType
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.testing.WorkManagerTestInitHelper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import pt.ubi.di.pdm.ecotrack.settings.Settings
import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime

@RunWith(RobolectricTestRunner::class)
class ReminderSchedulerTest {
    private val HOUR = 3_600_000L
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val clock = Clock.fixed(Instant.parse("2026-11-25T18:00:00Z"), ZoneId.of("UTC"))
    private val scheduler = ReminderScheduler(context, clock)

    @Before fun init() = WorkManagerTestInitHelper.initializeTestWorkManager(context, Configuration.Builder().build())

    private fun infos() = WorkManager.getInstance(context).getWorkInfosForUniqueWork(ReminderScheduler.UNIQUE_NAME).get()

    @Test fun turningOnSchedulesOneUniquePeriodicWork() {
        scheduler.apply(Settings())
        val info = infos().single()
        assertEquals(WorkInfo.State.ENQUEUED, info.state)
        assertEquals(NetworkType.NOT_REQUIRED, info.constraints.requiredNetworkType)
    }

    @Test fun changingTheTimeDoesNotCreateASecondWork() {
        scheduler.apply(Settings())
        scheduler.apply(Settings(reminderHour = 21, reminderMinute = 30))
        val active = infos().filter { it.state == WorkInfo.State.ENQUEUED }
        assertEquals(1, active.size)
        assertEquals(1, infos().size)
    }

    @Test fun changingTheTimeAfterTheFirstRunReschedulesToTheNewTime() {
        val scheduler = ReminderScheduler(context, Clock.systemUTC())
        scheduler.apply(Settings())
        val first = infos().single()
        WorkManagerTestInitHelper.getTestDriver(context)!!.setInitialDelayMet(first.id)
        // Depois de correr, a próxima execução fica marcada para daqui a um período (24 h).
        repeat(250) { if (infos().single().nextScheduleTimeMillis < System.currentTimeMillis() + 23 * HOUR) Thread.sleep(20) }
        assertTrue(infos().single().nextScheduleTimeMillis > System.currentTimeMillis() + 23 * HOUR)

        val target = ZonedDateTime.now(ZoneId.of("UTC")).plusHours(2)
        scheduler.apply(Settings(reminderHour = target.hour, reminderMinute = target.minute))
        assertTrue(infos().single().nextScheduleTimeMillis <= System.currentTimeMillis() + 2 * HOUR)
    }

    @Test fun turningOffOrDisablingNotificationsCancels() {
        scheduler.apply(Settings())
        scheduler.apply(Settings(dailyReminder = false))
        assertEquals(WorkInfo.State.CANCELLED, infos().single().state)

        scheduler.apply(Settings())
        scheduler.apply(Settings(notificationsEnabled = false))
        assertEquals(0, infos().count { it.state == WorkInfo.State.ENQUEUED })
    }

    @Test fun wifiOnlyRequiresAnUnmeteredNetwork() {
        scheduler.apply(Settings(wifiOnly = true))
        assertEquals(NetworkType.UNMETERED, infos().single().constraints.requiredNetworkType)
        scheduler.apply(Settings(wifiOnly = false))
        assertEquals(NetworkType.NOT_REQUIRED, infos().single().constraints.requiredNetworkType)
    }

    @Test fun snoozeEnqueuesASingleOneTimeWork() {
        scheduler.snooze()
        scheduler.snooze()
        val snoozed = WorkManager.getInstance(context).getWorkInfosForUniqueWork(ReminderScheduler.SNOOZE_NAME).get()
        assertEquals(1, snoozed.count { it.state == WorkInfo.State.ENQUEUED })
    }
}
