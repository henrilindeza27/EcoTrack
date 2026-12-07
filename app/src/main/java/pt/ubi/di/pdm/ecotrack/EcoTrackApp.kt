package pt.ubi.di.pdm.ecotrack

import android.app.Application
import android.content.Context
import android.os.Build
import androidx.fragment.app.Fragment
import androidx.room.Room
import androidx.work.WorkManager
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.firestoreSettings
import com.google.firebase.firestore.memoryCacheSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import pt.ubi.di.pdm.ecotrack.auth.AuthRepository
import pt.ubi.di.pdm.ecotrack.auth.FakeAuthRepository
import pt.ubi.di.pdm.ecotrack.auth.FirebaseAuthRepository
import pt.ubi.di.pdm.ecotrack.community.FirestoreCommunityApi
import pt.ubi.di.pdm.ecotrack.profile.profilePhotos
import pt.ubi.di.pdm.ecotrack.data.remote.FirestoreRemoteApi
import pt.ubi.di.pdm.ecotrack.data.ActionRepository
import pt.ubi.di.pdm.ecotrack.data.OfflineActionRepository
import pt.ubi.di.pdm.ecotrack.data.local.AppDatabase
import pt.ubi.di.pdm.ecotrack.data.remote.FakeRemoteApi
import pt.ubi.di.pdm.ecotrack.data.remote.RemoteApi
import pt.ubi.di.pdm.ecotrack.data.remote.SessionRemoteApi
import pt.ubi.di.pdm.ecotrack.sync.SyncEngine
import pt.ubi.di.pdm.ecotrack.sync.SyncScheduler
import pt.ubi.di.pdm.ecotrack.sync.WorkManagerSyncScheduler
import java.io.File
import java.util.concurrent.ConcurrentHashMap

class EcoTrackApp : Application() {
    val container by lazy { AppContainer(this) }
}

/** Injeção de dependências manual: um grafo pequeno não justifica uma framework. */
class AppContainer(val context: Context) {
    val db: AppDatabase by lazy {
        Room.databaseBuilder(context, AppDatabase::class.java, "ecotrack.db").build()
    }

    /**
     * Solução de dados do projeto: Room (local) + Firebase Firestore (cloud).
     * true = o projeto Firebase está configurado (existe `app/google-services.json`) e a cloud é a
     * real. false = modo de demonstração: contas e "servidor" simulados neste dispositivo.
     * Os testes JVM correm sempre em demonstração, para nunca escreverem no projeto Firebase real.
     */
    val cloudEnabled: Boolean =
        Build.FINGERPRINT != "robolectric" && FirebaseApp.getApps(context).isNotEmpty()

    /** Só usar com [cloudEnabled]. */
    val firestore: FirebaseFirestore by lazy {
        FirebaseFirestore.getInstance().apply {
            // O offline é do Room. A cache do SDK fica só em memória para não haver duas cópias
            // locais nem leituras antigas a passarem por estado do servidor.
            firestoreSettings = firestoreSettings { setLocalCacheSettings(memoryCacheSettings { }) }
        }
    }

    private val onSignedIn: () -> Unit = { syncScheduler.requestSync() }
    private val onSignedOut: suspend () -> Unit = {
        WorkManager.getInstance(context).cancelUniqueWork(WorkManagerSyncScheduler.UNIQUE_NAME)
        withContext(Dispatchers.IO) { db.clearAllTables() }
    }

    val authRepository: AuthRepository by lazy {
        if (cloudEnabled) {
            FirebaseAuthRepository(
                auth = FirebaseAuth.getInstance(),
                onSignedIn = {
                    onSignedIn()
                    FirebaseAuth.getInstance().currentUser?.uid?.let {
                        FirestoreCommunityApi.restorePhoto(firestore, it, profilePhotos)
                    }
                },
                onSignedOut = onSignedOut,
                deleteCloudData = {
                    FirestoreCommunityApi.deleteFriendsAndCode(firestore, it)
                    FirestoreCommunityApi.deleteEntry(firestore, it)
                    profilePhotos.clear(it)
                    FirestoreRemoteApi(firestore, it).deleteAllData()
                },
            )
        } else {
            // SIMULADO: contas só neste dispositivo. Ver [FakeAuthRepository].
            FakeAuthRepository(
                prefs = context.getSharedPreferences("auth", Context.MODE_PRIVATE),
                onSignedIn = onSignedIn,
                onSignedOut = onSignedOut,
                onAccountDeleted = {
                    fakeServerFile(it).delete()
                    profilePhotos.clear(it)
                },
            )
        }
    }

    private val fakeServers = ConcurrentHashMap<String, FakeRemoteApi>()
    private fun fakeServerFile(userId: String) = File(context.filesDir, "fake_server_$userId.json")

    /** SIMULADO: o "servidor" de uma conta, um ficheiro por conta. Público para os testes injetarem falhas. */
    fun fakeServer(userId: String): FakeRemoteApi =
        fakeServers.getOrPut(userId) { FakeRemoteApi(fakeServerFile(userId)) }

    private val cloudServers = ConcurrentHashMap<String, RemoteApi>()

    /** O servidor da conta com sessão: Firestore se a cloud estiver configurada, senão a simulação. */
    val remoteApi: RemoteApi by lazy {
        SessionRemoteApi({ authRepository.session.value?.userId }) { userId ->
            if (cloudEnabled) cloudServers.getOrPut(userId) { FirestoreRemoteApi(firestore, userId) }
            else fakeServer(userId)
        }
    }

    val syncScheduler: SyncScheduler by lazy { WorkManagerSyncScheduler(context) }
    val syncEngine: SyncEngine by lazy { SyncEngine(db, remoteApi) }
    val actionRepository: ActionRepository by lazy { OfflineActionRepository(db, syncScheduler) }

    private val singles = ConcurrentHashMap<Class<*>, Any>()

    /**
     * Singleton de uma funcionalidade, criado na primeira utilização. Cada funcionalidade expõe o seu
     * no próprio ficheiro, sem editar este:
     * `val AppContainer.settings get() = single(SettingsStore::class.java) { SettingsStore(it) }`
     */
    @Suppress("UNCHECKED_CAST")
    fun <T : Any> single(type: Class<T>, create: (Context) -> T): T =
        singles.getOrPut(type) { create(context) } as T
}

val Fragment.appContainer: AppContainer
    get() = (requireContext().applicationContext as EcoTrackApp).container
