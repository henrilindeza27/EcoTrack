package pt.ubi.di.pdm.ecotrack.ui.sensores

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.core.net.toUri
import java.io.File
import java.util.UUID

/** Copia fotos para `filesDir/photos/<uuid>.jpg` (só neste dispositivo). Chamar fora da thread principal. */
object SensoresPhotos {
    private const val MAX_SIDE = 1600

    private fun newFile(context: Context): File =
        File(context.filesDir, "photos").apply { mkdirs() }.let { File(it, "${UUID.randomUUID()}.jpg") }

    fun saveBitmap(context: Context, bitmap: Bitmap): String? = runCatching {
        val file = newFile(context)
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 90, it) }
        Uri.fromFile(file).toString()
    }.getOrNull()

    /** Reduz a imagem escolhida (evita fotos de 12 MP no ecrã de detalhe) e grava-a como JPEG. */
    // shortcut: ignora a rotação EXIF da galeria; tratar se aparecerem fotos viradas.
    fun copyFromGallery(context: Context, source: Uri): String? = runCatching {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(source)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / sample > MAX_SIDE) sample *= 2
        val bitmap = context.contentResolver.openInputStream(source)?.use {
            BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })
        } ?: return null
        saveBitmap(context, bitmap).also { bitmap.recycle() }
    }.getOrNull()

    fun delete(uri: String) {
        runCatching { uri.toUri().path?.let { File(it).delete() } }
    }
}
