package pt.ubi.di.pdm.ecotrack.profile

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import android.util.Base64
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import pt.ubi.di.pdm.ecotrack.AppContainer
import java.io.ByteArrayOutputStream
import java.io.File
import kotlin.math.min

/**
 * Foto de perfil, uma por conta, guardada neste dispositivo como JPEG pequeno ([SIZE] px).
 * Não usa o Firebase Storage (exige o plano pago): para o ranking vai em base64 dentro da entrada
 * `leaderboard/{uid}` do Firestore (ver FirestoreCommunityApi), o que cabe no plano gratuito.
 *
 * Noutro dispositivo (ou depois de reinstalar) a foto é recuperada dessa entrada ao entrar na conta
 * ([restore], chamado a partir de FirestoreCommunityApi.restorePhoto).
 */
class ProfilePhotoStore(private val dir: File) {
    private val _changes = MutableStateFlow(0)

    /** Muda sempre que alguma foto muda, para os ecrãs voltarem a ler. */
    val changes: StateFlow<Int> = _changes.asStateFlow()

    private fun file(userId: String) = File(dir, "avatar_$userId.jpg")

    fun jpeg(userId: String): ByteArray? = file(userId).takeIf { it.exists() }?.readBytes()

    fun bitmap(userId: String): Bitmap? = jpeg(userId)?.let { BitmapFactory.decodeByteArray(it, 0, it.size) }

    /** Em base64, como vai para o Firestore. */
    fun base64(userId: String): String? = jpeg(userId)?.let { Base64.encodeToString(it, Base64.NO_WRAP) }

    fun save(userId: String, jpeg: ByteArray) {
        file(userId).writeBytes(jpeg)
        _changes.value++
    }

    /**
     * Guarda a foto vinda do ranking (base64) se este dispositivo ainda não tiver uma desta conta.
     * Ignora valores inválidos ou maiores do que a app alguma vez gera. true se guardou.
     */
    fun restore(userId: String, base64: String): Boolean {
        if (jpeg(userId) != null) return false
        val bytes = try {
            Base64.decode(base64, Base64.DEFAULT)
        } catch (_: IllegalArgumentException) {
            return false
        }
        val isJpeg = bytes.size > 2 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xD8.toByte()
        if (!isJpeg || bytes.size > MAX_BYTES || BitmapFactory.decodeByteArray(bytes, 0, bytes.size) == null) return false
        save(userId, bytes)
        return true
    }

    fun clear(userId: String) {
        file(userId).delete()
        _changes.value++
    }

    companion object {
        const val SIZE = 128

        /** Teto em bytes do JPEG: em base64 fica abaixo dos 40 000 caracteres que as regras aceitam. */
        const val MAX_BYTES = 28_000

        /** Recorta ao centro em quadrado, reduz para [SIZE] px e comprime até caber em [MAX_BYTES]. */
        fun compress(source: Bitmap): ByteArray {
            val side = min(source.width, source.height)
            val square = Bitmap.createBitmap(source, (source.width - side) / 2, (source.height - side) / 2, side, side)
            val small = Bitmap.createScaledBitmap(square, SIZE, SIZE, true)
            var quality = 85
            while (true) {
                val out = ByteArrayOutputStream()
                small.compress(Bitmap.CompressFormat.JPEG, quality, out)
                if (out.size() <= MAX_BYTES || quality <= 30) return out.toByteArray()
                quality -= 15
            }
        }

        /** Lê uma imagem escolhida pelo utilizador já reduzida (não carrega a foto inteira em memória). */
        fun decode(context: Context, uri: Uri): Bitmap =
            ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, uri)) { decoder, info, _ ->
                val shortest = min(info.size.width, info.size.height)
                val scale = (shortest / (SIZE * 2)).coerceAtLeast(1)
                decoder.setTargetSize(info.size.width / scale, info.size.height / scale)
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            }

        /** base64 vindo do servidor -> imagem; null se for inválido. */
        fun fromBase64(value: String): Bitmap? = try {
            Base64.decode(value, Base64.DEFAULT).let { BitmapFactory.decodeByteArray(it, 0, it.size) }
        } catch (_: IllegalArgumentException) {
            null
        }
    }
}

val AppContainer.profilePhotos: ProfilePhotoStore
    get() = single(ProfilePhotoStore::class.java) { ProfilePhotoStore(it.filesDir) }
