package pt.ubi.di.pdm.ecotrack.ui.registar

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import pt.ubi.di.pdm.ecotrack.data.ActionDraft
import pt.ubi.di.pdm.ecotrack.data.ActionRepository
import pt.ubi.di.pdm.ecotrack.data.local.ActionEntity
import pt.ubi.di.pdm.ecotrack.domain.ActionType
import pt.ubi.di.pdm.ecotrack.domain.Category
import pt.ubi.di.pdm.ecotrack.domain.Impact
import pt.ubi.di.pdm.ecotrack.domain.QuantityUnit

enum class QuantityError { NOT_POSITIVE, TOO_HIGH }

/** [amount] é kg de CO2 ou litros (se [isWater]); [days] a equivalência mostrada por baixo. */
data class ImpactPreview(val isWater: Boolean, val amount: Double, val days: Int)

data class RegistarUiState(
    val isEdit: Boolean,
    val loading: Boolean,
    val type: ActionType,
    val quantityText: String,
    val saving: Boolean = false,
    val finished: Boolean = false,
    /** Id da ação acabada de criar (null numa edição): o ecrã seguinte é "Ação registada". */
    val createdId: String? = null,
) {
    val category: Category get() = type.category
    val types: List<ActionType> get() = ActionType.entries.filter { it.category == category }
    val unit: QuantityUnit get() = type.unit

    private val quantity: Double? get() = parseQuantity(quantityText)

    val quantityError: QuantityError?
        get() = when {
            quantity == null || quantity!! <= 0.0 -> QuantityError.NOT_POSITIVE
            quantity!! > Impact.MAX_QUANTITY -> QuantityError.TOO_HIGH
            else -> null
        }

    val impact: ImpactPreview?
        get() {
            val q = quantity?.takeIf { quantityError == null } ?: return null
            val co2 = Impact.co2Kg(type, q)
            val water = Impact.waterL(type, q)
            return if (water > 0 && co2 == 0.0) ImpactPreview(true, water, Impact.drinkingWaterDays(water))
            else ImpactPreview(false, co2, Impact.phoneChargeDays(co2))
        }

    val canSave: Boolean get() = !loading && !saving && quantityError == null
}

/** Aceita vírgula ou ponto decimal. */
internal fun parseQuantity(text: String): Double? =
    text.trim().replace(',', '.').toDoubleOrNull()?.takeIf { it.isFinite() }

/** Atalhos de valor mostrados por baixo do campo, por unidade. */
fun quickValues(unit: QuantityUnit): List<Double> = when (unit) {
    QuantityUnit.KM -> listOf(1.0, 2.0, 5.0, 10.0, 20.0)
    QuantityUnit.VEZES -> listOf(1.0, 2.0, 3.0, 5.0)
    QuantityUnit.HORAS -> listOf(1.0, 2.0, 4.0, 8.0)
}

private fun defaultQuantityText(unit: QuantityUnit) = if (unit == QuantityUnit.KM) "5" else "1"

private fun Double.toInputText(): String =
    (if (this == Math.rint(this)) toLong().toString() else toString()).replace('.', ',')

/** [actionId] != null = modo edição (pré-preenche a partir da base local). */
class RegistarViewModel(
    private val repository: ActionRepository,
    private val actionId: String?,
) : ViewModel() {
    private val _state = MutableStateFlow(
        RegistarUiState(
            isEdit = actionId != null,
            loading = actionId != null,
            type = ActionType.CAMINHAR,
            quantityText = defaultQuantityText(ActionType.CAMINHAR.unit),
        ),
    )
    val state: StateFlow<RegistarUiState> = _state.asStateFlow()

    /** A ação a editar: mantém fonte e foto no `update`. */
    private var original: ActionEntity? = null

    init {
        if (actionId != null) {
            viewModelScope.launch {
                val action = repository.observeAction(actionId).first()
                if (action == null) {
                    _state.update { it.copy(loading = false, finished = true) }
                } else {
                    original = action
                    _state.update {
                        it.copy(loading = false, type = action.type, quantityText = action.quantity.toInputText())
                    }
                }
            }
        }
    }

    fun setCategory(category: Category) {
        if (category == _state.value.category) return
        setType(ActionType.entries.first { it.category == category })
    }

    fun setType(type: ActionType) = _state.update {
        // Unidade nova -> valor por omissão da unidade nova; mesma unidade -> mantém o que foi escrito.
        val text = if (type.unit != it.type.unit) defaultQuantityText(type.unit) else it.quantityText
        it.copy(type = type, quantityText = text)
    }

    fun setQuantity(text: String) = _state.update { it.copy(quantityText = text) }

    /** Botões − / +: soma [delta] ao valor atual (vazio ou inválido conta como 0), entre 0 e o máximo. */
    fun step(delta: Int) = _state.update {
        val next = ((parseQuantity(it.quantityText) ?: 0.0) + delta).coerceIn(0.0, Impact.MAX_QUANTITY)
        it.copy(quantityText = (Math.round(next * 10) / 10.0).toInputText())
    }

    fun setQuantity(value: Double) = setQuantity(value.toInputText())

    fun save() {
        val s = _state.value
        if (!s.canSave) return
        val quantity = parseQuantity(s.quantityText) ?: return
        _state.update { it.copy(saving = true) }
        viewModelScope.launch {
            try {
                val base = original
                val draft = if (base != null) ActionDraft(s.type, quantity, base.source, base.photoUri)
                else ActionDraft(s.type, quantity)
                val created = if (actionId == null) repository.create(draft) else {
                    repository.update(actionId, draft)
                    null
                }
                _state.update { it.copy(finished = true, createdId = created) }
            } finally {
                _state.update { it.copy(saving = false) }
            }
        }
    }
}
