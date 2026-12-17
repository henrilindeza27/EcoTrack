package pt.ubi.di.pdm.ecotrack.ui.registar

import android.os.Looper
import android.view.View
import android.view.ViewGroup
import androidx.core.view.children
import androidx.core.view.isVisible
import androidx.navigation.findNavController
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import pt.ubi.di.pdm.ecotrack.MainActivity
import pt.ubi.di.pdm.ecotrack.R

@RunWith(RobolectricTestRunner::class)
class RegistarFragmentTest {
    @Test
    fun `escolher outra acao desmarca a anterior`() {
        Robolectric.buildActivity(MainActivity::class.java).use { controller ->
            val activity = controller.setup().get()
            activity.findNavController(R.id.nav_host).navigate(R.id.registarFragment)
            shadowOf(Looper.getMainLooper()).idle()
            val cards = activity.findViewById<ViewGroup>(R.id.lista_tipos)
            fun marked() = cards.children.toList().map { it.findViewById<View>(R.id.visto).isVisible }

            assertEquals(listOf(true, false, false, false), marked())
            for (i in listOf(1, 2, 0)) {
                cards.getChildAt(i).performClick()
                shadowOf(Looper.getMainLooper()).idle()
                assertEquals(List(4) { it == i }, marked())
            }
        }
    }
}
