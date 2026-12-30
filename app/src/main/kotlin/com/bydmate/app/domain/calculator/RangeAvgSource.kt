package com.bydmate.app.domain.calculator

import com.bydmate.app.data.repository.TripRepository
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Consumption source for RangeCalculator: the last 100 km of driving, the newest 25 km counting
 * for half (see [OdometerConsumptionBuffer.rangeAvgConsumption]).
 *
 * Always returns a positive number — UI must display a value, never a dash.
 */
@Singleton
class RangeAvgSource(
    private val avgProvider: suspend () -> Double,
) : ConsumptionAvgSource {

    @Inject constructor(buffer: OdometerConsumptionBuffer) : this(
        avgProvider = { buffer.rangeAvgConsumption() },
    )

    // Last-resort gate: a misbehaving counter would otherwise crater the range estimate.
    override suspend fun recentAvgConsumption(): Double {
        val avg = avgProvider()
        return if (avg in TripRepository.AVG_SANE_KWH_PER_100KM) avg else FALLBACK_KWH_PER_100KM
    }

    companion object {
        const val FALLBACK_KWH_PER_100KM = 18.0
    }
}
