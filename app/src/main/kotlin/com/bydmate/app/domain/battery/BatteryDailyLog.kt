package com.bydmate.app.domain.battery

import android.content.Context
import com.bydmate.app.data.remote.DiParsData
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.abs

/**
 * One line per day with the averages the battery health card needs: the cell difference and the
 * full-pack energy the battery itself implies. Both are taken only while they mean something,
 * with little current and in the middle of the charge range.
 *
 * A preferences file and not a table: the database schema is upstream's.
 */
@Singleton
class BatteryDailyLog @Inject constructor(@ApplicationContext context: Context) {

    data class Day(
        val epochDay: Long,
        val cellSamples: Int = 0,
        val cellSumMv: Double = 0.0,
        val fullSamples: Int = 0,
        val fullSumKwh: Double = 0.0,
    ) {
        val cellMv: Double? get() = if (cellSamples > 0) cellSumMv / cellSamples else null
        val fullKwh: Double? get() = if (fullSamples > 0) fullSumKwh / fullSamples else null
    }

    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private var lastSampleMs: Long? = null

    @Synchronized
    fun onSample(data: DiParsData, nowMs: Long) {
        if (lastSampleMs?.let { nowMs - it in 0 until SAMPLE_EVERY_MS } == true) return
        val cellMv = cellDeltaMv(data)
        val fullKwh = fullKwh(data)
        if (cellMv == null && fullKwh == null) return
        lastSampleMs = nowMs
        val today = nowMs / DAY_MS
        val days = days()
        val old = days.lastOrNull { it.epochDay == today } ?: Day(today)
        val updated = old.copy(
            cellSamples = old.cellSamples + if (cellMv != null) 1 else 0,
            cellSumMv = old.cellSumMv + (cellMv ?: 0.0),
            fullSamples = old.fullSamples + if (fullKwh != null) 1 else 0,
            fullSumKwh = old.fullSumKwh + (fullKwh ?: 0.0),
        )
        val kept = days.filter { it.epochDay != today && it.epochDay > today - KEEP_DAYS } + updated
        prefs.edit().putString(KEY_DAYS, kept.joinToString(";") { it.line() }).apply()
    }

    /** Oldest first; a damaged line is skipped. */
    fun days(): List<Day> = prefs.getString(KEY_DAYS, null).orEmpty().split(';').mapNotNull { parse(it) }

    private fun Day.line() = "$epochDay,$cellSamples,$cellSumMv,$fullSamples,$fullSumKwh"

    private fun parse(line: String): Day? {
        val f = line.split(',')
        if (f.size != FIELDS) return null
        return runCatching { Day(f[0].toLong(), f[1].toInt(), f[2].toDouble(), f[3].toInt(), f[4].toDouble()) }.getOrNull()
    }

    companion object {
        const val PREFS_NAME = "bydmate_battery_daily"
        const val DAY_MS = 86_400_000L
        private const val KEY_DAYS = "days"
        private const val FIELDS = 5
        private const val KEEP_DAYS = 400
        private const val SAMPLE_EVERY_MS = 60_000L
        private const val QUIET_KW = 5.0
        private const val MIN_CELL_TEMP_C = 5
        private const val MAX_CELL_DELTA_MV = 1000.0
        private val CELL_SOC = 20..80
        private val FULL_SOC = 30..95
        private val PACK_KWH = 5.0..200.0

        internal fun cellDeltaMv(d: DiParsData): Double? {
            val soc = d.soc ?: return null
            val max = d.maxCellVoltage ?: return null
            val min = d.minCellVoltage ?: return null
            val cold = (d.avgBatTemp ?: MIN_CELL_TEMP_C) < MIN_CELL_TEMP_C
            if (soc !in CELL_SOC || cold || !isQuiet(d)) return null
            return ((max - min) * 1000.0).takeIf { min > 0.0 && it in 0.0..MAX_CELL_DELTA_MV }
        }

        internal fun fullKwh(d: DiParsData): Double? {
            val soc = d.soc?.takeIf { it in FULL_SOC } ?: return null
            val remain = d.batteryRemainKwh ?: return null
            return (remain / soc * 100.0).takeIf { it in PACK_KWH }
        }

        /** Under load a weaker cell sags more: that shows the load, not the balance. */
        private fun isQuiet(d: DiParsData): Boolean {
            val kw = d.batteryPowerW?.div(1000.0) ?: d.power ?: return false
            return abs(kw) < QUIET_KW
        }
    }
}
