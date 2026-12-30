package com.bydmate.app.domain.battery

import kotlin.math.abs
import kotlin.math.roundToInt

/** The verdict of the battery health card and the numbers behind it. */
data class BatteryHealthReport(
    val verdict: Verdict,
    /** What the verdict is about, so the card explains the right thing. */
    val reason: Reason,
    /** Capacity left compared to the one in settings, at most 100. */
    val percent: Int?,
    val capacity: MeasuredCapacity?,
    val nominalKwh: Double,
    val carSohPercent: Int?,
    val cellDeltaMv: Int?,
    /** Capacity now against the same season a year ago, percent; null without a year of trips. */
    val yearChangePercent: Double? = null,
    /** How much of the driving needed for a measurement is logged, 0..100. */
    val progressPercent: Int = 0,
) {
    enum class Verdict { COLLECTING, CHECK_CAPACITY, GOOD, FAIR, POOR }
    enum class Reason { CAPACITY, CELLS }
}

object BatteryHealth {

    private const val GOOD_PERCENT = 90
    private const val FAIR_PERCENT = 80
    private const val CELLS_FAIR_MV = 50
    private const val CELLS_POOR_MV = 90
    /** Further apart than any measuring error: the capacity in settings is probably not this pack's. */
    private const val MAX_DISAGREEMENT = 12
    private val PLAUSIBLE_PERCENT = 50..110

    fun report(
        capacity: MeasuredCapacity?,
        nominalKwh: Double,
        carSohPercent: Int?,
        cellDeltaMv: Int?,
    ): BatteryHealthReport {
        val measured = capacity?.let { (it.kwh / nominalKwh * 100.0).roundToInt() }
        val byCapacity = capacityVerdict(measured, carSohPercent)
        val byCells = cellsVerdict(cellDeltaMv)
        // The enum runs from "unknown" to "poor", so the later one is the worse one.
        val worstByCells = byCells?.takeIf { it > maxOf(byCapacity, BatteryHealthReport.Verdict.GOOD) }
        return BatteryHealthReport(
            verdict = worstByCells ?: byCapacity,
            reason = if (worstByCells != null) BatteryHealthReport.Reason.CELLS else BatteryHealthReport.Reason.CAPACITY,
            percent = (measured ?: carSohPercent)?.coerceAtMost(100),
            capacity = capacity,
            nominalKwh = nominalKwh,
            carSohPercent = carSohPercent,
            cellDeltaMv = cellDeltaMv,
        )
    }

    private fun capacityVerdict(measured: Int?, carSoh: Int?): BatteryHealthReport.Verdict {
        val percent = measured ?: carSoh ?: return BatteryHealthReport.Verdict.COLLECTING
        val disagrees = measured != null && carSoh != null && abs(measured - carSoh) > MAX_DISAGREEMENT
        return when {
            disagrees || percent !in PLAUSIBLE_PERCENT -> BatteryHealthReport.Verdict.CHECK_CAPACITY
            percent >= GOOD_PERCENT -> BatteryHealthReport.Verdict.GOOD
            percent >= FAIR_PERCENT -> BatteryHealthReport.Verdict.FAIR
            else -> BatteryHealthReport.Verdict.POOR
        }
    }

    private fun cellsVerdict(mv: Int?): BatteryHealthReport.Verdict? = when {
        mv == null -> null
        mv < CELLS_FAIR_MV -> BatteryHealthReport.Verdict.GOOD
        mv < CELLS_POOR_MV -> BatteryHealthReport.Verdict.FAIR
        else -> BatteryHealthReport.Verdict.POOR
    }
}
