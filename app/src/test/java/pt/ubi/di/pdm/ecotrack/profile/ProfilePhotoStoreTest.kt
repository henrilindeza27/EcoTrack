package pt.ubi.di.pdm.ecotrack.profile

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class ProfilePhotoStoreTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test fun compressCropsToSmallSquareUnderLimit() {
        val wide = Bitmap.createBitmap(1200, 800, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.GREEN) }
        val jpeg = ProfilePhotoStore.compress(wide)
        assertTrue(jpeg.size <= ProfilePhotoStore.MAX_BYTES)
        val back = BitmapFactory.decodeByteArray(jpeg, 0, jpeg.size)
        assertEquals(ProfilePhotoStore.SIZE, back.width)
        assertEquals(ProfilePhotoStore.SIZE, back.height)
    }

    @Test fun eachAccountHasItsOwnPhotoAndClearRemovesIt() {
        val store = ProfilePhotoStore(tmp.root)
        val jpeg = ProfilePhotoStore.compress(Bitmap.createBitmap(300, 300, Bitmap.Config.ARGB_8888))
        val before = store.changes.value

        store.save("u1", jpeg)
        assertNotNull(store.base64("u1"))
        assertNull(store.base64("u2"))
        assertNotNull(ProfilePhotoStore.fromBase64(store.base64("u1")!!))

        store.clear("u1")
        assertNull(store.jpeg("u1"))
        assertEquals(before + 2, store.changes.value)
    }

    @Test fun restoreSavesOnlyWhenThereIsNoLocalPhotoAndTheValueIsUsable() {
        val store = ProfilePhotoStore(tmp.root)
        val remote = ProfilePhotoStore(tmp.newFolder()).apply {
            save("x", ProfilePhotoStore.compress(Bitmap.createBitmap(300, 300, Bitmap.Config.ARGB_8888)))
        }.base64("x")!!

        assertEquals("base64 inválido", false, store.restore("u1", "%%%"))
        assertNull(store.jpeg("u1"))

        assertTrue(store.restore("u1", remote))
        assertNotNull(store.jpeg("u1"))

        val local = store.jpeg("u1")!!.copyOf()
        assertEquals("já há foto local: não a substitui", false, store.restore("u1", remote))
        assertTrue(local.contentEquals(store.jpeg("u1")!!))
    }
}
