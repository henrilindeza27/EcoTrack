package pt.ubi.di.pdm.ecotrack.ui.perfil

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import androidx.navigation.fragment.findNavController
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import pt.ubi.di.pdm.ecotrack.R
import pt.ubi.di.pdm.ecotrack.auth.AuthError
import pt.ubi.di.pdm.ecotrack.auth.AuthRepository
import pt.ubi.di.pdm.ecotrack.auth.AuthResult
import pt.ubi.di.pdm.ecotrack.data.ActionRepository

/** Terminar sessão / eliminar conta, partilhado pelo Perfil e pela Segurança. */
class SessionExit(
    private val auth: AuthRepository,
    private val actions: ActionRepository,
    private val scope: CoroutineScope,
) {
    private val _finished = MutableStateFlow(false)

    /** true quando a sessão terminou e é preciso voltar às boas-vindas. */
    val finished: StateFlow<Boolean> = _finished.asStateFlow()

    /** Ações que só existem neste dispositivo e se perdem ao terminar a sessão. */
    suspend fun unsyncedCount(): Int = actions.observeSyncSummary().first().let { it.pending + it.needsAttention }

    fun signOut() {
        scope.launch {
            auth.signOut()
            _finished.value = true
        }
    }

    /** Eliminar conta em curso (desativa o botão). */
    private val _deleting = MutableStateFlow(false)
    val deleting: StateFlow<Boolean> = _deleting.asStateFlow()

    /** Último erro ao eliminar a conta; null se não houve ou se está a tentar de novo. */
    private val _deleteError = MutableStateFlow<AuthError?>(null)
    val deleteError: StateFlow<AuthError?> = _deleteError.asStateFlow()

    /** Só termina (finished) se a conta foi mesmo eliminada. */
    fun deleteAccount() {
        if (_deleting.value) return
        _deleting.value = true
        _deleteError.value = null
        scope.launch {
            try {
                when (val r = auth.deleteAccount()) {
                    AuthResult.Success -> _finished.value = true
                    is AuthResult.Failure -> _deleteError.value = r.error
                }
            } finally {
                _deleting.value = false
            }
        }
    }
}

internal fun Fragment.confirmSignOut(unsynced: Int, onConfirmed: () -> Unit) {
    val builder = MaterialAlertDialogBuilder(requireContext()).setTitle(R.string.perfil_terminar_titulo)
    if (unsynced > 0) {
        builder.setMessage(resources.getQuantityString(R.plurals.perfil_terminar_perde, unsynced, unsynced))
            .setPositiveButton(R.string.perfil_terminar_e_perder) { _, _ -> onConfirmed() }
    } else {
        builder.setMessage(R.string.perfil_terminar_mensagem)
            .setPositiveButton(R.string.perfil_terminar) { _, _ -> onConfirmed() }
    }
    builder.setNegativeButton(R.string.perfil_cancelar, null).show()
}

internal fun Fragment.goToWelcome() {
    findNavController().navigate(
        R.id.boasVindasFragment, null,
        androidx.navigation.navOptions { popUpTo(R.id.nav_graph) { inclusive = true } },
    )
}

/** Pede POST_NOTIFICATIONS (Android 13+) quando o utilizador liga o lembrete; [onDenied] reverte o switch. */
internal class NotificationAsk(private val fragment: Fragment, private val onDenied: () -> Unit) {
    private val launcher = fragment.registerForActivityResult(ActivityResultContracts.RequestPermission()) {
        if (!it) {
            onDenied()
            Toast.makeText(fragment.requireContext(), R.string.perfil_permissao_recusada, Toast.LENGTH_LONG).show()
        }
    }

    fun ask() {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(fragment.requireContext(), Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) launcher.launch(Manifest.permission.POST_NOTIFICATIONS)
    }
}
