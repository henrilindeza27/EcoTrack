package pt.ubi.di.pdm.ecotrack.ui.perfil

import pt.ubi.di.pdm.ecotrack.data.local.ActionEntity
import java.text.NumberFormat
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private val PT = Locale.forLanguageTag("pt-PT")
private val WHEN = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")

const val CSV_HEADER = "data,tipo,quantidade,unidade,co2_kg,agua_l,xp,estado_sincronizacao"

/** Aspas só quando há vírgula, aspas ou mudança de linha; as aspas internas duplicam-se. */
internal fun csvField(value: String): String =
    if (value.any { it == ',' || it == '"' || it == '\n' || it == '\r' }) "\"" + value.replace("\"", "\"\"") + "\"" else value

/** Números à portuguesa (vírgula decimal); [csvField] protege-os de partirem colunas. */
private fun number(v: Double) = NumberFormat.getNumberInstance(PT).apply {
    maximumFractionDigits = 3
    isGroupingUsed = false
}.format(v)

/** shortcut: tudo vai como texto na partilha (limite do Intent, cerca de 1 MB); acima disso usar FileProvider. */
fun actionsCsv(actions: List<ActionEntity>, zone: ZoneId = ZoneId.systemDefault()): String =
    (listOf(CSV_HEADER) + actions.map { a ->
        listOf(
            WHEN.format(Instant.ofEpochMilli(a.occurredAt).atZone(zone)), a.type.name, number(a.quantity), a.type.unit.name,
            number(a.co2Kg), number(a.waterL), a.xp.toString(), a.syncState.name,
        ).joinToString(",") { csvField(it) }
    }).joinToString("\n") + "\n"
