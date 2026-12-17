package pt.ubi.di.pdm.ecotrack.reminders

import android.app.Notification
import android.app.NotificationManager
import androidx.test.core.app.ApplicationProvider
import androidx.work.ListenableWorker
import androidx.work.testing.TestListenableWorkerBuilder
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import pt.ubi.di.pdm.ecotrack.EcoTrackApp
import pt.ubi.di.pdm.ecotrack.data.ActionDraft
import pt.ubi.di.pdm.ecotrack.domain.ActionType
import pt.ubi.di.pdm.ecotrack.settings.settings
import java.time.DayOfWeek

@RunWith(RobolectricTestRunner::class)
class ReminderWorkerTest {
    private val app: EcoTrackApp = ApplicationProvider.getApplicationContext()

    private fun runAndReadTitle(): String {
        assertEquals(ListenableWorker.Result.success(), runBlocking { TestListenableWorkerBuilder<ReminderWorker>(app).build().doWork() })
        val shown = app.getSystemService(NotificationManager::class.java).activeNotifications.single().notification
        return shown.extras.getString(Notification.EXTRA_TITLE)!!
    }

    @Test
    fun `avisa com e sem acoes registadas hoje`() {
        app.container.settings.update { it.copy(reminderDays = DayOfWeek.entries.toSet()) }
        assertEquals("Já registaste a tua ação de hoje?", runAndReadTitle())

        runBlocking { app.container.actionRepository.create(ActionDraft(ActionType.CAMINHAR, 2.0)) }
        assertEquals("Já registaste uma ação hoje. Boa!", runAndReadTitle())
    }
}
