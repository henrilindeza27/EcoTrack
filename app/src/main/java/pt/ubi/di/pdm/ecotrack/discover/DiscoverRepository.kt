package pt.ubi.di.pdm.ecotrack.discover

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.os.CancellationSignal
import androidx.core.content.ContextCompat
import androidx.core.location.LocationManagerCompat
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import pt.ubi.di.pdm.ecotrack.AppContainer
import java.io.File

/** Cache local (um ficheiro por conta) da última resposta de [DiscoverApi]. */
class DiscoverRepository(
    dir: File,
    api: DiscoverApi,
    clock: () -> Long = System::currentTimeMillis,
    io: CoroutineDispatcher = Dispatchers.IO,
) {
    private val cache = CachedRepository(dir, "discover", clock, DiscoverData::toJson, ::discoverFromJson, io) { api.fetch() }

    fun forUser(userId: String): CachedStore<DiscoverData> = cache.forUser(userId)
}

/** Mesma noção de "online" do resto da app (ligação validada); usado pelas simulações para falharem sem rede. */
fun Context.isOnlineNow(): Boolean {
    val cm = getSystemService(ConnectivityManager::class.java)
    return cm.getNetworkCapabilities(cm.activeNetwork)?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) == true
}

val AppContainer.discoverRepository: DiscoverRepository
    get() = single(DiscoverRepository::class.java) { ctx ->
        DiscoverRepository(ctx.filesDir, OpenMeteoDiscoverApi(location = { ctx.approximateLocation() }))
    }

/**
 * Posição aproximada para a qualidade do ar: a última conhecida pelo sistema ou, se não houver,
 * uma leitura nova (no máximo 5 s). null sem permissão, sem localização ligada ou sem resposta.
 */
@SuppressLint("MissingPermission")
private suspend fun Context.approximateLocation(): Pair<Double, Double>? {
    val granted = listOf(Manifest.permission.ACCESS_COARSE_LOCATION, Manifest.permission.ACCESS_FINE_LOCATION)
        .any { checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }
    if (!granted) return null
    val lm = getSystemService(LocationManager::class.java)
    val providers = lm.getProviders(true)
    val location = providers.mapNotNull { lm.getLastKnownLocation(it) }.maxByOrNull { it.time }
        // getProviders(true) só lista os que a permissão concedida deixa usar. Pede a todos ao mesmo
        // tempo e fica com a primeira resposta (a rede é rápida mas pode não existir; o GPS é o contrário).
        ?: withTimeoutOrNull(5_000) {
            channelFlow {
                listOf(LocationManager.NETWORK_PROVIDER, LocationManager.GPS_PROVIDER).filter { it in providers }
                    .forEach { provider -> launch { currentLocation(lm, provider)?.let { send(it) } } }
            }.firstOrNull()
        }
    return location?.let { it.latitude to it.longitude }
}

@SuppressLint("MissingPermission")
private suspend fun Context.currentLocation(lm: LocationManager, provider: String): Location? =
    suspendCancellableCoroutine { cont ->
        val cancel = CancellationSignal()
        cont.invokeOnCancellation { cancel.cancel() }
        LocationManagerCompat.getCurrentLocation(lm, provider, cancel, ContextCompat.getMainExecutor(this)) {
            if (cont.isActive) cont.resume(it)
        }
    }
