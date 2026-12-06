package pt.ubi.di.pdm.ecotrack.data.remote

/**
 * Encaminha cada pedido para o servidor da conta com sessão iniciada; sem sessão responde
 * Unauthorized, que é o que um backend real faria e é o que leva a sincronização a pedir novo login.
 */
class SessionRemoteApi(
    private val userId: () -> String?,
    private val serverFor: (userId: String) -> RemoteApi,
) : RemoteApi {
    private suspend fun <T> call(request: suspend (RemoteApi) -> RemoteResult<T>): RemoteResult<T> =
        userId()?.let { request(serverFor(it)) } ?: RemoteResult.Unauthorized

    override suspend fun createAction(opId: String, action: RemoteAction) = call { it.createAction(opId, action) }

    override suspend fun updateAction(opId: String, action: RemoteAction, baseVersion: Long?) =
        call { it.updateAction(opId, action, baseVersion) }

    override suspend fun deleteAction(opId: String, id: String, baseVersion: Long?) =
        call { it.deleteAction(opId, id, baseVersion) }

    override suspend fun listActions() = call { it.listActions() }
}
