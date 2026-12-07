package pt.ubi.di.pdm.ecotrack.ui

import android.content.Context
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import pt.ubi.di.pdm.ecotrack.R
import pt.ubi.di.pdm.ecotrack.domain.ActionType
import pt.ubi.di.pdm.ecotrack.domain.Category
import pt.ubi.di.pdm.ecotrack.domain.Impact
import pt.ubi.di.pdm.ecotrack.domain.QuantityUnit
import java.text.NumberFormat
import java.util.Locale

/** Formatação partilhada por todos os ecrãs que mostram ações. */

const val ARG_ACTION_ID = "actionId"

private val PT = Locale.forLanguageTag("pt-PT")

/** "1,2", "45", "5"; abaixo de 1 com duas casas ("0,05"), para um valor pequeno não aparecer como "0". */
fun formatNumber(value: Double): String =
    NumberFormat.getInstance(PT).apply {
        maximumFractionDigits = if (value != 0.0 && kotlin.math.abs(value) < 1) 2 else 1
    }.format(value)

@StringRes
fun Category.labelRes(): Int = when (this) {
    Category.TRANSPORTE -> R.string.category_transporte
    Category.ALIMENTACAO -> R.string.category_alimentacao
    Category.AGUA -> R.string.category_agua
    Category.RECICLAGEM -> R.string.category_reciclagem
    Category.ENERGIA -> R.string.category_energia
}

/** Rótulo curto da unidade: "km", "vezes", "h". */
@StringRes
fun QuantityUnit.labelRes(): Int = when (this) {
    QuantityUnit.KM -> R.string.unit_km
    QuantityUnit.VEZES -> R.string.unit_vezes
    QuantityUnit.HORAS -> R.string.unit_horas
}

/** Opção em "O que fizeste?": "Caminhar". */
@StringRes
fun ActionType.labelRes(): Int = when (this) {
    ActionType.CAMINHAR -> R.string.action_caminhar
    ActionType.BICICLETA -> R.string.action_bicicleta
    ActionType.TRANSPORTE_PUBLICO -> R.string.action_transporte_publico
    ActionType.BOLEIA_PARTILHADA -> R.string.action_boleia_partilhada
    ActionType.PRATO_VEGETARIANO -> R.string.action_prato_vegetariano
    ActionType.PRATO_VEGANO -> R.string.action_prato_vegano
    ActionType.SOBRAS_APROVEITADAS -> R.string.action_sobras_aproveitadas
    ActionType.DUCHE_CURTO -> R.string.action_duche_curto
    ActionType.TORNEIRA_FECHADA -> R.string.action_torneira_fechada
    ActionType.LOICA_MAQUINA_CHEIA -> R.string.action_loica_maquina_cheia
    ActionType.RECICLAGEM_VIDRO -> R.string.action_reciclagem_vidro
    ActionType.RECICLAGEM_PLASTICO -> R.string.action_reciclagem_plastico
    ActionType.RECICLAGEM_PAPEL -> R.string.action_reciclagem_papel
    ActionType.LUZES_DESLIGADAS -> R.string.action_luzes_desligadas
    ActionType.ROUPA_SECA_AO_AR -> R.string.action_roupa_seca_ao_ar
    ActionType.LAVAGEM_A_30 -> R.string.action_lavagem_a_30
}

@DrawableRes
fun Category.iconRes(): Int = when (this) {
    Category.TRANSPORTE -> R.drawable.descobrir_ic_autocarro
    Category.ALIMENTACAO -> R.drawable.descobrir_ic_refeicao
    Category.AGUA -> R.drawable.descobrir_ic_agua
    Category.RECICLAGEM -> R.drawable.acao_ic_reciclar
    Category.ENERGIA -> R.drawable.descobrir_ic_lampada
}

@DrawableRes
fun ActionType.iconRes(): Int = when (this) {
    ActionType.CAMINHAR -> R.drawable.acao_ic_caminhar
    ActionType.BICICLETA -> R.drawable.acao_ic_bicicleta
    ActionType.TRANSPORTE_PUBLICO -> R.drawable.descobrir_ic_autocarro
    ActionType.BOLEIA_PARTILHADA -> R.drawable.acao_ic_carro
    ActionType.PRATO_VEGETARIANO -> R.drawable.descobrir_ic_folha
    ActionType.PRATO_VEGANO -> R.drawable.descobrir_ic_folha
    ActionType.SOBRAS_APROVEITADAS -> R.drawable.descobrir_ic_refeicao
    ActionType.DUCHE_CURTO -> R.drawable.descobrir_ic_agua
    ActionType.TORNEIRA_FECHADA -> R.drawable.descobrir_ic_agua
    ActionType.LOICA_MAQUINA_CHEIA -> R.drawable.acao_ic_maquina
    ActionType.RECICLAGEM_VIDRO -> R.drawable.acao_ic_reciclar
    ActionType.RECICLAGEM_PLASTICO -> R.drawable.descobrir_ic_garrafa
    ActionType.RECICLAGEM_PAPEL -> R.drawable.acao_ic_papel
    ActionType.LUZES_DESLIGADAS -> R.drawable.descobrir_ic_lampada
    ActionType.ROUPA_SECA_AO_AR -> R.drawable.descobrir_ic_ar
    ActionType.LAVAGEM_A_30 -> R.drawable.acao_ic_maquina
}

/** Título numa lista: "Caminhada 5 km", "Duche de 5 min", "Prato vegetariano ×2". */
fun actionTitle(context: Context, type: ActionType, quantity: Double): String {
    val name = context.getString(if (type == ActionType.CAMINHAR) R.string.action_caminhar_title else type.labelRes())
    return when {
        type.unit == QuantityUnit.VEZES && quantity == 1.0 -> name
        type.unit == QuantityUnit.VEZES -> "$name ×${formatNumber(quantity)}"
        else -> "$name ${formatNumber(quantity)} ${context.getString(type.unit.labelRes())}"
    }
}

/** "≈ 150 dias a carregar o telemóvel" / "≈ menos de 1 dia …"; null sem CO2 (o ecrã esconde a linha). */
fun co2Equivalent(context: Context, co2Kg: Double): String? =
    equivalent(context, co2Kg, Impact.phoneChargeDays(co2Kg), R.plurals.equiv_telemovel, R.string.equiv_telemovel_menos)

/** "≈ 20 dias de água para beber" / "≈ menos de 1 dia …"; null sem água poupada. */
fun waterEquivalent(context: Context, waterL: Double): String? =
    equivalent(context, waterL, Impact.drinkingWaterDays(waterL), R.plurals.equiv_agua, R.string.equiv_agua_menos)

private fun equivalent(context: Context, amount: Double, days: Int, plural: Int, lessThanOne: Int): String? = when {
    amount <= 0 -> null
    days == 0 -> context.getString(lessThanOne)
    else -> context.resources.getQuantityString(plural, days, days)
}

/** Impacto numa lista: "1,2 kg CO2" ou, para ações só de água, "45 L". */
fun impactLabel(context: Context, co2Kg: Double, waterL: Double): String =
    if (waterL > 0 && co2Kg == 0.0) context.getString(R.string.impact_water, formatNumber(waterL))
    else context.getString(R.string.impact_co2, formatNumber(co2Kg))

/** Mostra a equivalência ou deixa o espaço vazio (sem mexer na altura dos cartões) quando é null. */
fun android.widget.TextView.showEquivalent(text: String?) {
    this.text = text
    visibility = if (text == null) android.view.View.INVISIBLE else android.view.View.VISIBLE
}
