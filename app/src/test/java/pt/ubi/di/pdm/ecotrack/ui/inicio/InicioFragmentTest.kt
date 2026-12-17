package pt.ubi.di.pdm.ecotrack.ui.inicio

import android.graphics.Bitmap
import android.os.Looper
import android.view.View
import android.widget.TextView
import androidx.core.view.isVisible
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import pt.ubi.di.pdm.ecotrack.EcoTrackApp
import pt.ubi.di.pdm.ecotrack.MainActivity
import pt.ubi.di.pdm.ecotrack.R
import pt.ubi.di.pdm.ecotrack.profile.ProfilePhotoStore
import pt.ubi.di.pdm.ecotrack.profile.profilePhotos

@RunWith(RobolectricTestRunner::class)
class InicioFragmentTest {
    @Test
    fun `mostra o primeiro nome e a foto de perfil`() {
        val container = ApplicationProvider.getApplicationContext<EcoTrackApp>().container
        runBlocking { container.authRepository.signUp("Ana Silva", "ana@ecotrack.pt", "palavra-passe-de-teste") }
        container.profilePhotos.save(
            container.authRepository.session.value!!.userId,
            ProfilePhotoStore.compress(Bitmap.createBitmap(300, 300, Bitmap.Config.ARGB_8888)),
        )
        Robolectric.buildActivity(MainActivity::class.java).use { controller ->
            val activity = controller.setup().get()
            // Os dados vêm do Room, noutra thread.
            val greeting = activity.findViewById<TextView>(R.id.text_greeting)
            repeat(100) {
                shadowOf(Looper.getMainLooper()).idle()
                if (greeting.text.toString() != "Olá!") return@repeat
                Thread.sleep(20)
            }
            assertEquals("Olá, Ana!", greeting.text.toString())
            assertTrue(activity.findViewById<View>(R.id.foto).isVisible)
        }
    }
}
