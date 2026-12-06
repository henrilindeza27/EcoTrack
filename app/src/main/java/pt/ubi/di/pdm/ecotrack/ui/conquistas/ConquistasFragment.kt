package pt.ubi.di.pdm.ecotrack.ui.conquistas

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.navigation.fragment.findNavController
import androidx.recyclerview.widget.GridLayoutManager
import com.google.android.material.snackbar.Snackbar
import kotlinx.coroutines.launch
import pt.ubi.di.pdm.ecotrack.R
import pt.ubi.di.pdm.ecotrack.appContainer
import pt.ubi.di.pdm.ecotrack.databinding.FragmentConquistasBinding
import pt.ubi.di.pdm.ecotrack.ui.inicio.bind

class ConquistasFragment : Fragment() {
    private var _binding: FragmentConquistasBinding? = null
    private val binding get() = _binding!!

    private val viewModel: ConquistasViewModel by viewModels {
        viewModelFactory { initializer { ConquistasViewModel(appContainer.actionRepository) } }
    }

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        _binding = FragmentConquistasBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        val adapter = MedalAdapter { m ->
            Snackbar.make(binding.root, medalHow(requireContext(), m.medal), Snackbar.LENGTH_SHORT).show()
        }
        binding.medals.layoutManager = GridLayoutManager(requireContext(), 3)
        binding.medals.adapter = adapter
        binding.rowRanking.setOnClickListener { findNavController().navigate(R.id.comunidadeFragment) }
        viewLifecycleOwner.lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.state.collect { s ->
                    binding.cardNivel.bind(s.level, s.xpInLevel)
                    binding.textStreak.text = if (s.streak == 1) {
                        getString(R.string.conquistas_streak_um)
                    } else {
                        getString(R.string.conquistas_streak_varios, s.streak)
                    }
                    binding.textMelhor.text = getString(R.string.conquistas_melhor, s.bestStreak)
                    adapter.submitList(s.medals)
                }
            }
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        binding.medals.adapter = null
        _binding = null
    }
}
