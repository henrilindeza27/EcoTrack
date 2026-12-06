package pt.ubi.di.pdm.ecotrack.ui.perfil

import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.navigation.fragment.findNavController
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlinx.coroutines.launch
import pt.ubi.di.pdm.ecotrack.R
import pt.ubi.di.pdm.ecotrack.appContainer
import pt.ubi.di.pdm.ecotrack.auth.AuthError
import pt.ubi.di.pdm.ecotrack.databinding.DialogPerfilPasswordBinding
import pt.ubi.di.pdm.ecotrack.databinding.FragmentSegurancaBinding

class SegurancaFragment : Fragment() {
    private var _binding: FragmentSegurancaBinding? = null
    private val binding get() = _binding!!

    private val viewModel: SegurancaViewModel by viewModels {
        viewModelFactory { initializer { SegurancaViewModel(appContainer.authRepository, appContainer.actionRepository) } }
    }

    private var dialog: AlertDialog? = null
    private var dialogBinding: DialogPerfilPasswordBinding? = null

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        _binding = FragmentSegurancaBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        binding.toolbar.setNavigationOnClickListener { findNavController().navigateUp() }
        binding.textNota.setText(
            if (appContainer.cloudEnabled) R.string.seguranca_nota_cloud else R.string.seguranca_demo,
        )
        binding.rowPassword.setOnClickListener { showPasswordDialog() }
        binding.rowExport.setOnClickListener { export() }
        binding.buttonSignout.setOnClickListener {
            viewLifecycleOwner.lifecycleScope.launch {
                confirmSignOut(viewModel.exit.unsyncedCount()) { viewModel.exit.signOut() }
            }
        }
        binding.buttonDelete.setOnClickListener {
            MaterialAlertDialogBuilder(requireContext())
                .setTitle(R.string.seguranca_eliminar)
                .setMessage(R.string.seguranca_eliminar_mensagem)
                .setPositiveButton(R.string.seguranca_eliminar_confirmar) { _, _ -> viewModel.exit.deleteAccount() }
                .setNegativeButton(R.string.perfil_cancelar, null)
                .show()
        }
        viewLifecycleOwner.lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch { viewModel.exit.finished.collect { if (it) goToWelcome() } }
                launch { viewModel.password.collect(::renderPassword) }
                launch { viewModel.exit.deleting.collect { binding.buttonDelete.isEnabled = !it } }
                launch { viewModel.exit.deleteError.collect { it?.let(::showDeleteError) } }
            }
        }
    }

    private fun showDeleteError(error: AuthError) {
        Toast.makeText(
            requireContext(),
            if (error == AuthError.REAUTH_REQUIRED) R.string.seguranca_eliminar_reauth else R.string.seguranca_eliminar_falhou,
            Toast.LENGTH_LONG,
        ).show()
    }

    private fun showPasswordDialog() {
        val d = DialogPerfilPasswordBinding.inflate(layoutInflater)
        dialogBinding = d
        dialog = MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.seguranca_alterar_palavra_passe)
            .setView(d.root)
            .setPositiveButton(R.string.seguranca_pw_guardar, null) // sobrescrito abaixo para não fechar com erro
            .setNegativeButton(R.string.perfil_cancelar, null)
            .setOnDismissListener {
                dialog = null
                dialogBinding = null
                viewModel.passwordDialogClosed()
            }
            .show()
        dialog?.getButton(AlertDialog.BUTTON_POSITIVE)?.setOnClickListener {
            viewModel.changePassword(d.editCurrent.text.toString(), d.editNew.text.toString())
        }
    }

    private fun renderPassword(state: PasswordState) {
        val d = dialogBinding ?: return
        dialog?.getButton(AlertDialog.BUTTON_POSITIVE)?.isEnabled = state != PasswordState.Working
        when (state) {
            PasswordState.Done -> {
                dialog?.dismiss()
                Toast.makeText(requireContext(), R.string.seguranca_pw_alterada, Toast.LENGTH_SHORT).show()
            }
            is PasswordState.Failed -> {
                d.textError.setText(
                    when (state.error) {
                        AuthError.WRONG_CREDENTIALS -> R.string.seguranca_pw_errada
                        AuthError.WEAK_PASSWORD -> R.string.seguranca_pw_fraca
                        else -> R.string.seguranca_indisponivel_agora
                    },
                )
                d.textError.isVisible = true
            }
            else -> d.textError.isVisible = false
        }
    }

    private fun export() {
        viewLifecycleOwner.lifecycleScope.launch {
            val csv = viewModel.exportCsv()
            val send = Intent(Intent.ACTION_SEND)
                .setType("text/plain")
                .putExtra(Intent.EXTRA_SUBJECT, getString(R.string.seguranca_exportar_assunto))
                .putExtra(Intent.EXTRA_TEXT, csv)
            startActivity(Intent.createChooser(send, getString(R.string.seguranca_exportar)))
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        dialog?.setOnDismissListener(null)
        dialog?.dismiss()
        dialog = null
        dialogBinding = null
        _binding = null
    }
}
