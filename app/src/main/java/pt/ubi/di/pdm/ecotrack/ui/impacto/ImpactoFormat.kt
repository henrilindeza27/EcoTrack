package pt.ubi.di.pdm.ecotrack.ui.impacto

import android.content.Context
import pt.ubi.di.pdm.ecotrack.R
import pt.ubi.di.pdm.ecotrack.domain.Period
import pt.ubi.di.pdm.ecotrack.ui.formatNumber
import java.time.format.TextStyle
import java.util.Locale

private val PT = Locale.forLanguageTag("pt-PT")

/** Rótulos sob as barras: S T Q Q S S D, S1..S5 ou o mês abreviado. */
fun chartLabels(context: Context, period: Period, bars: List<ImpactBar>): List<String> = when (period) {
    Period.WEEK -> context.resources.getStringArray(R.array.painel_dias_letras).toList()
    Period.MONTH -> bars.indices.map { context.getString(R.string.impacto_semana_n_curto, it + 1) }
    Period.TOTAL -> bars.map { it.range.from.month.getDisplayName(TextStyle.SHORT, PT) }
}

/** Texto para leitores de ecrã com todos os valores: "segunda-feira: 1,2 kg; terça-feira: 0 kg; ...". */
fun chartDescription(context: Context, title: String, period: Period, bars: List<ImpactBar>, hasData: Boolean): String {
    if (!hasData) return "$title. ${context.getString(R.string.impacto_sem_dados)}"
    val names = bars.mapIndexed { i, b ->
        when (period) {
            Period.WEEK -> b.range.from.dayOfWeek.getDisplayName(TextStyle.FULL, PT)
            Period.MONTH -> context.getString(R.string.impacto_semana_n, i + 1)
            Period.TOTAL -> b.range.from.month.getDisplayName(TextStyle.FULL, PT)
        }
    }
    return title + ". " + bars.indices.joinToString("; ") {
        context.getString(R.string.impacto_chart_item, names[it], formatNumber(bars[it].co2Kg))
    }
}
