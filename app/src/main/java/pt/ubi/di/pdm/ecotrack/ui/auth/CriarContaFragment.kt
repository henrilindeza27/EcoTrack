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
import com.google.android.material.color.MaterialColors
import kotlinx.coroutines.launch
import pt.ubi.di.pdm.ecotrack.R
import pt.ubi.di.pdm.ecotrack.appContainer
import pt.ubi.di.pdm.ecotrack.databinding.FragmentCriarContaBinding

class CriarContaFragment : Fragment() {
    private var _binding: FragmentCriarContaBinding? = null
    private val binding get() = _binding!!

    private val viewModel: CriarContaViewModel by viewModels {
        viewModelFactory { initializer { CriarContaViewModel(appContainer.authRepository) } }
    }

    private var navigated = false

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        _binding = FragmentCriarContaBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        binding.toolbar.setNavigationOnClickListener { findNavController().navigateUp() }
        binding.editNome.doAfterTextChanged { viewModel.setName(it?.toString().orEmpty()) }
        binding.editEmail.doAfterTextChanged { viewModel.setEmail(it?.toString().orEmpty()) }
        binding.editPalavraPasse.doAfterTextChanged { viewModel.setPassword(it?.toString().orEmpty()) }
        binding.editNome.setOnFocusChangeListener { _, focused -> if (!focused) viewModel.touchName() }
        binding.editEmail.setOnFocusChangeListener { _, focused -> if (!focused) viewModel.touchEmail() }
        binding.editPalavraPasse.setOnFocusChangeListener { _, focused -> if (!focused) viewModel.touchPassword() }
        binding.checkPolitica.setOnCheckedChangeListener { _, checked -> viewModel.setAccepted(checked) }
        binding.editPalavraPasse.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_DONE) viewModel.submit()
            actionId == EditorInfo.IME_ACTION_DONE
        }
        binding.buttonCriarConta.setOnClickListener { viewModel.submit() }

        viewLifecycleOwner.lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) { viewModel.state.collect(::render) }
        }
    }

    private fun render(state: CriarContaUiState) {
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
        if (binding.editNome.text?.toString() != state.name) binding.editNome.setText(state.name)
        if (binding.editEmail.text?.toString() != state.email) binding.editEmail.setText(state.email)
        if (binding.editPalavraPasse.text?.toString() != state.password) binding.editPalavraPasse.setText(state.password)
        if (binding.checkPolitica.isChecked != state.accepted) binding.checkPolitica.isChecked = state.accepted

        binding.inputNome.error = if (state.nameError) getString(R.string.auth_erro_nome) else null
        binding.inputEmail.error = when (state.emailError) {
            EmailError.INVALID -> getString(R.string.auth_erro_email)
            EmailError.TAKEN -> getString(R.string.auth_erro_email_existe)
            null -> null
        }
        binding.inputPalavraPasse.error =
            if (state.passwordError) getString(R.string.auth_erro_palavra_passe) else null

        binding.textErro.isVisible = state.unavailable
        if (state.unavailable) {
            binding.textErro.setText(R.string.auth_erro_servidor)
            binding.textErro.setTextColor(MaterialColors.getColor(binding.textErro, androidx.appcompat.R.attr.colorError))
        }
        binding.progress.isVisible = state.loading
        binding.buttonCriarConta.isEnabled = state.canSubmit
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }
}
