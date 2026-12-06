package pt.ubi.di.pdm.ecotrack.data.remote

import pt.ubi.di.pdm.ecotrack.domain.Impact

/**
 * Regras do servidor como funções puras (sem Firebase nem Android). São usadas pelo [FakeRemoteApi] e
 * pelo [FirestoreRemoteApi], para a simulação e a cloud nunca divergirem.
 */
object ServerRules {
    sealed interface Decision {
        /** Aceite. `saved` é a cópia a gravar (com a nova versão); null = apagar o registo. */
        data class Apply(val saved: RemoteAction?) : Decision
        data class Conflict(val server: RemoteAction) : Decision
        data object NotFound : Decision
        data class Invalid(val message: String) : Decision
    }

    /** Mensagem de erro se `quantity` estiver fora de ]0, MAX_QUANTITY]; null se for válida. */
    fun validate(action: RemoteAction): String? =
        if (action.quantity > 0.0 && action.quantity <= Impact.MAX_QUANTITY) null
        else "quantidade fora de ]0, ${Impact.MAX_QUANTITY}]"

    /** `current` = registo com o mesmo id no servidor, ou null. */
    fun create(current: RemoteAction?, action: RemoteAction): Decision =
        validate(action)?.let { Decision.Invalid(it) }
            ?: current?.let { Decision.Conflict(it) }
            ?: Decision.Apply(action.copy(version = 1))

    fun update(current: RemoteAction?, action: RemoteAction, baseVersion: Long?): Decision =
        validate(action)?.let { Decision.Invalid(it) }
            ?: when {
                current == null -> Decision.NotFound
                current.version != baseVersion -> Decision.Conflict(current)
                else -> Decision.Apply(action.copy(version = current.version + 1))
            }

    fun delete(current: RemoteAction?, baseVersion: Long?): Decision = when {
        current == null -> Decision.NotFound
        current.version != baseVersion -> Decision.Conflict(current)
        else -> Decision.Apply(null)
    }
}
