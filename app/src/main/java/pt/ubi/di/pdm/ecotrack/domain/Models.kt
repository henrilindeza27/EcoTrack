package pt.ubi.di.pdm.ecotrack.domain

import kotlin.math.roundToInt

enum class Category { TRANSPORTE, ALIMENTACAO, AGUA, RECICLAGEM, ENERGIA }

enum class QuantityUnit { KM, VEZES, HORAS }

/**
 * Catálogo de ações. Os fatores vêm dos exemplos dos mockups (5 km a pé = 1,2 kg CO2,
 * duche de 5 min = 45 L, prato vegetariano = 2,5 kg, vidro = 0,3 kg).
 * shortcut: só Transporte está desenhado no Figma; os tipos e fatores das outras
 * categorias são provisórios, rever quando o produto fechar o catálogo.
 */
enum class ActionType(
    val category: Category,
    val unit: QuantityUnit,
    val co2PerUnit: Double,
    val waterPerUnit: Double,
) {
    CAMINHAR(Category.TRANSPORTE, QuantityUnit.KM, 0.24, 0.0),
    BICICLETA(Category.TRANSPORTE, QuantityUnit.KM, 0.24, 0.0),
    TRANSPORTE_PUBLICO(Category.TRANSPORTE, QuantityUnit.KM, 0.15, 0.0),
    BOLEIA_PARTILHADA(Category.TRANSPORTE, QuantityUnit.KM, 0.12, 0.0),
    PRATO_VEGETARIANO(Category.ALIMENTACAO, QuantityUnit.VEZES, 2.5, 0.0),
    DUCHE_CURTO(Category.AGUA, QuantityUnit.VEZES, 0.0, 45.0),
    RECICLAGEM_VIDRO(Category.RECICLAGEM, QuantityUnit.VEZES, 0.3, 0.0),
    LUZES_DESLIGADAS(Category.ENERGIA, QuantityUnit.HORAS, 0.05, 0.0),
}

enum class ActionSource { MANUAL, SENSOR }

/** PENDING = guardado neste dispositivo, ainda não confirmado pelo servidor. */
enum class SyncState { PENDING, SYNCED, NEEDS_ATTENTION }

object Impact {
    const val XP_PER_ACTION = 25
    const val XP_PER_LEVEL = 500
    const val MAX_QUANTITY = 1000.0

    /** Nível 1 começa nos 0 XP; "Nível 3 · 340/500 XP" do mockup = 1340 XP no total. */
    fun level(totalXp: Int) = totalXp / XP_PER_LEVEL + 1
    fun xpInLevel(totalXp: Int) = totalXp % XP_PER_LEVEL

    fun co2Kg(type: ActionType, quantity: Double) = type.co2PerUnit * quantity
    fun waterL(type: ActionType, quantity: Double) = type.waterPerUnit * quantity

    /** 1,2 kg CO2 ≈ 150 dias a carregar o telemóvel (mockup 03). */
    fun phoneChargeDays(co2Kg: Double) = (co2Kg * 125).roundToInt()

    /** 45 L ≈ 20 dias de água para beber (mockup 03). */
    fun drinkingWaterDays(waterL: Double) = (waterL / 2.25).roundToInt()
}
