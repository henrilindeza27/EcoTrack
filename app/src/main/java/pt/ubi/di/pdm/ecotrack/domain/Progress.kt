package pt.ubi.di.pdm.ecotrack.domain

import pt.ubi.di.pdm.ecotrack.data.local.ActionEntity
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.TemporalAdjusters
import kotlin.math.roundToInt

/**
 * Regras de progresso (streak, nível, medalhas, totais). O Figma não as define: são decisões
 * PROVISÓRIAS e vivem todas neste ficheiro, para serem fáceis de mudar. Funções puras sobre as ações,
 * a data de hoje e o fuso, para os testes serem determinísticos.
 */

enum class Medal { PRIMEIRO_PASSO, SETE_DIAS, AGUA_AMIGA, VEGETARIANO, PE_LEVE, TRINTA_DIAS, RECICLADOR, BIKE_HERO, ECO_HEROI }

enum class Period { WEEK, MONTH, TOTAL }

/** Intervalo de datas [from, toExclusive). */
data class DateRange(val from: LocalDate, val toExclusive: LocalDate) {
    operator fun contains(d: LocalDate) = d >= from && d < toExclusive
}

data class Totals(val co2Kg: Double, val waterL: Double, val vegMeals: Int, val vegCo2Kg: Double)

object Progress {
    const val LEVEL_HERO = 5
    const val MEDAL_STREAK_WEEK = 7
    const val MEDAL_STREAK_MONTH = 30
    const val MEDAL_WATER_ACTIONS = 5
    const val MEDAL_VEG_MEALS = 3
    const val MEDAL_WALK_KM = 50.0
    const val MEDAL_RECYCLE_ACTIONS = 10
    const val MEDAL_BIKE_KM = 100.0
    const val BAR_MONTHS = 6
    const val BAR_WEEK_DAYS = 7

    fun live(actions: List<ActionEntity>) = actions.filter { !it.deleted }

    fun totalXp(actions: List<ActionEntity>) = live(actions).sumOf { it.xp }
    fun level(actions: List<ActionEntity>) = Impact.level(totalXp(actions))
    fun xpInLevel(actions: List<ActionEntity>) = Impact.xpInLevel(totalXp(actions))

    fun dateOf(action: ActionEntity, zone: ZoneId): LocalDate =
        Instant.ofEpochMilli(action.occurredAt).atZone(zone).toLocalDate()

    private fun activeDays(actions: List<ActionEntity>, zone: ZoneId) = live(actions).map { dateOf(it, zone) }.toSet()

    /** Dias seguidos com ação a terminar hoje, ou ontem se hoje ainda não há ação. */
    fun currentStreak(actions: List<ActionEntity>, today: LocalDate, zone: ZoneId): Int {
        val days = activeDays(actions, zone)
        var day = if (today in days) today else today.minusDays(1)
        var n = 0
        while (day in days) {
            n++
            day = day.minusDays(1)
        }
        return n
    }

    fun bestStreak(actions: List<ActionEntity>, zone: ZoneId): Int {
        var best = 0
        var run = 0
        var prev: LocalDate? = null
        for (d in activeDays(actions, zone).sorted()) {
            run = if (prev != null && prev.plusDays(1) == d) run + 1 else 1
            best = maxOf(best, run)
            prev = d
        }
        return best
    }

