package pt.ubi.di.pdm.ecotrack.community

import com.google.firebase.firestore.FieldPath
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.SetOptions
import com.google.firebase.firestore.Source
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withTimeoutOrNull
import pt.ubi.di.pdm.ecotrack.auth.Session
import pt.ubi.di.pdm.ecotrack.cloud.await
import pt.ubi.di.pdm.ecotrack.data.local.ActionEntity
import pt.ubi.di.pdm.ecotrack.discover.FetchResult
import pt.ubi.di.pdm.ecotrack.profile.ProfilePhotoStore
import java.time.ZoneId
import kotlin.random.Random

/**
 * Ranking semanal no Firestore. Um documento por conta em `leaderboard/{uid}`:
 * `name`, `co2Kg` (desta semana), `week` ([weekId]), `updatedAt` (timestamp do servidor) e,
 * se a conta tiver foto, `photo` (JPEG ~128 px em base64; sem Firebase Storage, que é pago).
 * Ver as regras em `firestore.rules` (todos os autenticados leem; cada um só escreve o seu).
 *
 * GLOBAL: publica primeiro o valor desta conta (melhor esforço: se falhar, o ranking lê-se na mesma),
 * depois lê todas as entradas e devolve as outras pessoas, ordenadas; sem valor desta semana contam 0.
 * Cada conta também se publica no fim de cada sincronização ([publishMine]), mesmo sem abrir a Comunidade.
 * AMIGOS: publica da mesma forma e lê `users/{uid}/friends` (nome guardado ao adicionar) e as
 * entradas do leaderboard desses amigos; quem ainda não tem valor desta semana aparece com 0.
 *
 * Amigos: cada conta tem um código curto em `friendCodes/{código}` (`uid`, `name`). Adicionar um
 * código escreve `users/{eu}/friends/{amigo}` e `users/{amigo}/friends/{eu}` num só lote.
 *
 * shortcut: o valor é calculado e escrito pelo cliente, por isso uma app alterada pode mentir
 * (as regras só limitam o intervalo); para um ranking à prova de batota calcular numa Cloud Function.
 */
