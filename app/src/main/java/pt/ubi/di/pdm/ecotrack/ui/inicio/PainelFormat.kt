package pt.ubi.di.pdm.ecotrack.ui.inicio

import android.content.Context
import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.annotation.StringRes
import pt.ubi.di.pdm.ecotrack.R
import pt.ubi.di.pdm.ecotrack.databinding.ItemInicioAcaoBinding
import pt.ubi.di.pdm.ecotrack.databinding.ItemInicioNivelBinding
import pt.ubi.di.pdm.ecotrack.domain.Impact
import pt.ubi.di.pdm.ecotrack.ui.actionTitle
import pt.ubi.di.pdm.ecotrack.ui.iconRes
import pt.ubi.di.pdm.ecotrack.ui.historico.RelativeDay
import pt.ubi.di.pdm.ecotrack.ui.historico.dayLabel
import pt.ubi.di.pdm.ecotrack.ui.impactLabel

/** Formatação partilhada por Início, Ação registada e Conquistas. */

@StringRes
private fun levelNameRes(level: Int) = when (level) {
    1 -> R.string.nivel_1
    2 -> R.string.nivel_2
    3 -> R.string.nivel_3
    4 -> R.string.nivel_4
    else -> R.string.nivel_5
}

fun levelName(context: Context, level: Int): String = context.getString(levelNameRes(level))

/** "1 dia seguido" / "7 dias seguidos" (sem plurals: a regra do 0 varia entre pt-PT e pt-BR). */
fun streakText(context: Context, days: Int): String =
    if (days == 1) context.getString(R.string.inicio_streak_um) else context.getString(R.string.inicio_streak_varios, days)

fun relativeLabel(context: Context, time: RelativeTime): String = when (time) {
    is RelativeTime.Minutes -> context.getString(R.string.inicio_tempo_min, time.n)
    is RelativeTime.Hours -> context.getString(R.string.inicio_tempo_h, time.n)
    RelativeTime.Yesterday -> context.getString(R.string.inicio_tempo_ontem)
    is RelativeTime.Date -> dayLabel(context, time.date, RelativeDay.OTHER)
}

/** Cartão "Nível 3 · Eco-Explorador", "340 / 500 XP" e barra (partilhado entre Início e Conquistas). */
fun ItemInicioNivelBinding.bind(level: Int, xpInLevel: Int) {
    val ctx = root.context
    textLevel.text = ctx.getString(R.string.inicio_nivel, level, levelName(ctx, level))
    textXp.text = ctx.getString(R.string.inicio_xp, xpInLevel, Impact.XP_PER_LEVEL)
    progressXp.max = Impact.XP_PER_LEVEL
    progressXp.progress = xpInLevel
}

/** Preenche [container] com uma linha por ação; tocar numa abre o Detalhe. */
fun bindRecent(container: ViewGroup, items: List<RecentAction>, onOpen: (String) -> Unit) {
    val ctx = container.context
    container.removeAllViews()
    val inflater = LayoutInflater.from(ctx)
    items.forEach { a ->
        val row = ItemInicioAcaoBinding.inflate(inflater, container, false)
        row.icon.setImageResource(a.type.iconRes())
        row.textTitle.text = actionTitle(ctx, a.type, a.quantity)
        row.textSubtitle.text = relativeLabel(ctx, a.time)
        row.textImpact.text = impactLabel(ctx, a.co2Kg, a.waterL)
        row.root.setOnClickListener { onOpen(a.id) }
        container.addView(row.root)
    }
}

/** "+18%", "-12%", "0%". */
fun signedPercent(n: Int): String = if (n > 0) "+$n%" else "$n%"
