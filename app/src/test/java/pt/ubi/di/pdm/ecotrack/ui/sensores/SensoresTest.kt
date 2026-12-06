package pt.ubi.di.pdm.ecotrack.ui.sensores

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import pt.ubi.di.pdm.ecotrack.domain.ActionSource
import pt.ubi.di.pdm.ecotrack.domain.ActionType
import pt.ubi.di.pdm.ecotrack.ui.FakeActionRepository
import pt.ubi.di.pdm.ecotrack.ui.MainDispatcherRule

class SensoresTest {
    @get:Rule
    val dispatcher = MainDispatcherRule()

    private val repo = FakeActionRepository()
    private val deleted = mutableListOf<String>()
    private fun vm() = SensoresViewModel(repo) { deleted += it }

    // ~0,0001 grau de latitude = 11,12 m
    private fun fix(i: Int, meters: Double, accuracy: Float = 5f, dtSec: Long = 5) =
        GpsFix(38.0 + meters / 111_195.0, -9.0, accuracy, i * dtSec * 1000)

    @Test
    fun `passos para km`() {
        assertEquals(5.0, stepsToKm(6562), 0.01) // 6562 x 0,762 m
        assertEquals(0.0, stepsToKm(0), 0.0)
    }

    @Test
    fun `primeiro valor do contador e a base`() {
        val s = StepCount().update(10_000).update(10_040)
        assertEquals(40, s.steps)
        assertEquals(0, StepCount().update(10_000).steps)
    }

    @Test
    fun `reinicio do contador nao da passos negativos`() {
        val s = StepCount().update(10_000).update(10_100).update(30)
        assertEquals(130, s.steps)
        assertTrue(s.steps >= 0)
    }

    @Test
    fun `pausa descarta passos dados com o ecra parado`() {
        val s = StepCount().update(100).update(150).pause().update(900).update(910)
        assertEquals(60, s.steps)
    }

    @Test
    fun `haversine de um grau de latitude`() {
        assertEquals(111_195.0, haversineMeters(0.0, 0.0, 1.0, 0.0), 111_195.0 * 0.01)
    }

    @Test
    fun `distancia GPS soma segmentos conhecidos`() {
        var t = GpsTrack()
        // 10 segmentos de 10 m a 5 s: 2 m/s
        for (i in 0..10) t = t.accept(fix(i, i * 10.0))
        assertEquals(100.0, t.distanceM, 1.0)
        assertEquals(1, t.durationMin) // 50 s arredondam para 1 min
    }

    @Test
    fun `descarta precisao fraca`() {
        var t = GpsTrack().accept(fix(0, 0.0))
        t = t.accept(fix(1, 10.0, accuracy = 80f))
        assertEquals(0.0, t.distanceM, 0.0)
        assertEquals(0L, t.lastMs)
        // primeira posicao com precisao fraca nem inicia o percurso
        assertNull(GpsTrack().accept(fix(0, 0.0, accuracy = 51f)).startMs)
    }

    @Test
    fun `descarta saltos acima de 15 m por s`() {
        var t = GpsTrack().accept(fix(0, 0.0))
        t = t.accept(fix(1, 100.0)) // 20 m/s
        assertEquals(0.0, t.distanceM, 0.0)
        t = t.accept(fix(2, 50.0)) // 10 m/s desde a ultima posicao aceite (t=0), 10 s
        assertEquals(50.0, t.distanceM, 1.0)
    }

    @Test
    fun `duracao desde a primeira posicao valida`() {
        var t = GpsTrack().accept(GpsFix(38.0, -9.0, 100f, 0)) // inválida: não inicia o relógio
        t = t.accept(GpsFix(38.0, -9.0, 5f, 60_000)).accept(GpsFix(38.0, -9.0, 5f, 660_000))
        assertEquals(10, t.durationMin)
    }

