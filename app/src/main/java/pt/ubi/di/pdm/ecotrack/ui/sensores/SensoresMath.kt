package pt.ubi.di.pdm.ecotrack.ui.sensores

import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.roundToLong
import kotlin.math.sin
import kotlin.math.sqrt

/** Funções puras (JVM) do registo com sensores. */

const val STEP_LENGTH_M = 0.762
const val MAX_ACCURACY_M = 50f
const val MAX_SPEED_MS = 15.0
const val MIN_SAVE_KM = 0.1

fun stepsToKm(steps: Long): Double = steps * STEP_LENGTH_M / 1000.0

/** Haversine em metros (não usa `Location.distanceBetween` para correr na JVM). */
fun haversineMeters(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
    val r = 6_371_000.0
    val dLat = Math.toRadians(lat2 - lat1)
    val dLon = Math.toRadians(lon2 - lon1)
    val a = sin(dLat / 2).pow(2) + cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) * sin(dLon / 2).pow(2)
    return 2 * r * asin(sqrt(a))
}

data class GpsFix(val lat: Double, val lon: Double, val accuracyM: Float, val timeMs: Long)

/** Distância acumulada; [last] é a última posição aceite (null depois de uma pausa). */
data class GpsTrack(
    val distanceM: Double = 0.0,
    val startMs: Long? = null,
    val lastMs: Long? = null,
    val last: GpsFix? = null,
) {
    /** Ignora precisão pior que 50 m e saltos acima de 15 m/s (a posição anterior mantém-se). */
    fun accept(fix: GpsFix): GpsTrack {
        if (fix.accuracyM > MAX_ACCURACY_M) return this
        val prev = last ?: return copy(startMs = startMs ?: fix.timeMs, lastMs = fix.timeMs, last = fix)
        val seconds = (fix.timeMs - prev.timeMs) / 1000.0
        if (seconds <= 0) return this
        val d = haversineMeters(prev.lat, prev.lon, fix.lat, fix.lon)
        if (d / seconds > MAX_SPEED_MS) return this
        return copy(distanceM = distanceM + d, lastMs = fix.timeMs, last = fix)
    }

    /** Sem posição de referência: o próximo ponto não soma o caminho feito enquanto o ecrã esteve parado. */
    fun pause() = copy(last = null)

    val km: Double get() = distanceM / 1000.0
    val durationMin: Long
        get() = if (startMs == null || lastMs == null) 0 else ((lastMs - startMs) / 60_000.0).roundToLong()
}

/**
 * Passos desde que o ecrã abriu. O contador do sensor é cumulativo desde o arranque do telemóvel:
 * soma-se a diferença entre leituras e, se o valor baixar (reinício), conta-se o novo valor.
 */
data class StepCount(val steps: Long = 0, val lastTotal: Long? = null) {
    fun update(total: Long): StepCount {
        val prev = lastTotal ?: return copy(lastTotal = total)
        return StepCount(steps + if (total >= prev) total - prev else max(total, 0), total)
    }

    fun pause() = copy(lastTotal = null)
}

enum class LocationChip { ACTIVE, NO_PERMISSION, OFF }
enum class StepsChip { ACTIVE, NO_PERMISSION, NO_SENSOR }

fun locationChip(granted: Boolean, providerEnabled: Boolean) = when {
    !granted -> LocationChip.NO_PERMISSION
    !providerEnabled -> LocationChip.OFF
    else -> LocationChip.ACTIVE
}

fun stepsChip(hasSensor: Boolean, granted: Boolean) = when {
    !hasSensor -> StepsChip.NO_SENSOR
    !granted -> StepsChip.NO_PERMISSION
    else -> StepsChip.ACTIVE
}

/** GPS ganha aos passos se for > 0. */
fun chooseKm(gpsKm: Double, stepsKm: Double) = if (gpsKm > 0) gpsKm else stepsKm

fun roundKm(km: Double) = (km * 100).roundToLong() / 100.0
