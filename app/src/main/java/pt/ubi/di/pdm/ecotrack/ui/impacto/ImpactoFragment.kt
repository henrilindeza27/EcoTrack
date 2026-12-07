package pt.ubi.di.pdm.ecotrack.ui.impacto

import pt.ubi.di.pdm.ecotrack.ui.co2Equivalent
import pt.ubi.di.pdm.ecotrack.ui.waterEquivalent
import pt.ubi.di.pdm.ecotrack.ui.showEquivalent
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.navigation.fragment.findNavController
import kotlinx.coroutines.launch
import pt.ubi.di.pdm.ecotrack.R
import pt.ubi.di.pdm.ecotrack.appContainer
import pt.ubi.di.pdm.ecotrack.databinding.FragmentImpactoBinding
import pt.ubi.di.pdm.ecotrack.domain.Period
import pt.ubi.di.pdm.ecotrack.ui.formatNumber
import pt.ubi.di.pdm.ecotrack.ui.inicio.signedPercent

class ImpactoFragment : Fragment() {
    private var _binding: FragmentImpactoBinding? = null
    private val binding get() = _binding!!

    private val viewModel: ImpactoViewModel by viewModels {
        viewModelFactory { initializer { ImpactoViewModel(appContainer.actionRepository) } }
    }

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        _binding = FragmentImpactoBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        val periods = mapOf(
            R.id.button_semana to Period.WEEK, R.id.button_mes to Period.MONTH, R.id.button_total to Period.TOTAL,
        )
        binding.togglePeriodo.addOnButtonCheckedListener { _, id, checked ->
            if (checked) periods[id]?.let(viewModel::select)
        }
        binding.rowDescobrir.setOnClickListener { findNavController().navigate(R.id.descobrirFragment) }
        binding.rowHistorico.setOnClickListener { findNavController().navigate(R.id.historicoFragment) }
        viewLifecycleOwner.lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) { viewModel.state.collect { render(it, periods) } }
        }
    }

    private fun render(s: ImpactoUiState, periods: Map<Int, Period>) {
        val ctx = requireContext()
        val buttonId = periods.entries.first { it.value == s.period }.key
        if (binding.togglePeriodo.checkedButtonId != buttonId) binding.togglePeriodo.check(buttonId)

        binding.textDestTitulo.setText(
            when (s.period) {
                Period.WEEK -> R.string.impacto_dest_semana
                Period.MONTH -> R.string.impacto_dest_mes
                Period.TOTAL -> R.string.impacto_dest_total
            },
        )
        binding.textDestValor.text = getString(R.string.painel_kg, formatNumber(s.co2Kg))
        binding.textDestEquiv.showEquivalent(co2Equivalent(requireContext(), s.co2Kg))
        binding.textDestDelta.apply {
            val pct = s.changePercent
            isVisible = pct != null
            if (pct != null) {
                val res = if (s.period == Period.WEEK) R.string.impacto_delta_semana else R.string.impacto_delta_mes
                text = getString(res, signedPercent(pct))
            }
        }

        val title = getString(
            when (s.period) {
                Period.WEEK -> R.string.impacto_chart_dia
                Period.MONTH -> R.string.impacto_chart_semana
                Period.TOTAL -> R.string.impacto_chart_mes
            },
        )
        binding.textChartTitulo.text = title
        binding.chart.setData(s.bars.map { it.co2Kg }, chartLabels(ctx, s.period, s.bars), getString(R.string.impacto_sem_dados))
        binding.chart.contentDescription = chartDescription(ctx, title, s.period, s.bars, s.hasBarData)

        binding.textAguaValor.text = getString(R.string.painel_litros, formatNumber(s.waterL))
        binding.textAguaEquiv.showEquivalent(waterEquivalent(requireContext(), s.waterL))
        binding.textVegValor.text = s.vegMeals.toString()
        binding.textVegEquiv.text = getString(R.string.impacto_veg_co2, formatNumber(s.vegCo2Kg))
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }
}
