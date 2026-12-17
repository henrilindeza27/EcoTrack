package pt.ubi.di.pdm.ecotrack.ui.registar

import pt.ubi.di.pdm.ecotrack.ui.co2Equivalent
import pt.ubi.di.pdm.ecotrack.ui.waterEquivalent
import pt.ubi.di.pdm.ecotrack.ui.showEquivalent
import android.animation.ValueAnimator
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.animation.DecelerateInterpolator
import android.view.animation.OvershootInterpolator
import androidx.core.animation.doOnEnd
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
import com.google.android.material.chip.Chip
import com.google.android.material.color.MaterialColors
import com.google.android.material.R as MR
import kotlinx.coroutines.launch
import pt.ubi.di.pdm.ecotrack.R
import pt.ubi.di.pdm.ecotrack.appContainer
import pt.ubi.di.pdm.ecotrack.databinding.FragmentRegistarBinding
import pt.ubi.di.pdm.ecotrack.databinding.ItemRegistarCategoriaBinding
import pt.ubi.di.pdm.ecotrack.databinding.ItemRegistarTipoBinding
import pt.ubi.di.pdm.ecotrack.domain.ActionType
import pt.ubi.di.pdm.ecotrack.domain.Category
import pt.ubi.di.pdm.ecotrack.domain.QuantityUnit
import pt.ubi.di.pdm.ecotrack.ui.ARG_ACTION_ID
import pt.ubi.di.pdm.ecotrack.ui.formatNumber
import pt.ubi.di.pdm.ecotrack.ui.iconRes
import pt.ubi.di.pdm.ecotrack.ui.labelRes
import java.text.NumberFormat
import java.util.Locale

class RegistarFragment : Fragment() {
    private var _binding: FragmentRegistarBinding? = null
    private val binding get() = _binding!!

    private val viewModel: RegistarViewModel by viewModels {
        viewModelFactory {
            initializer { RegistarViewModel(appContainer.actionRepository, arguments?.getString(ARG_ACTION_ID)) }
        }
    }

    private var renderedTypes: List<ActionType>? = null
    private var renderedUnit: QuantityUnit? = null
    private var renderedCategory: Category? = null
    private var shownImpact: Double? = null
    private var impactAnimator: ValueAnimator? = null
    private var navigatedUp = false
    private val categoryTiles = mutableMapOf<Category, ItemRegistarCategoriaBinding>()
    private val typeCards = mutableMapOf<ActionType, ItemRegistarTipoBinding>()

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        _binding = FragmentRegistarBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        binding.toolbar.setNavigationOnClickListener { findNavController().navigateUp() }
        Category.entries.forEach { category ->
            val tile = ItemRegistarCategoriaBinding.inflate(layoutInflater, binding.categorias, true)
            tile.icone.setImageResource(category.iconRes())
            tile.nome.setText(category.labelRes())
            tile.root.setOnClickListener { viewModel.setCategory(category) }
            categoryTiles[category] = tile
        }
        binding.editQuantidade.doAfterTextChanged { viewModel.setQuantity(it?.toString().orEmpty()) }
        binding.buttonMenos.setOnClickListener { viewModel.step(-1) }
        binding.buttonMais.setOnClickListener { viewModel.step(1) }
        binding.buttonGuardar.setOnClickListener { viewModel.save() }
        binding.cardSensores.setOnClickListener { findNavController().navigate(R.id.sensoresFragment) }

