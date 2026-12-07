package pt.ubi.di.pdm.ecotrack.ui.inicio

import pt.ubi.di.pdm.ecotrack.ui.co2Equivalent
import pt.ubi.di.pdm.ecotrack.ui.waterEquivalent
import pt.ubi.di.pdm.ecotrack.ui.showEquivalent
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.activity.addCallback
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.navigation.fragment.findNavController
import androidx.navigation.navOptions
import kotlinx.coroutines.launch
import pt.ubi.di.pdm.ecotrack.R
import pt.ubi.di.pdm.ecotrack.appContainer
import pt.ubi.di.pdm.ecotrack.databinding.FragmentAcaoRegistadaBinding
import pt.ubi.di.pdm.ecotrack.domain.SyncState
import pt.ubi.di.pdm.ecotrack.ui.ARG_ACTION_ID
import pt.ubi.di.pdm.ecotrack.ui.conquistas.medalName
import pt.ubi.di.pdm.ecotrack.ui.formatNumber

class AcaoRegistadaFragment : Fragment() {
    private var _binding: FragmentAcaoRegistadaBinding? = null
    private val binding get() = _binding!!

    private val viewModel: AcaoRegistadaViewModel by viewModels {
        viewModelFactory {
            val id = requireArguments().getString(ARG_ACTION_ID).orEmpty()
            initializer { AcaoRegistadaViewModel(appContainer.actionRepository, id) }
        }
    }

    private var leaving = false

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        _binding = FragmentAcaoRegistadaBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        binding.buttonInicio.setOnClickListener { goHome() }
        requireActivity().onBackPressedDispatcher.addCallback(viewLifecycleOwner) { goHome() }
        binding.buttonImpacto.setOnClickListener {
            leaving = true
            findNavController().navigate(
                R.id.impactoFragment, null,
                navOptions { popUpTo(R.id.acaoRegistadaFragment) { inclusive = true } },
            )
        }
        viewLifecycleOwner.lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) { viewModel.state.collect { render(it) } }
        }
    }

    /** Sai deste ecrã para o Início, sem deixar este ecrã na pilha. */
    private fun goHome() {
        if (leaving) return
        leaving = true
        val nav = findNavController()
        if (!nav.popBackStack(R.id.inicioFragment, false)) {
            nav.navigate(R.id.inicioFragment, null, navOptions { popUpTo(R.id.acaoRegistadaFragment) { inclusive = true } })
        }
    }

    private fun render(state: AcaoRegistadaUiState) {
        when (state) {
            AcaoRegistadaUiState.Loading -> Unit
            AcaoRegistadaUiState.NotFound -> goHome()
            is AcaoRegistadaUiState.Ready -> bind(state)
        }
    }

    private fun bind(s: AcaoRegistadaUiState.Ready) {
        binding.textXp.text = getString(R.string.acao_xp, s.xp)
        if (s.co2Kg > 0 || s.waterL <= 0) {
            binding.textImpacto.text = getString(R.string.acao_co2, formatNumber(s.co2Kg))
            binding.textEquiv.showEquivalent(co2Equivalent(requireContext(), s.co2Kg))
        } else {
            binding.textImpacto.text = getString(R.string.acao_agua, formatNumber(s.waterL))
            binding.textEquiv.showEquivalent(waterEquivalent(requireContext(), s.waterL))
        }
        binding.textSync.setText(
            when (s.syncState) {
                SyncState.PENDING -> R.string.acao_sync_pendente
                SyncState.SYNCED -> R.string.acao_sync_sincronizada
                SyncState.NEEDS_ATTENTION -> R.string.sync_attention
            },
        )
        binding.textStreak.text =
            if (s.streak == 1) getString(R.string.acao_streak_um) else getString(R.string.acao_streak_varios, s.streak)
        binding.textRecorde.isVisible = s.newRecord
        binding.cardConquista.isVisible = s.unlockedMedal != null
        s.unlockedMedal?.let { binding.textConquista.text = medalName(requireContext(), it) }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }
}
