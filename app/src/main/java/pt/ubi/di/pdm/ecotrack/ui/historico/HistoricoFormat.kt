package pt.ubi.di.pdm.ecotrack.ui.historico

import android.content.Context
import pt.ubi.di.pdm.ecotrack.R
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Locale

private val PT = Locale.forLanguageTag("pt-PT")
private val DATE = DateTimeFormatter.ofPattern("d 'de' MMMM", PT)
private val TIME = DateTimeFormatter.ofPattern("HH:mm", PT)

/** "Hoje", "Ontem" ou "12 de novembro". */
fun dayLabel(context: Context, date: LocalDate, relative: RelativeDay): String = when (relative) {
    RelativeDay.TODAY -> context.getString(R.string.historico_hoje)
    RelativeDay.YESTERDAY -> context.getString(R.string.historico_ontem)
    RelativeDay.OTHER -> date.format(DATE)
}

/** "08:42". */
fun timeLabel(time: LocalTime): String = time.format(TIME)