class FirestoreCommunityApi(
    private val db: FirebaseFirestore,
    private val session: () -> Session?,
    private val actions: suspend () -> List<ActionEntity>,
    private val photo: (userId: String) -> String? = { null },
    private val clock: () -> Long = System::currentTimeMillis,
    private val zone: ZoneId = ZoneId.systemDefault(),
) : CommunityApi {
    override suspend fun weeklyRanking(scope: RankScope): FetchResult<List<RankEntry>> {
        val me = session() ?: return FetchResult.Unavailable("sem sessão")
        return try {
            withTimeoutOrNull(TIMEOUT_MS) {
                val now = clock()
                val week = weekId(now, zone)
                publish(me, week, weekCo2(actions(), now, zone))
                if (scope == RankScope.AMIGOS) return@withTimeoutOrNull FetchResult.Success(friendsRanking(me.userId, week))
                // shortcut: lê as entradas de todas as contas e ordena aqui (uma leitura por conta);
                // com milhares de utilizadores criar o índice week+co2Kg e usar orderBy/limit.
                val docs = db.collection(COLLECTION).get(Source.SERVER).await().documents
                FetchResult.Success(rankingFrom(docs.map { it.id to it.data }, me.userId, week))
            } ?: FetchResult.Unavailable("timeout")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            FetchResult.Unavailable(e.message ?: e.javaClass.simpleName)
        }
    }

    override suspend fun publishMine() {
        val me = session() ?: return
        withTimeoutOrNull(TIMEOUT_MS) {
            val now = clock()
            // Ao entrar na conta isto pode correr antes de restorePhoto: não apagar a foto que está na entrada.
            publish(me, weekId(now, zone), weekCo2(actions(), now, zone), keepPhoto = true)
        }
    }

    private suspend fun publish(me: Session, week: String, co2Kg: Double, keepPhoto: Boolean = false) {
        try {
            // set sem merge: sem foto local, o campo `photo` sai da entrada (remover a foto funciona igual).
            val entry = mutableMapOf<String, Any>(
                "name" to nameOf(me),
                "co2Kg" to co2Kg.coerceIn(0.0, MAX_CO2),
                "week" to week,
                "updatedAt" to FieldValue.serverTimestamp(),
            )
            photo(me.userId)?.takeIf { it.length <= MAX_PHOTO }?.let { entry["photo"] = it }
            val doc = db.collection(COLLECTION).document(me.userId)
            (if (keepPhoto) doc.set(entry, SetOptions.merge()) else doc.set(entry)).await()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // Sem publicar, o ranking mostra-se na mesma; tenta de novo na próxima atualização.
        }
    }

    private suspend fun friendsRanking(myUid: String, week: String): List<RankEntry> {
        val friends = friendsOf(db, myUid).get(Source.SERVER).await().documents
            .map { it.id to (it.getString("name") ?: "?") }
        // whereIn aceita no máximo 30 valores por pedido.
        val board = friends.map { it.first }.chunked(30).flatMap { ids ->
            db.collection(COLLECTION).whereIn(FieldPath.documentId(), ids).get(Source.SERVER).await().documents
        }.associate { it.id to it.data }
        return friendsFrom(friends, board, week)
    }

    @Volatile private var codeCache: Pair<String, String>? = null

    override suspend fun myFriendCode(): String? {
        val me = session() ?: return null
        codeCache?.takeIf { it.first == me.userId }?.let { return it.second }
        return guarded {
            val existing = db.collection(CODES).whereEqualTo("uid", me.userId).limit(1)
                .get(Source.SERVER).await().documents.firstOrNull()?.id
            (existing ?: createCode(me))?.also { codeCache = me.userId to it }
        }
    }

    /** Escolhe um código livre. Um código já usado por outra conta é recusado pelas regras (seria um update). */
    private suspend fun createCode(me: Session): String? {
        repeat(5) {
            val code = (1..FRIEND_CODE_LENGTH).map { FRIEND_CODE_ALPHABET[random.nextInt(FRIEND_CODE_ALPHABET.length)] }.joinToString("")
            try {
                db.collection(CODES).document(code).set(mapOf("uid" to me.userId, "name" to nameOf(me))).await()
                return code
            } catch (e: FirebaseFirestoreException) {
                if (e.code != FirebaseFirestoreException.Code.PERMISSION_DENIED) throw e
            }
        }
        return null
    }

    override suspend fun addFriend(code: String): AddFriendResult {
        val me = session() ?: return AddFriendResult.FAILED
        val c = normalizeFriendCode(code) ?: return AddFriendResult.NOT_FOUND
        return guarded {
            val doc = db.collection(CODES).document(c).get(Source.SERVER).await()
            val uid = doc.getString("uid") ?: return@guarded AddFriendResult.NOT_FOUND
            if (uid == me.userId) return@guarded AddFriendResult.SELF
            val name = doc.getString("name")?.take(MAX_NAME)?.ifEmpty { null } ?: "?"
            db.batch()
                .set(friendsOf(db, me.userId).document(uid), mapOf("name" to name, "since" to FieldValue.serverTimestamp()))
                .set(friendsOf(db, uid).document(me.userId), mapOf("name" to nameOf(me), "since" to FieldValue.serverTimestamp()))
                .commit().await()
            AddFriendResult.ADDED
        } ?: AddFriendResult.FAILED
    }

    override suspend fun removeFriend(id: String): Boolean {
        val me = session() ?: return false
        return guarded {
            db.batch()
                .delete(friendsOf(db, me.userId).document(id))
                .delete(friendsOf(db, id).document(me.userId))
                .commit().await()
            true
        } ?: false
    }

    /** Corre [block] com timeout; qualquer falha (rede, regras) dá null. */
    private suspend fun <T> guarded(block: suspend () -> T?): T? = try {
        withTimeoutOrNull(TIMEOUT_MS) { block() }
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }

    companion object {
        const val COLLECTION = "leaderboard"
        const val CODES = "friendCodes"
        const val FRIENDS = "friends"
        private val random = Random.Default

        private fun nameOf(me: Session) = me.name.trim().take(MAX_NAME).ifEmpty { "?" }

        private fun friendsOf(db: FirebaseFirestore, uid: String) =
            db.collection("users").document(uid).collection(FRIENDS)

        /**
         * Ao eliminar a conta: sai da lista de cada amigo, apaga a sua lista e o seu código.
         * Lança exceção se falhar.
         */
        suspend fun deleteFriendsAndCode(db: FirebaseFirestore, userId: String) {
            val batch = db.batch()
            friendsOf(db, userId).get(Source.SERVER).await().documents.forEach {
                batch.delete(friendsOf(db, it.id).document(userId))
                batch.delete(it.reference)
            }
            db.collection(CODES).whereEqualTo("uid", userId).get(Source.SERVER).await().documents.forEach { batch.delete(it.reference) }
            batch.commit().await()
        }

        const val TOP = 50
        const val MAX_NAME = 40
        const val MAX_CO2 = 10_000.0
        const val MAX_PHOTO = 40_000
        private const val TIMEOUT_MS = 20_000L

        /**
         * Ao entrar: se este dispositivo não tem foto desta conta, recupera a da entrada do ranking.
         * Melhor esforço (sem rede ou sem entrada fica sem foto). Tem de correr antes da primeira
         * publicação, que escreve a entrada sem foto quando não há foto local.
         */
        suspend fun restorePhoto(db: FirebaseFirestore, userId: String, photos: ProfilePhotoStore) {
            if (photos.jpeg(userId) != null) return
            try {
                withTimeoutOrNull(RESTORE_TIMEOUT_MS) {
                    db.collection(COLLECTION).document(userId).get(Source.SERVER).await().getString("photo")
                }?.let { photos.restore(userId, it) }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
            }
        }

        private const val RESTORE_TIMEOUT_MS = 5_000L

        /** Apaga a entrada desta conta (ao eliminar a conta). Lança exceção se falhar. */
        suspend fun deleteEntry(db: FirebaseFirestore, userId: String) {
            db.collection(COLLECTION).document(userId).delete().await()
        }
    }
}

