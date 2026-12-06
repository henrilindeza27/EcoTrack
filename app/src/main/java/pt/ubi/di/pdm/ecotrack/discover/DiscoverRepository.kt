package pt.ubi.di.pdm.ecotrack.discover

import android.content.Context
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

/** Mesma noção de "online" do resto da app (ligação validada); só serve para a simulação falhar sem rede. */
fun Context.isOnlineNow(): Boolean {
    val cm = getSystemService(ConnectivityManager::class.java)
    return cm.getNetworkCapabilities(cm.activeNetwork)?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) == true
}

/** SIMULADO: trocar [FakeDiscoverApi] pela implementação real quando existir fornecedor. */
val AppContainer.discoverRepository: DiscoverRepository
    get() = single(DiscoverRepository::class.java) { ctx ->
        DiscoverRepository(ctx.filesDir, FakeDiscoverApi(delayMs = 600, isReachable = { ctx.isOnlineNow() }))
    }