    fun weekStart(today: LocalDate): LocalDate = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))

    /** Segunda a domingo da semana de [today]: true nos dias com ação. */
    fun weekDays(actions: List<ActionEntity>, today: LocalDate, zone: ZoneId): List<Boolean> {
        val days = activeDays(actions, zone)
        val start = weekStart(today)
        return List(7) { start.plusDays(it.toLong()) in days }
    }

    private fun inRange(a: ActionEntity, range: DateRange?, zone: ZoneId) = range == null || dateOf(a, zone) in range

    /** [range] null = desde sempre. */
    fun totals(actions: List<ActionEntity>, range: DateRange?, zone: ZoneId): Totals {
        val sel = live(actions).filter { inRange(it, range, zone) }
        val veg = sel.filter { it.type in VEG_MEALS }
        return Totals(
            co2Kg = sel.sumOf { it.co2Kg },
            waterL = sel.sumOf { it.waterL },
            vegMeals = veg.sumOf { it.quantity }.roundToInt(),
            vegCo2Kg = veg.sumOf { it.co2Kg },
        )
    }

    /** CO2 de cada dia de [range], por ordem. */
    fun co2PerDay(actions: List<ActionEntity>, range: DateRange, zone: ZoneId): List<Double> {
        val byDay = live(actions).groupBy { dateOf(it, zone) }
        return generateSequence(range.from) { it.plusDays(1) }.takeWhile { it < range.toExclusive }
            .map { d -> byDay[d].orEmpty().sumOf { it.co2Kg } }.toList()
    }

    fun periodRange(period: Period, today: LocalDate): DateRange? = when (period) {
        Period.WEEK -> weekStart(today).let { DateRange(it, it.plusDays(7)) }
        Period.MONTH -> today.withDayOfMonth(1).let { DateRange(it, it.plusMonths(1)) }
        Period.TOTAL -> null
    }

    fun previousRange(period: Period, today: LocalDate): DateRange? = when (period) {
        Period.WEEK -> weekStart(today).let { DateRange(it.minusDays(7), it) }
        Period.MONTH -> today.withDayOfMonth(1).let { DateRange(it.minusMonths(1), it) }
        Period.TOTAL -> null
    }

    /** Semana: 7 dias. Mês: blocos de 7 dias (dias 1-7, 8-14...). Total: os últimos 6 meses. */
    fun barRanges(period: Period, today: LocalDate): List<DateRange> = when (period) {
        Period.WEEK -> weekStart(today).let { s -> List(BAR_WEEK_DAYS) { DateRange(s.plusDays(it.toLong()), s.plusDays(it + 1L)) } }
        Period.MONTH -> {
            val month = periodRange(Period.MONTH, today)!!
            generateSequence(month.from) { it.plusDays(7) }.takeWhile { it < month.toExclusive }
                .map { DateRange(it, minOf(it.plusDays(7), month.toExclusive)) }.toList()
        }
        Period.TOTAL -> today.withDayOfMonth(1).let { m ->
            List(BAR_MONTHS) { i -> m.minusMonths((BAR_MONTHS - 1 - i).toLong()).let { DateRange(it, it.plusMonths(1)) } }
        }
    }

    fun co2PerRange(actions: List<ActionEntity>, ranges: List<DateRange>, zone: ZoneId): List<Double> =
        ranges.map { totals(actions, it, zone).co2Kg }

    /** Variação percentual face ao período anterior; null se o anterior não tem CO2 para comparar. */
    fun changePercent(current: Double, previous: Double): Int? =
        if (previous > 0.0) ((current - previous) / previous * 100).roundToInt() else null

    fun unlockedMedals(actions: List<ActionEntity>, zone: ZoneId): Set<Medal> {
        val a = live(actions)
        val best = bestStreak(a, zone)
        fun km(type: ActionType) = a.filter { it.type == type }.sumOf { it.quantity }
        fun count(category: Category) = a.count { it.type.category == category }
        return buildSet {
            if (a.isNotEmpty()) add(Medal.PRIMEIRO_PASSO)
            if (best >= MEDAL_STREAK_WEEK) add(Medal.SETE_DIAS)
            if (count(Category.AGUA) >= MEDAL_WATER_ACTIONS) add(Medal.AGUA_AMIGA)
            if (a.filter { it.type in VEG_MEALS }.sumOf { it.quantity } >= MEDAL_VEG_MEALS) add(Medal.VEGETARIANO)
            if (km(ActionType.CAMINHAR) >= MEDAL_WALK_KM) add(Medal.PE_LEVE)
            if (best >= MEDAL_STREAK_MONTH) add(Medal.TRINTA_DIAS)
            if (count(Category.RECICLAGEM) >= MEDAL_RECYCLE_ACTIONS) add(Medal.RECICLADOR)
            if (km(ActionType.BICICLETA) >= MEDAL_BIKE_KM) add(Medal.BIKE_HERO)
            if (level(a) >= LEVEL_HERO) add(Medal.ECO_HEROI)
        }
    }
}

/** Refeições que contam para a medalha e o total "vegetariano" (um prato vegano também é vegetariano). */
private val VEG_MEALS = setOf(ActionType.PRATO_VEGETARIANO, ActionType.PRATO_VEGANO)
