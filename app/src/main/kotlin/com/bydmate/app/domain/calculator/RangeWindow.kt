package com.bydmate.app.domain.calculator

import com.bydmate.app.data.local.entity.OdometerSampleEntity

/** Distance and net energy of a stretch of driving. */
internal data class Driven(val km: Double, val kwh: Double) {
    val per100: Double get() = kwh / km * 100.0
}

/** The maths behind [OdometerConsumptionBuffer.rangeAvgConsumption]. */
internal object RangeWindow {

    // The newest 25 of 100 km already are 1/4 of the plain average; 1/3 on top makes it 1/2.
    private const val RECENT_WEIGHT = 1.0 / 3.0
    private const val LONG_STOP_MS = 5 * 60_000L
    private const val LONG_STOP_KMH = 2.0
    private const val MS_PER_HOUR = 3_600_000.0

    /** A single step off by more than this (plus 1 kWh per km driven) is a counter glitch. */
    private const val GLITCH_KWH = 0.5

    /** Blend of the whole window and its newest part; null when nothing was driven in it. */
    fun of(samples: List<OdometerSampleEntity>, newestKm: Double): Driven? {
        val full = driven(samples) ?: return null
        val recentFrom = newestKm - OdometerConsumptionBuffer.WINDOW_KM
        val recent = driven(samples.filter { it.mileageKm >= recentFrom }) ?: full
        val per100 = RECENT_WEIGHT * recent.per100 + (1.0 - RECENT_WEIGHT) * full.per100
        return Driven(full.km, per100 * full.km / 100.0)
    }

    private fun driven(samples: List<OdometerSampleEntity>): Driven? {
        val pairs = samples.zipWithNext().filter { (a, b) -> isDriving(a, b) }
        val km = pairs.sumOf { (a, b) -> b.mileageKm - a.mileageKm }
        return if (km > 0.0) Driven(km, pairs.sumOf { (a, b) -> energyStep(a, b) ?: 0.0 }) else null
    }

    /**
     * Energy given back on a descent counts (a small negative step), a counter glitch does not.
     * A long stop with the climate on is left out: it says nothing about the kilometres ahead.
     */
    private fun isDriving(a: OdometerSampleEntity, b: OdometerSampleEntity): Boolean {
        val km = b.mileageKm - a.mileageKm
        val kwh = energyStep(a, b)
        val moved = a.sessionId == b.sessionId && km > 0.0
        return moved && kwh != null && kwh in -GLITCH_KWH..(GLITCH_KWH + km) && !isLongStop(a, b, km)
    }

    private fun energyStep(a: OdometerSampleEntity, b: OdometerSampleEntity): Double? =
        a.totalElecKwh?.let { from -> b.totalElecKwh?.minus(from) }

    private fun isLongStop(a: OdometerSampleEntity, b: OdometerSampleEntity, km: Double): Boolean {
        val ms = b.timestamp - a.timestamp
        return ms > LONG_STOP_MS && km / (ms / MS_PER_HOUR) < LONG_STOP_KMH
    }
}
