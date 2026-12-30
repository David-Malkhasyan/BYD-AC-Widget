package com.bydmate.app.domain.battery

import com.bydmate.app.data.local.dao.BatterySnapshotDao
import com.bydmate.app.data.local.dao.ChargeDao
import com.bydmate.app.data.local.dao.TripDao
import com.bydmate.app.data.local.entity.TripEntity
import com.bydmate.app.data.repository.SettingsRepository
import kotlinx.coroutines.flow.first
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.roundToInt

/** Builds the battery health report from the logged history, once per opening of the screen. */
@Singleton
class BatteryHealthProvider @Inject constructor(
    private val tripDao: TripDao,
    private val chargeDao: ChargeDao,
    private val snapshotDao: BatterySnapshotDao,
    private val settings: SettingsRepository,
    private val dailyLog: BatteryDailyLog,
) {
    suspend fun compute(liveSohPercent: Float?, nowMs: Long = System.currentTimeMillis()): BatteryHealthReport? {
        val nominal = settings.getBatteryCapacity().takeIf { it > 0.0 } ?: return null
        val trips = tripDao.getAllSnapshot()
        val snapshots = snapshotDao.getAll().first()
        val days = dailyLog.days()
        val recent = trips.between(nowMs - WINDOW_DAYS * DAY_MS, nowMs)
        val capacity = PackCapacity.fromTrips(recent, nominal)
            ?: PackCapacity.fromCharges(
                snapshots.filter { it.timestamp >= nowMs - WINDOW_DAYS * DAY_MS }, chargeDao.getAll().first(), nominal,
            )
            ?: fromCarEnergy(days, nowMs)
        val soh = (liveSohPercent?.toDouble() ?: snapshots.firstNotNullOfOrNull { it.sohPercent })
            ?.takeIf { it in SOH_RANGE }?.roundToInt()
        val covered = PackCapacity.tripSocCovered(recent, nominal)
        return BatteryHealth.report(
            capacity = capacity,
            nominalKwh = nominal,
            carSohPercent = soh,
            cellDeltaMv = recentMedian(days, nowMs) { it.cellMv }?.first?.roundToInt(),
        ).copy(
            yearChangePercent = yearChange(trips, nominal, nowMs),
            // Never "100% done" next to a figure that is still missing.
            progressPercent = (covered * 100 / PackCapacity.MIN_TOTAL_SOC)
                .coerceIn(0, if (capacity?.source == CapacitySource.TRIPS) 100 else MAX_PENDING_PERCENT),
        )
    }

    private fun fromCarEnergy(days: List<BatteryDailyLog.Day>, nowMs: Long): MeasuredCapacity? =
        recentMedian(days, nowMs) { it.fullKwh }
            ?.let { (kwh, n) -> MeasuredCapacity(kwh, CapacitySource.CAR_ENERGY, n) }

    /** Median of the last month's daily averages and their count; null under [MIN_DAYS] days. */
    private fun recentMedian(
        days: List<BatteryDailyLog.Day>,
        nowMs: Long,
        value: (BatteryDailyLog.Day) -> Double?,
    ): Pair<Double, Int>? {
        val from = nowMs / DAY_MS - MEDIAN_DAYS
        val values = days.filter { it.epochDay > from }.mapNotNull(value).sorted()
        return if (values.size >= MIN_DAYS) values[values.size / 2] to values.size else null
    }

    /** The same weeks a year apart, so summer is never compared with winter. */
    private fun yearChange(trips: List<TripEntity>, nominal: Double, nowMs: Long): Double? {
        val now = PackCapacity.fromTrips(trips.between(nowMs - SEASON_DAYS * DAY_MS, nowMs), nominal) ?: return null
        val thenEnd = nowMs - YEAR_DAYS * DAY_MS
        val then = PackCapacity.fromTrips(trips.between(thenEnd - SEASON_DAYS * DAY_MS, thenEnd), nominal) ?: return null
        return (now.kwh / then.kwh - 1.0) * 100.0
    }

    private fun List<TripEntity>.between(from: Long, to: Long) = filter { it.startTs in from..to }

    private companion object {
        const val DAY_MS = BatteryDailyLog.DAY_MS
        const val WINDOW_DAYS = 180
        const val SEASON_DAYS = 90
        const val YEAR_DAYS = 365
        const val MEDIAN_DAYS = 30
        const val MIN_DAYS = 3
        const val MAX_PENDING_PERCENT = 99
        val SOH_RANGE = 50.0..100.0
    }
}
