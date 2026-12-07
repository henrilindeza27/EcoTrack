package pt.ubi.di.pdm.ecotrack.domain

import kotlin.math.roundToInt

enum class Category { TRANSPORTE, ALIMENTACAO, AGUA, RECICLAGEM, ENERGIA }

enum class QuantityUnit { KM, VEZES, HORAS }

/**
 * Catálogo de ações, três por categoria. Fatores = o que se evita em relação à alternativa habitual.
 *
 * Dos mockups: 5 km a pé = 1,2 kg CO2 (0,24/km, carro evitado), duche de 5 min = 45 L,
 * prato vegetariano = 2,5 kg, vidro = 0,3 kg.
 * Estimativas de ordem de grandeza para os restantes (eletricidade a ≈0,2 kg CO2/kWh):
 * - prato vegano 3,0 kg: um pouco acima do vegetariano (sem laticínios nem ovos);
 * - sobras aproveitadas 1,0 kg: ≈0,4 kg de comida que não vai para o lixo × ≈2,5 kg CO2/kg;
 * - torneira fechada a lavar os dentes 12 L: ≈2 min de torneira a ≈6 L/min;
 * - loiça na máquina cheia 40 L: lavar à mão gasta ≈50 L, a máquina ≈10 L;
 * - plástico e metal 0,4 kg / papel e cartão 0,3 kg: um saco no ecoponto em vez do lixo comum;
 * - roupa a secar ao ar 0,5 kg: um ciclo de máquina de secar ≈2,5 kWh;
 * - roupa lavada a 30 °C 0,1 kg: ≈0,5 kWh a menos do que a 60 °C.
 * shortcut: fatores não auditados; confirmar com uma fonte oficial antes de usar em comunicação externa.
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
    PRATO_VEGANO(Category.ALIMENTACAO, QuantityUnit.VEZES, 3.0, 0.0),
    SOBRAS_APROVEITADAS(Category.ALIMENTACAO, QuantityUnit.VEZES, 1.0, 0.0),
    DUCHE_CURTO(Category.AGUA, QuantityUnit.VEZES, 0.0, 45.0),
    TORNEIRA_FECHADA(Category.AGUA, QuantityUnit.VEZES, 0.0, 12.0),
    LOICA_MAQUINA_CHEIA(Category.AGUA, QuantityUnit.VEZES, 0.0, 40.0),
    RECICLAGEM_VIDRO(Category.RECICLAGEM, QuantityUnit.VEZES, 0.3, 0.0),
    RECICLAGEM_PLASTICO(Category.RECICLAGEM, QuantityUnit.VEZES, 0.4, 0.0),
    RECICLAGEM_PAPEL(Category.RECICLAGEM, QuantityUnit.VEZES, 0.3, 0.0),
    LUZES_DESLIGADAS(Category.ENERGIA, QuantityUnit.HORAS, 0.05, 0.0),
    ROUPA_SECA_AO_AR(Category.ENERGIA, QuantityUnit.VEZES, 0.5, 0.0),
    LAVAGEM_A_30(Category.ENERGIA, QuantityUnit.VEZES, 0.1, 0.0),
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