    @Test
    fun `pausa do GPS nao soma o caminho feito com o ecra parado`() {
        val t = GpsTrack().accept(fix(0, 0.0)).pause().accept(fix(1, 5000.0, dtSec = 3600))
        assertEquals(0.0, t.distanceM, 0.0)
    }

    @Test
    fun `GPS maior que zero ganha aos passos`() {
        assertEquals(0.4, chooseKm(0.4, 5.0), 0.0)
        assertEquals(5.0, chooseKm(0.0, 5.0), 0.0)
    }

    @Test
    fun `botao so ativo a partir de 0,1 km`() {
        val v = vm()
        v.onStepCounter(0)
        v.onStepCounter(131) // 99,8 m
        assertFalse(v.state.value.canSave)
        v.onStepCounter(132) // 100,6 m
        assertTrue(v.state.value.canSave)
    }

    @Test
    fun `guardar chama create com SENSOR, foto e km arredondado`() {
        val v = vm()
        v.onPhotoChosen("file:///x/a.jpg")
        v.onStepCounter(0)
        v.onStepCounter(6562)
        v.save()
        val draft = repo.created.single()
        assertEquals(ActionType.CAMINHAR, draft.type)
        assertEquals(ActionSource.SENSOR, draft.source)
        assertEquals("file:///x/a.jpg", draft.photoUri)
        assertEquals(5.0, draft.quantity, 0.0)
        assertEquals("new", v.state.value.createdId)
        assertTrue(deleted.isEmpty())
    }

    @Test
    fun `guardar com GPS usa a distancia do GPS`() {
        val v = vm()
        for (i in 0..20) v.onLocation(38.0 + i * 10.0 / 111_195.0, -9.0, 5f, i * 5_000L)
        v.onStepCounter(0)
        v.onStepCounter(6562)
        v.save()
        assertEquals(0.2, repo.created.single().quantity, 0.0)
        assertNull(repo.created.single().photoUri)
    }

    @Test
    fun `sem distancia suficiente nao guarda`() {
        val v = vm()
        v.save()
        assertTrue(repo.created.isEmpty())
    }

    @Test
    fun `foto substituida ou nao guardada e apagada`() {
        val v = vm()
        v.onPhotoChosen("file:///1.jpg")
        v.onPhotoChosen("file:///2.jpg")
        assertEquals(listOf("file:///1.jpg"), deleted)
        val clear = SensoresViewModel::class.java.getDeclaredMethod("onCleared").apply { isAccessible = true }
        clear.invoke(v)
        assertEquals(listOf("file:///1.jpg", "file:///2.jpg"), deleted)
    }

    @Test
    fun `chip de localizacao`() {
        assertEquals(LocationChip.NO_PERMISSION, locationChip(granted = false, providerEnabled = true))
        assertEquals(LocationChip.NO_PERMISSION, locationChip(granted = false, providerEnabled = false))
        assertEquals(LocationChip.OFF, locationChip(granted = true, providerEnabled = false))
        assertEquals(LocationChip.ACTIVE, locationChip(granted = true, providerEnabled = true))
    }

    @Test
    fun `chip de passos`() {
        assertEquals(StepsChip.NO_SENSOR, stepsChip(hasSensor = false, granted = true))
        assertEquals(StepsChip.NO_SENSOR, stepsChip(hasSensor = false, granted = false))
        assertEquals(StepsChip.NO_PERMISSION, stepsChip(hasSensor = true, granted = false))
        assertEquals(StepsChip.ACTIVE, stepsChip(hasSensor = true, granted = true))
    }

    @Test
    fun `estado dos chips vem do onStatus`() {
        val v = vm()
        v.onStatus(hasStepSensor = true, stepsGranted = false, locationGranted = true, gpsEnabled = false)
        assertEquals(LocationChip.OFF, v.state.value.locationChip)
        assertEquals(StepsChip.NO_PERMISSION, v.state.value.stepsChip)
    }
}
