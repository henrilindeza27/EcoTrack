package pt.ubi.di.pdm.ecotrack.ui.auth

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import androidx.core.view.isVisible
import androidx.core.widget.doAfterTextChanged
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.navigation.fragment.findNavController
import androidx.navigation.navOptions
import com.google.android.material.snackbar.Snackbar
import kotlinx.coroutines.launch
import pt.ubi.di.pdm.ecotrack.R
import pt.ubi.di.pdm.ecotrack.appContainer
import pt.ubi.di.pdm.ecotrack.databinding.FragmentEntrarBinding

class EntrarFragment : Fragment() {
    private var _binding: FragmentEntrarBinding? = null
    private val binding get() = _binding!!

    private val viewModel: EntrarViewModel by viewModels {
        viewModelFactory { initializer { EntrarViewModel(appContainer.authRepository, appContainer.cloudEnabled) } }
    }

    private var navigated = false

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        _binding = FragmentEntrarBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        binding.toolbar.setNavigationOnClickListener { findNavController().navigateUp() }
        binding.editEmail.doAfterTextChanged { viewModel.setEmail(it?.toString().orEmpty()) }
        binding.editPalavraPasse.doAfterTextChanged { viewModel.setPassword(it?.toString().orEmpty()) }
        binding.editPalavraPasse.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_DONE) viewModel.submit()
            actionId == EditorInfo.IME_ACTION_DONE
        }
        binding.buttonEntrar.setOnClickListener { viewModel.submit() }
        binding.buttonEsqueci.setOnClickListener { viewModel.resetPassword() }
        binding.buttonCriarConta.setOnClickListener { findNavController().navigate(R.id.criarContaFragment) }

        viewLifecycleOwner.lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) { viewModel.state.collect(::render) }
        }
    }

    private fun render(state: EntrarUiState) {
        if (state.done) {
            if (!navigated) {
                navigated = true
                findNavController().navigate(
                    R.id.inicioFragment, null, navOptions { popUpTo(R.id.nav_graph) { inclusive = true } },
                )
            }
            return
        }
        // Só mexe no texto se mudou, para não saltar o cursor enquanto o utilizador escreve.
        if (binding.editEmail.text?.toString() != state.email) binding.editEmail.setText(state.email)
        if (binding.editPalavraPasse.text?.toString() != state.password) binding.editPalavraPasse.setText(state.password)

        binding.textErro.isVisible = state.error != null
        binding.textErro.text = state.error?.let {
            getString(
                if (it == EntrarError.UNAVAILABLE) R.string.auth_erro_servidor else R.string.auth_erro_credenciais,
            )
        }
        binding.textErro.setTextColor(
            com.google.android.material.color.MaterialColors.getColor(
                binding.textErro, androidx.appcompat.R.attr.colorError,
            ),
        )
        binding.buttonEsqueci.isEnabled = !state.resetting
        state.reset?.let {
            Snackbar.make(
                binding.root,
                when (it) {
                    ResetMessage.EMAIL_FIRST -> R.string.auth_esqueci_email_primeiro
                    ResetMessage.SENT -> R.string.auth_esqueci_enviado
                    ResetMessage.DEMO -> R.string.auth_esqueci_demo
                    ResetMessage.SERVER -> R.string.auth_erro_servidor
                },
                Snackbar.LENGTH_LONG,
            ).show()
            viewModel.resetShown()
        }
        binding.progress.isVisible = state.loading
        binding.buttonEntrar.isEnabled = state.canSubmit
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }
}
