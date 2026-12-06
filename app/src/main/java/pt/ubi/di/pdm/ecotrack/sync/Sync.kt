package pt.ubi.di.pdm.ecotrack.sync

/**
 * Resultado de uma passagem do [SyncEngine].
 * DONE = não ficou nada por tentar (podem restar ops em NEEDS_ATTENTION, que esperam pelo utilizador).
 * RETRY = falha temporária; tentar de novo com atraso progressivo.
 * AUTH_REQUIRED = sessão expirada; nada avança até o utilizador voltar a entrar.
 */
enum class SyncOutcome { DONE, RETRY, AUTH_REQUIRED }

/** Pede uma sincronização em background. Chamado depois de cada escrita local já estar commitada. */
fun interface SyncScheduler {
    fun requestSync()
}
