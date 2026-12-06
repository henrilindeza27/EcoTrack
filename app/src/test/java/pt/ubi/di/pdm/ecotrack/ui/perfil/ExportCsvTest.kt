package pt.ubi.di.pdm.ecotrack.ui.perfil

import org.junit.Assert.assertEquals
import org.junit.Test
import pt.ubi.di.pdm.ecotrack.domain.ActionType
import pt.ubi.di.pdm.ecotrack.domain.SyncState
import pt.ubi.di.pdm.ecotrack.ui.action
import java.time.ZoneId

class ExportCsvTest {
    private val utc = ZoneId.of("UTC")

    @Test fun headerThenOneLinePerAction() {
        val lines = actionsCsv(listOf(action(occurredAt = 0L, syncState = SyncState.PENDING)), utc).trimEnd().lines()
        assertEquals("data,tipo,quantidade,unidade,co2_kg,agua_l,xp,estado_sincronizacao", lines[0])
        assertEquals(2, lines.size)
    }

    @Test fun emptyListIsJustTheHeader() =
        assertEquals(CSV_HEADER + "\n", actionsCsv(emptyList(), utc))

    @Test fun decimalCommasAreQuotedSoColumnsDoNotSplit() {
        val row = actionsCsv(listOf(action(type = ActionType.CAMINHAR, quantity = 5.0, occurredAt = 0L)), utc).lines()[1]
        assertEquals("1970-01-01 00:00,CAMINHAR,5,KM,\"1,2\",0,25,SYNCED", row)
        val cells = Regex(",(?=(?:[^\"]*\"[^\"]*\")*[^\"]*$)").split(row)
        assertEquals(8, cells.size)
    }

    @Test fun commasAndQuotesAreEscaped() {
        assertEquals("plain", csvField("plain"))
        assertEquals("\"a,b\"", csvField("a,b"))
        assertEquals("\"diz \"\"olá\"\"\"", csvField("diz \"olá\""))
    }
}
