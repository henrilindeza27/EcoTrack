package pt.ubi.di.pdm.ecotrack.cloud

import com.google.android.gms.tasks.Task
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * Espera por uma `Task` do Firebase dentro de uma coroutine; lança a exceção da Task se falhar.
 * Evita a dependência kotlinx-coroutines-play-services por causa de uma função.
 * Cancelar a coroutine não cancela o pedido já enviado: quem chama tem de aguentar que ele
 * ainda seja aplicado no servidor.
 */
suspend fun <T> Task<T>.await(): T = suspendCancellableCoroutine { continuation ->
    addOnCompleteListener { task ->
        val error = task.exception
        when {
            error != null -> continuation.resumeWithException(error)
            task.isCanceled -> continuation.cancel()
            else -> @Suppress("UNCHECKED_CAST") continuation.resume(task.result as T)
        }
    }
}
