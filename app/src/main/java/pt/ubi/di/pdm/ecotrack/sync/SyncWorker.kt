package pt.ubi.di.pdm.ecotrack.sync

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.util.Log
import androidx.work.BackoffPolicy
import androidx.work.CoroutineWorker
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import pt.ubi.di.pdm.ecotrack.EcoTrackApp
import pt.ubi.di.pdm.ecotrack.community.communityRepository
import java.util.concurrent.TimeUnit

/**
 * CONTRATO: corre `appContainer.syncEngine.sync()` (obtido de `applicationContext as EcoTrackApp`).
 * DONE -> publica o valor da semana no ranking e Result.success(); RETRY -> Result.retry(); AUTH_REQUIRED -> Result.failure().
 */
class SyncWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val container = (applicationContext as EcoTrackApp).container
        return when (container.syncEngine.sync()) {
            SyncOutcome.DONE -> {
                container.communityRepository.api.publishMine()
                Result.success()
            }
            SyncOutcome.RETRY -> Result.retry()
            SyncOutcome.AUTH_REQUIRED -> Result.failure()
        }
    }
}

/**
 * CONTRATO: `enqueueUniqueWork(UNIQUE_NAME, ExistingWorkPolicy.REPLACE, ...)` de um OneTimeWorkRequest
 * de [SyncWorker] com constraint NetworkType.CONNECTED e backoff EXPONENTIAL (30 s).
 * REPLACE é seguro porque cada op tem chave de idempotência: cancelar a meio não duplica nada.
 * A constraint só decide quando tentar; quem diz se a API respondeu é o resultado do pedido.
 */
class WorkManagerSyncScheduler(private val context: Context) : SyncScheduler {
    override fun requestSync() {
        val request = OneTimeWorkRequestBuilder<SyncWorker>()
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
            .build()
        try {
            WorkManager.getInstance(context).enqueueUniqueWork(UNIQUE_NAME, ExistingWorkPolicy.REPLACE, request)
        } catch (e: IllegalStateException) {
            // WorkManager ainda não inicializado (arranque); o próximo pedido ou arranque volta a tentar.
            Log.w("WorkManagerSyncScheduler", "WorkManager indisponível", e)
        }
    }

    companion object {
        const val UNIQUE_NAME = "ecotrack-sync"
    }
}

/**
 * CONTRATO: emite true quando a rede por omissão tem NET_CAPABILITY_VALIDATED, false caso contrário
 * (ConnectivityManager.registerDefaultNetworkCallback em callbackFlow, com valor inicial e distinctUntilChanged).
 * Serve só para o texto do banner; não é garantia de que a API responde.
 */
fun Context.observeOnline(): Flow<Boolean> = callbackFlow {
    val cm = getSystemService(ConnectivityManager::class.java)
    fun validated(c: NetworkCapabilities?) = c?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) == true
    trySend(validated(cm.getNetworkCapabilities(cm.activeNetwork)))
    val callback = object : ConnectivityManager.NetworkCallback() {
        override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
            trySend(validated(caps))
        }

        override fun onLost(network: Network) {
            trySend(false)
        }
    }
    cm.registerDefaultNetworkCallback(callback)
    awaitClose { cm.unregisterNetworkCallback(callback) }
}.distinctUntilChanged()
