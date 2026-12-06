package pt.ubi.di.pdm.ecotrack.community

import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.Source
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withTimeoutOrNull
import pt.ubi.di.pdm.ecotrack.auth.Session
import pt.ubi.di.pdm.ecotrack.cloud.await
import pt.ubi.di.pdm.ecotrack.data.local.ActionEntity
import pt.ubi.di.pdm.ecotrack.discover.FetchResult
import java.time.ZoneId

/**
 * Ranking semanal no Firestore. Um documento por conta em `leaderboard/{uid}`:
 * `name`, `co2Kg` (desta semana), `week` ([weekId]), `updatedAt` (timestamp do servidor) e,
 * se a conta tiver foto, `photo` (JPEG ~128 px em base64; sem Firebase Storage, que é pago).
 * Ver as regras em `firestore.rules` (todos os autenticados leem; cada um só escreve o seu).
 *
 * GLOBAL: publica primeiro o valor desta conta (melhor esforço: se falhar, o ranking lê-se na mesma),
 * depois lê as entradas com `week` desta semana e devolve as outras pessoas, ordenadas.
 * AMIGOS: ainda não há sistema de amigos, por isso a lista vem vazia (o ecrã mostra só "Tu").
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
        if (scope == RankScope.AMIGOS) return FetchResult.Success(emptyList())
        val me = session() ?: return FetchResult.Unavailable("sem sessão")
        return try {
            withTimeoutOrNull(TIMEOUT_MS) {
                val now = clock()
                val week = weekId(now, zone)
                publish(me, week, weekCo2(actions(), now, zone))
                // shortcut: lê todas as entradas da semana e ordena aqui (evita um índice composto);
                // com milhares de utilizadores criar o índice week+co2Kg e usar orderBy/limit.
                val docs = db.collection(COLLECTION).whereEqualTo("week", week).get(Source.SERVER).await().documents
                FetchResult.Success(rankingFrom(docs.map { it.id to it.data }, me.userId))
            } ?: FetchResult.Unavailable("timeout")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            FetchResult.Unavailable(e.message ?: e.javaClass.simpleName)
        }
    }

    private suspend fun publish(me: Session, week: String, co2Kg: Double) {
        try {
            // set sem merge: sem foto local, o campo `photo` sai da entrada (remover a foto funciona igual).
            val entry = mutableMapOf<String, Any>(
                "name" to me.name.trim().take(MAX_NAME).ifEmpty { "?" },
                "co2Kg" to co2Kg.coerceIn(0.0, MAX_CO2),
                "week" to week,
                "updatedAt" to FieldValue.serverTimestamp(),
            )
            photo(me.userId)?.takeIf { it.length <= MAX_PHOTO }?.let { entry["photo"] = it }
            db.collection(COLLECTION).document(me.userId).set(entry).await()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // Sem publicar, o ranking mostra-se na mesma; tenta de novo na próxima atualização.
        }
    }

    companion object {
        const val COLLECTION = "leaderboard"
        const val TOP = 50
        const val MAX_NAME = 40
        const val MAX_CO2 = 10_000.0
        const val MAX_PHOTO = 40_000
        private const val TIMEOUT_MS = 20_000L

        /** Apaga a entrada desta conta (ao eliminar a conta). Lança exceção se falhar. */
        suspend fun deleteEntry(db: FirebaseFirestore, userId: String) {
            db.collection(COLLECTION).document(userId).delete().await()
        }
    }
}

/** Documentos (id, dados) -> as outras pessoas, por CO2 descendente, no máximo [FirestoreCommunityApi.TOP]. Ignora ilegíveis. */
internal fun rankingFrom(docs: List<Pair<String, Map<String, Any?>?>>, myUid: String): List<RankEntry> =
    docs.asSequence()
        .filter { it.first != myUid }
        .mapNotNull { (_, m) ->
            val name = m?.get("name") as? String ?: return@mapNotNull null
            val co2 = (m["co2Kg"] as? Number)?.toDouble() ?: return@mapNotNull null
            RankEntry(name, co2, (m["photo"] as? String)?.takeIf { it.isNotEmpty() })
        }
        .sortedByDescending { it.co2Kg }
        .take(FirestoreCommunityApi.TOP)
        .toList()
