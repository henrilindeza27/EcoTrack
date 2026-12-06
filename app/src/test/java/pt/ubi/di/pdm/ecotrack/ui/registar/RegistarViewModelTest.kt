package pt.ubi.di.pdm.ecotrack.ui.registar

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import pt.ubi.di.pdm.ecotrack.data.ActionDraft
import pt.ubi.di.pdm.ecotrack.domain.ActionSource
import pt.ubi.di.pdm.ecotrack.domain.ActionType
import pt.ubi.di.pdm.ecotrack.domain.Category
import pt.ubi.di.pdm.ecotrack.domain.QuantityUnit
import pt.ubi.di.pdm.ecotrack.ui.FakeActionRepository
import pt.ubi.di.pdm.ecotrack.ui.MainDispatcherRule
import pt.ubi.di.pdm.ecotrack.ui.action

class RegistarViewModelTest {
    @get:Rule val main = MainDispatcherRule()

    private val repo = FakeActionRepository()
    private fun vm() = RegistarViewModel(repo, null)

    @Test fun defaults() {
        val s = vm().state.value
        assertEquals(Category.TRANSPORTE, s.category)
        assertEquals(ActionType.CAMINHAR, s.type)
        assertEquals("5", s.quantityText)
        assertTrue(s.canSave)
    }

    @Test fun impactWalking5km() {
        val impact = vm().state.value.impact!!
        assertFalse(impact.isWater)
        assertEquals(1.2, impact.amount, 1e-9)
        assertEquals(150, impact.days)
    }

    @Test fun impactShower() {
        val vm = vm()
        vm.setCategory(Category.AGUA)
        val s = vm.state.value
        assertEquals("1", s.quantityText)
        val impact = s.impact!!
        assertTrue(impact.isWater)
        assertEquals(45.0, impact.amount, 1e-9)
        assertEquals(20, impact.days)
    }

    @Test fun validation() {
        val vm = vm()
        fun check(text: String) = vm.run { setQuantity(text); state.value }

        assertEquals(QuantityError.NOT_POSITIVE, check("").quantityError)
        assertEquals(QuantityError.NOT_POSITIVE, check("0").quantityError)
        assertEquals(QuantityError.NOT_POSITIVE, check("-3").quantityError)
        assertEquals(QuantityError.NOT_POSITIVE, check("abc").quantityError)
        assertEquals(QuantityError.TOO_HIGH, check("1000,5").quantityError)
        assertFalse(check("1000,5").canSave)
        assertNull(check("1000").quantityError)
        val ok = check("5,5")
        assertNull(ok.quantityError)
        assertEquals(1.32, ok.impact!!.amount, 1e-9)
        assertNull(check("5.5").quantityError)
    }

    @Test fun invalidDoesNotSave() = runTest {
        val vm = vm()
        vm.setQuantity("0")
        vm.save()
        assertTrue(repo.created.isEmpty())
    }

    @Test fun stepperAddsAndClamps() {
        val v = vm()
        v.setQuantity("2,5")
        v.step(1)
        assertEquals("3,5", v.state.value.quantityText)
        v.setQuantity("")
        v.step(-1)
        assertEquals("sem valor conta como 0 e não fica negativo", "0", v.state.value.quantityText)
        v.setQuantity("1000")
        v.step(1)
        assertEquals("1000", v.state.value.quantityText)
        v.setQuantity(10.0)
        assertEquals("10", v.state.value.quantityText)
    }

    @Test fun changingCategoryChangesTypesAndUnit() {
        val vm = vm()
        vm.setQuantity("7")
        vm.setCategory(Category.ENERGIA)
        var s = vm.state.value
        assertEquals(listOf(ActionType.LUZES_DESLIGADAS), s.types)
        assertEquals(QuantityUnit.HORAS, s.unit)
        assertEquals("1", s.quantityText)

        vm.setCategory(Category.TRANSPORTE)
        s = vm.state.value
        assertEquals(4, s.types.size)
        assertEquals(ActionType.CAMINHAR, s.type)
        assertEquals(QuantityUnit.KM, s.unit)
        assertEquals("5", s.quantityText)
    }

    @Test fun sameUnitKeepsTypedQuantity() {
        val vm = vm()
        vm.setQuantity("12")
        vm.setType(ActionType.BICICLETA)
        assertEquals("12", vm.state.value.quantityText)
    }

    @Test fun saveCreatesDraft() = runTest {
        val vm = vm()
        vm.setType(ActionType.BICICLETA)
        vm.setQuantity("3,5")
        vm.save()
        assertEquals(listOf(ActionDraft(ActionType.BICICLETA, 3.5)), repo.created)
        assertTrue(vm.state.value.finished)
        assertTrue(repo.updated.isEmpty())
    }

    @Test fun editPrefillsAndUpdates() = runTest {
        repo.actions.value = listOf(
            action("x", ActionType.PRATO_VEGETARIANO, 2.0, source = ActionSource.SENSOR, photoUri = "content://foto"),
        )
        val vm = RegistarViewModel(repo, "x")
        val s = vm.state.value
        assertTrue(s.isEdit)
        assertFalse(s.loading)
        assertEquals(ActionType.PRATO_VEGETARIANO, s.type)
        assertEquals("2", s.quantityText)

        vm.setQuantity("2,5")
        vm.save()
        // Mantém fonte e foto da ação original.
        assertEquals(
            listOf("x" to ActionDraft(ActionType.PRATO_VEGETARIANO, 2.5, ActionSource.SENSOR, "content://foto")),
            repo.updated,
        )
        assertTrue(repo.created.isEmpty())
        assertTrue(vm.state.value.finished)
    }

    @Test fun editOfMissingActionFinishes() {
        val vm = RegistarViewModel(repo, "nope")
        assertTrue(vm.state.value.finished)
    }
}