        viewLifecycleOwner.lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) { viewModel.state.collect(::render) }
        }
    }

    private fun render(state: RegistarUiState) {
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

        if (renderedCategory != state.category) {
            renderedCategory = state.category
            categoryTiles.forEach { (category, tile) -> styleCategory(tile, category, category == state.category) }
        }
        if (renderedTypes != state.types) {
            renderedTypes = state.types
            rebuildTypeCards(state.types)
        }
        typeCards.forEach { (type, card) -> styleType(card, type == state.type) }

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
        if (renderedUnit != state.unit) {
            renderedUnit = state.unit
            rebuildSuggestions(state.unit)
        }

        val impact = state.impact
        binding.cardImpacto.isInvisible = impact == null
        if (impact != null) {
            binding.iconeImpacto.setImageResource(if (impact.isWater) R.drawable.descobrir_ic_agua else R.drawable.descobrir_ic_folha)
            binding.textImpactoEquiv.showEquivalent(
                if (impact.isWater) waterEquivalent(requireContext(), impact.amount) else co2Equivalent(requireContext(), impact.amount),
            )
            showImpact(impact.amount, impact.isWater)
        }
        binding.buttonGuardar.isEnabled = state.canSave
        binding.cardSensores.visibility =
            if (!state.isEdit && state.type == ActionType.CAMINHAR) View.VISIBLE else View.GONE
    }

    private fun color(attr: Int) = MaterialColors.getColor(binding.root, attr)

    /** Selecionado: círculo cheio na cor principal e nome a negrito, com um pequeno salto. */
    private fun styleCategory(tile: ItemRegistarCategoriaBinding, category: Category, selected: Boolean) {
        tile.icone.backgroundTintList = ColorStateList.valueOf(
            color(if (selected) androidx.appcompat.R.attr.colorPrimary else MR.attr.colorPrimaryContainer),
        )
        tile.icone.imageTintList = ColorStateList.valueOf(
            color(if (selected) MR.attr.colorOnPrimary else MR.attr.colorOnPrimaryContainer),
        )
        tile.nome.setTextColor(color(if (selected) androidx.appcompat.R.attr.colorPrimary else MR.attr.colorOnSurfaceVariant))
        tile.nome.setTypeface(null, if (selected) Typeface.BOLD else Typeface.NORMAL)
        tile.root.isSelected = selected
        tile.root.contentDescription = getString(R.string.registar_categoria_desc, getString(category.labelRes())) +
            if (selected) ", " + getString(R.string.registar_selecionado) else ""
        if (selected) {
            tile.icone.scaleX = 0.85f
            tile.icone.scaleY = 0.85f
            tile.icone.animate().scaleX(1f).scaleY(1f).setDuration(300).setInterpolator(OvershootInterpolator()).start()
        }
    }

    private fun rebuildTypeCards(types: List<ActionType>) {
        binding.listaTipos.removeAllViews()
        typeCards.clear()
        types.forEachIndexed { i, type ->
            val card = ItemRegistarTipoBinding.inflate(layoutInflater, binding.listaTipos, true)
            card.icone.setImageResource(type.iconRes())
            card.nome.setText(type.labelRes())
            card.fator.text = factorText(type)
            card.root.setOnClickListener { viewModel.setType(type) }
            typeCards[type] = card
            card.root.alpha = 0f
            card.root.translationY = 16 * resources.displayMetrics.density
            card.root.animate().alpha(1f).translationY(0f).setStartDelay(i * 50L).setDuration(250)
                .setInterpolator(DecelerateInterpolator()).start()
        }
    }

    /** "0,24 kg CO2 por km", "45 L de água por vez": ajuda a escolher antes de escrever o valor. */
    private fun factorText(type: ActionType): String =
        if (type.waterPerUnit > 0) getString(R.string.registar_agua_por_vez, formatNumber(type.waterPerUnit))
        else getString(
            when (type.unit) {
                QuantityUnit.KM -> R.string.registar_por_km
                QuantityUnit.VEZES -> R.string.registar_por_vez
                QuantityUnit.HORAS -> R.string.registar_por_hora
            },
            NumberFormat.getInstance(Locale.forLanguageTag("pt-PT")).apply { maximumFractionDigits = 2 }.format(type.co2PerUnit),
        )

    private fun styleType(card: ItemRegistarTipoBinding, selected: Boolean) {
        // isSelected e não isChecked: um MaterialCardView que não é checkable ignora isChecked.
        if (card.root.isSelected == selected) return
        card.root.isSelected = selected
        card.root.strokeWidth = if (selected) (2 * resources.displayMetrics.density).toInt() else 0
        card.root.setCardBackgroundColor(color(if (selected) MR.attr.colorPrimaryContainer else MR.attr.colorSurfaceContainer))
        card.visto.isInvisible = !selected
        if (selected) {
            card.visto.scaleX = 0f
            card.visto.scaleY = 0f
            card.visto.animate().scaleX(1f).scaleY(1f).setDuration(250).setInterpolator(OvershootInterpolator()).start()
        }
    }

    private fun rebuildSuggestions(unit: QuantityUnit) {
        binding.sugestoes.removeAllViews()
        val unitLabel = getString(unit.labelRes())
        val singular = if (unit == QuantityUnit.VEZES) getString(R.string.unit_vez) else unitLabel
        quickValues(unit).forEach { value ->
            val chip = Chip(requireContext(), null, MR.attr.chipStyle).apply {
                text = getString(R.string.registar_sugestao, formatNumber(value), if (value == 1.0) singular else unitLabel)
                setOnClickListener { viewModel.setQuantity(value) }
            }
            binding.sugestoes.addView(chip)
        }
    }

    /** O valor conta até ao novo e o ícone dá um pequeno pulo, para se ver que o impacto mudou. */
    private fun showImpact(amount: Double, isWater: Boolean) {
        val text = { v: Double ->
            getString(if (isWater) R.string.registar_impacto_agua else R.string.registar_impacto_co2, formatNumber(v))
        }
        val from = shownImpact
        if (from == amount) return
        shownImpact = amount
        impactAnimator?.cancel()
        if (from == null) {
            binding.textImpactoValor.text = text(amount)
            return
        }
        impactAnimator = ValueAnimator.ofFloat(from.toFloat(), amount.toFloat()).apply {
            duration = 350
            interpolator = DecelerateInterpolator()
            addUpdateListener { binding.textImpactoValor.text = text((it.animatedValue as Float).toDouble()) }
            doOnEnd { _binding?.textImpactoValor?.text = text(amount) }
            start()
        }
        binding.iconeImpacto.animate().cancel()
        binding.iconeImpacto.scaleX = 1.15f
        binding.iconeImpacto.scaleY = 1.15f
        binding.iconeImpacto.animate().scaleX(1f).scaleY(1f).setDuration(300).setInterpolator(OvershootInterpolator()).start()
    }

    override fun onDestroyView() {
        super.onDestroyView()
        impactAnimator?.cancel()
        impactAnimator = null
        renderedTypes = null
        renderedUnit = null
        renderedCategory = null
        shownImpact = null
        categoryTiles.clear()
        typeCards.clear()
        _binding = null
    }
}
