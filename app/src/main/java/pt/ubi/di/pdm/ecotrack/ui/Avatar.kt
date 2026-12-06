package pt.ubi.di.pdm.ecotrack.ui

import android.graphics.Bitmap
import androidx.core.view.isVisible
import pt.ubi.di.pdm.ecotrack.databinding.ViewAvatarBinding

/** Mostra a foto, ou a inicial do nome se não houver foto. */
fun ViewAvatarBinding.show(name: String, photo: Bitmap?) {
    foto.isVisible = photo != null
    inicial.isVisible = photo == null
    if (photo != null) foto.setImageBitmap(photo) else inicial.text = name.trim().take(1).uppercase()
}
