package pt.ubi.di.pdm.ecotrack.ui.auth

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.fragment.app.Fragment
import androidx.navigation.fragment.findNavController
import pt.ubi.di.pdm.ecotrack.R
import pt.ubi.di.pdm.ecotrack.databinding.FragmentBoasVindasBinding

class BoasVindasFragment : Fragment() {
    private var _binding: FragmentBoasVindasBinding? = null
    private val binding get() = _binding!!

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        _binding = FragmentBoasVindasBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        binding.buttonComecar.setOnClickListener { findNavController().navigate(R.id.criarContaFragment) }
        binding.buttonJaTenhoConta.setOnClickListener { findNavController().navigate(R.id.entrarFragment) }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }
}
