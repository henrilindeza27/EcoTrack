package pt.ubi.di.pdm.ecotrack.ui.perfil

import android.os.Looper
import android.view.ViewGroup
import androidx.core.view.children
import androidx.navigation.findNavController
import com.google.android.material.chip.Chip
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import pt.ubi.di.pdm.ecotrack.EcoTrackApp
import pt.ubi.di.pdm.ecotrack.MainActivity
import pt.ubi.di.pdm.ecotrack.R
import pt.ubi.di.pdm.ecotrack.settings.Settings
import pt.ubi.di.pdm.ecotrack.settings.settings
import java.time.DayOfWeek

@RunWith(RobolectricTestRunner::class)
class LembretesFragmentTest {
    @Test
    fun `abrir o ecra nao muda os dias e tocar num dia muda so esse`() {
        Robolectric.buildActivity(MainActivity::class.java).use { controller ->
            val activity = controller.setup().get()
            val store = (activity.application as EcoTrackApp).container.settings
            val days = Settings().reminderDays
            activity.findNavController(R.id.nav_host).navigate(R.id.lembretesFragment)
            shadowOf(Looper.getMainLooper()).idle()
            val chips = activity.findViewById<ViewGroup>(R.id.chip_group_days).children.map { it as Chip }.toList()
            fun marked() = DayOfWeek.entries.filterIndexed { i, _ -> chips[i].isChecked }.toSet()

            assertEquals(days, store.state.value.reminderDays)
            assertEquals(days, marked())

            chips[DayOfWeek.FRIDAY.ordinal].performClick()
            shadowOf(Looper.getMainLooper()).idle()
            assertEquals(days - DayOfWeek.FRIDAY, store.state.value.reminderDays)
            assertEquals(days - DayOfWeek.FRIDAY, marked())
        }
    }
}