/**
 * Documentos (id, dados) -> as outras pessoas, por CO2 descendente, no máximo [FirestoreCommunityApi.TOP].
 * Uma entrada de outra semana conta com 0. Ignora ilegíveis.
 */
internal fun rankingFrom(docs: List<Pair<String, Map<String, Any?>?>>, myUid: String, week: String): List<RankEntry> =
    docs.asSequence()
        .filter { it.first != myUid }
        .mapNotNull { (id, m) ->
            val name = m?.get("name") as? String ?: return@mapNotNull null
            val co2 = if (m["week"] == week) (m["co2Kg"] as? Number)?.toDouble() ?: return@mapNotNull null else 0.0
            RankEntry(name, co2, (m["photo"] as? String)?.takeIf { it.isNotEmpty() }, id)
        }
        .sortedByDescending { it.co2Kg }
        .take(FirestoreCommunityApi.TOP)
        .toList()

/**
 * Amigos (id, nome guardado) + entradas do leaderboard -> ranking dos amigos, por CO2 descendente.
 * Sem entrada desta semana o amigo conta com 0; o nome e a foto do leaderboard têm prioridade (são mais recentes).
 */
internal fun friendsFrom(friends: List<Pair<String, String>>, board: Map<String, Map<String, Any?>?>, week: String): List<RankEntry> =
    friends.map { (id, savedName) ->
        val m = board[id]
        val co2 = if (m?.get("week") == week) (m["co2Kg"] as? Number)?.toDouble() ?: 0.0 else 0.0
        RankEntry(
            (m?.get("name") as? String)?.ifEmpty { null } ?: savedName,
            co2,
            (m?.get("photo") as? String)?.takeIf { it.isNotEmpty() },
            id,
        )
    }.sortedByDescending { it.co2Kg }
