package com.bydmate.app.domain.calculator

import android.util.Log
import com.bydmate.app.data.repository.SettingsRepository
import javax.inject.Singleton

/** Test-friendly seam: production binding is OdometerConsumptionBuffer. */
interface ConsumptionAvgSource {
    suspend fun recentAvgConsumption(): Double
}

/**
 * Intermediate values produced by the range estimation.
 *
 *   rangeKm       = remainingKwh / avgKwhPer100 * 100
 *   remainingKwh  = the battery's own figure when the car reports one,
 *                   otherwise SOC * capacityKwh / 100 - carryOver
 */
data class RangeEstimate(
    val rangeKm: Double,
    val avgKwhPer100: Double,
    val capacityKwh: Double,
    val remainingKwh: Double,
)

@Singleton
class RangeCalculator(
    private val buffer: ConsumptionAvgSource,
    private val capacityProvider: suspend () -> Double,
    private val socInterpolator: SocInterpolator,
    private val manualCalculator: ManualRangeCalculator = ManualRangeCalculator(),
    private val methodProvider: suspend () -> String = { SettingsRepository.RANGE_CALC_AUTO },
    private val manualTableProvider: suspend () -> List<SettingsRepository.ManualRangePoint> = { emptyList() },
) {
    /**
     * Returns full estimation breakdown, or null when inputs are insufficient.
     *
     * When SettingsRepository.KEY_RANGE_CALC_METHOD is "manual", delegates to
     * [ManualRangeCalculator] (a user-edited temperature table) instead of the
     * historical/live consumption blend below. [batteryTempC] is only consulted
     * in that mode, and the table can only be applied when it is known: without a
     * battery temperature (or with a table the manual calculator rejects) we fall
     * back to the automatic estimate silently rather than guessing a temperature.
     *
     *   remaining_kwh = [remainKwh] from the BMS, see [energyLeft]; without it
     *                   SOC * cap / 100 - socInterpolator.carryOver(totalElec, soc)
     *   range_km      = remaining_kwh / recent_avg * 100
     */
    suspend fun estimateDetailed(
        soc: Int?,
        totalElecKwh: Double?,
        batteryTempC: Int? = null,
        remainKwh: Double? = null,
    ): RangeEstimate? {
        if (methodProvider() == SettingsRepository.RANGE_CALC_MANUAL && batteryTempC != null) {
            manualCalculator.estimateDetailed(
                soc = soc,
                temperatureC = batteryTempC,
                table = manualTableProvider(),
                fallbackCapacityKwh = capacityProvider(),
            )?.let { return it }
        }

        if (soc == null || soc <= 0 || soc > 100) return null
        val cap = capacityProvider()
        // Capacity is a free-form user setting: outside the sane EV range it is a
        // typo, not a battery (also rejects NaN/Infinity via the range check).
        if (cap !in CAPACITY_SANE_KWH) return null
        val avg = buffer.recentAvgConsumption()
        if (!avg.isFinite() || avg <= 0.0) return null
        var carry = socInterpolator.carryOver(totalElecKwh, soc)
        if (!carry.isFinite()) return null
        // carry is the energy spent since the last 1% SOC step, so it cannot sanely exceed a
        // few percent of capacity. A single odometer/counter glitch can otherwise hand back
        // carry close to the full capacity, zeroing remainingKwh on an otherwise normal drive.
        if (carry > cap * CARRY_SANE_FRACTION) {
            Log.w(TAG, "carryOver=$carry exceeds sane bound (cap=$cap); treating as 0")
            carry = 0.0
        }
        val remainingKwh = energyLeft(soc, (soc / 100.0) * cap - carry, remainKwh)
        if (!remainingKwh.isFinite() || remainingKwh <= 0.0) return null
        val rangeKm = remainingKwh / avg * 100.0
        if (!rangeKm.isFinite()) return null
        return RangeEstimate(
            rangeKm = rangeKm,
            avgKwhPer100 = avg,
            capacityKwh = cap,
            remainingKwh = remainingKwh,
        )
    }

    /** Returns estimated range in km, or null when inputs are insufficient. */
    suspend fun estimate(
        soc: Int?,
        totalElecKwh: Double?,
        batteryTempC: Int? = null,
        remainKwh: Double? = null,
    ): Double? = estimateDetailed(soc, totalElecKwh, batteryTempC, remainKwh)?.rangeKm

    /**
     * The battery's own figure knows the real capacity and the wear, [bySoc] only the capacity
     * typed into the settings. Not every car fills it in, so it has to imply a plausible pack.
     * It may include energy below 0% on the display, so near empty the lower of the two wins:
     * the pull towards [bySoc] fades in from 20% to 10% to keep the range from jumping.
     */
    private fun energyLeft(soc: Int, bySoc: Double, remainKwh: Double?): Double {
        if (remainKwh == null || remainKwh / soc * 100.0 !in BMS_FULL_PACK_KWH) return bySoc
        if (remainKwh <= bySoc) return remainKwh
        val trust = ((soc - LOW_SOC) / LOW_SOC).coerceIn(0.0, 1.0)
        return bySoc + (remainKwh - bySoc) * trust
    }

    companion object {
        private const val TAG = "RangeCalculator"

        /** Plausible EV battery capacity bounds for the user-entered setting, kWh. */
        val CAPACITY_SANE_KWH = 1.0..1000.0

        /** Full pack sizes the battery's own remaining energy may imply, kWh. */
        val BMS_FULL_PACK_KWH = 15.0..200.0

        private const val LOW_SOC = 10.0

        /** carryOver above this fraction of capacity is a counter glitch, not real energy spent
         *  since the last SOC step (~1% of capacity, plus headroom). */
        const val CARRY_SANE_FRACTION = 0.03
    }
}
