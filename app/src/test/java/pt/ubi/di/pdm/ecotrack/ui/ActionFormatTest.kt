package pt.ubi.di.pdm.ecotrack.ui

import androidx.test.core.app.ApplicationProvider
import android.content.Context
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import pt.ubi.di.pdm.ecotrack.domain.ActionType
import pt.ubi.di.pdm.ecotrack.domain.Category

@RunWith(RobolectricTestRunner::class)
class ActionFormatTest {
    private val context: Context = ApplicationProvider.getApplicationContext()

    @Test fun equivalentsUsePluralAndLessThanOneAndHideZero() {
        assertNull(co2Equivalent(context, 0.0))
        assertNull(waterEquivalent(context, 0.0))
        assertEquals("≈ menos de 1 dia de água para beber", waterEquivalent(context, 1.0))
        assertEquals("≈ 1 dia de água para beber", waterEquivalent(context, 2.25))
        assertEquals("≈ 20 dias de água para beber", waterEquivalent(context, 45.0))
        assertEquals("≈ 1 dia a carregar o telemóvel", co2Equivalent(context, 0.008))
        assertEquals("≈ 150 dias a carregar o telemóvel", co2Equivalent(context, 1.2))
    }

    @Test fun smallValuesKeepTwoDecimals() {
        assertEquals("0,05", formatNumber(0.05))
        assertEquals("0,4", formatNumber(0.4))
        assertEquals("1,2", formatNumber(1.24))
        assertEquals("0", formatNumber(0.0))
    }

    @Test fun everyCategoryHasSeveralActionsAndEachSavesExactlyOneThing() {
        Category.entries.forEach { c -> assertTrue("$c", ActionType.entries.count { it.category == c } >= 3) }
        ActionType.entries.forEach { t ->
            assertTrue("$t poupa CO2 ou água, não ambos", (t.co2PerUnit > 0) != (t.waterPerUnit > 0))
            assertTrue("$t tem nome", context.getString(t.labelRes()).isNotBlank())
        }
    }
}
