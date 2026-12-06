package pt.ubi.di.pdm.ecotrack.ui.registar

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.RadioGroup
import androidx.core.view.isInvisible
import androidx.core.widget.doAfterTextChanged
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.navigation.fragment.findNavController
import com.google.android.material.radiobutton.MaterialRadioButton
import kotlinx.coroutines.launch
import pt.ubi.di.pdm.ecotrack.R
import pt.ubi.di.pdm.ecotrack.appContainer
import pt.ubi.di.pdm.ecotrack.databinding.FragmentRegistarBinding
import pt.ubi.di.pdm.ecotrack.domain.ActionType
import pt.ubi.di.pdm.ecotrack.domain.Category
import pt.ubi.di.pdm.ecotrack.domain.QuantityUnit
import pt.ubi.di.pdm.ecotrack.ui.ARG_ACTION_ID
import pt.ubi.di.pdm.ecotrack.ui.formatNumber
import pt.ubi.di.pdm.ecotrack.ui.labelRes

class RegistarFragment : Fragment() {
    private var _binding: FragmentRegistarBinding? = null
    private val binding get() = _binding!!

    private val viewModel: RegistarViewModel by viewModels {
        viewModelFactory {
            initializer { RegistarViewModel(appContainer.actionRepository, arguments?.getString(ARG_ACTION_ID)) }
        }
    }

    private var renderedTypes: List<ActionType>? = null
    private var rebuilding = false
    private var navigatedUp = false

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        _binding = FragmentRegistarBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        val categoryChips = mapOf(
            binding.chipTransporte.id to Category.TRANSPORTE,
            binding.chipAlimentacao.id to Category.ALIMENTACAO,
            binding.chipAgua.id to Category.AGUA,
            binding.chipReciclagem.id to Category.RECICLAGEM,
            binding.chipEnergia.id to Category.ENERGIA,
        )
        binding.toolbar.setNavigationOnClickListener { findNavController().navigateUp() }
        binding.chipGroupCategoria.setOnCheckedStateChangeListener { _, ids ->
            categoryChips[ids.firstOrNull()]?.let(viewModel::setCategory)
        }
        binding.radioTipos.setOnCheckedChangeListener { group, id ->
            if (!rebuilding) (group.findViewById<View>(id)?.tag as? ActionType)?.let(viewModel::setType)
        }
        binding.editQuantidade.doAfterTextChanged { viewModel.setQuantity(it?.toString().orEmpty()) }
        binding.buttonGuardar.setOnClickListener { viewModel.save() }
        binding.cardSensores.setOnClickListener { findNavController().navigate(R.id.sensoresFragment) }

        viewLifecycleOwner.lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.state.collect { render(it, categoryChips) }
            }
        }
    }

    private fun render(state: RegistarUiState, categoryChips: Map<Int, Category>) {
        if (state.finished) {
            if (!navigatedUp) {
                navigatedUp = true
                val created = state.createdId
                if (created == null) findNavController().navigateUp()
                else findNavController().navigate(
                    R.id.acaoRegistadaFragment,
                    androidx.core.os.bundleOf(ARG_ACTION_ID to created),
                    // "Voltar" a partir da recompensa não deve reabrir o formulário já guardado.
                    androidx.navigation.navOptions { popUpTo(R.id.registarFragment) { inclusive = true } },
                )
            }
            return
        }
        binding.toolbar.setTitle(if (state.isEdit) R.string.registar_title_edit else R.string.registar_title)

        val chipId = categoryChips.entries.first { it.value == state.category }.key
        if (binding.chipGroupCategoria.checkedChipId != chipId) binding.chipGroupCategoria.check(chipId)

        if (renderedTypes != state.types) {
            renderedTypes = state.types
            rebuildTypeOptions(state.types)
        }
        val checkedId = binding.radioTipos.children().firstOrNull { it.tag == state.type }?.id
        if (checkedId != null && binding.radioTipos.checkedRadioButtonId != checkedId) {
            rebuilding = true
            binding.radioTipos.check(checkedId)
            rebuilding = false
        }

        // Só mexe no texto se mudou, para não saltar o cursor enquanto o utilizador escreve.
        if (binding.editQuantidade.text?.toString() != state.quantityText) {
            binding.editQuantidade.setText(state.quantityText)
            binding.editQuantidade.setSelection(state.quantityText.length)
        }
        binding.inputQuantidade.hint = getString(
            when (state.unit) {
                QuantityUnit.KM -> R.string.registar_label_distancia
                QuantityUnit.VEZES -> R.string.registar_label_quantidade
                QuantityUnit.HORAS -> R.string.registar_label_horas
            },
        )
        binding.inputQuantidade.suffixText = getString(state.unit.labelRes())
        binding.inputQuantidade.error = state.quantityError?.let {
            getString(if (it == QuantityError.TOO_HIGH) R.string.registar_erro_alto else R.string.registar_erro_zero)
        }

        val impact = state.impact
        binding.cardImpacto.isInvisible = impact == null
        if (impact != null) {
            val amount = formatNumber(impact.amount)
            binding.textImpactoValor.text = getString(
                if (impact.isWater) R.string.registar_impacto_agua else R.string.registar_impacto_co2, amount,
            )
            binding.textImpactoEquiv.text = getString(
                if (impact.isWater) R.string.registar_impacto_agua_equiv else R.string.registar_impacto_co2_equiv,
                impact.days,
            )
        }
        binding.buttonGuardar.isEnabled = state.canSave
        binding.cardSensores.visibility =
            if (!state.isEdit && state.type == ActionType.CAMINHAR) View.VISIBLE else View.GONE
    }

    private fun rebuildTypeOptions(types: List<ActionType>) {
        val density = resources.displayMetrics.density
        val pad = (16 * density).toInt()
        rebuilding = true
        binding.radioTipos.removeAllViews()
        types.forEach { type ->
            val option = MaterialRadioButton(requireContext()).apply {
                id = View.generateViewId()
                tag = type
                isSaveEnabled = false
                setText(type.labelRes())
                setBackgroundResource(R.drawable.bg_option_card)
                minHeight = (56 * density).toInt()
                setPadding(pad, 0, pad, 0)
            }
            binding.radioTipos.addView(
                option,
                RadioGroup.LayoutParams(RadioGroup.LayoutParams.MATCH_PARENT, RadioGroup.LayoutParams.WRAP_CONTENT)
                    .apply { bottomMargin = (8 * density).toInt() },
            )
        }
        rebuilding = false
    }

    private fun RadioGroup.children(): List<View> = (0 until childCount).map { getChildAt(it) }

    override fun onDestroyView() {
        super.onDestroyView()
        renderedTypes = null
        _binding = null
    }
}
