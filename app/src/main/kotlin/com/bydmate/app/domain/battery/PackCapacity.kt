package com.bydmate.app.domain.battery

import com.bydmate.app.data.local.TripEnergySanity
import com.bydmate.app.data.local.entity.BatterySnapshotEntity
import com.bydmate.app.data.local.entity.ChargeEntity
import com.bydmate.app.data.local.entity.TripEntity
import com.bydmate.app.data.trips.TripSource
import kotlin.math.abs

/** Where a capacity figure comes from, best first. */
enum class CapacitySource { TRIPS, CHARGES, CAR_ENERGY }

data class MeasuredCapacity(val kwh: Double, val source: CapacitySource, val samples: Int)

/**
 * The pack's real capacity: energy that went through it divided by the SOC it moved.
 *
 * Only energy the car counted itself is used. Where the app had no counter it stored
 * SOC x the capacity from settings, and dividing that by SOC again returns the setting, so such
 * trips and charges are left out here.
 */
object PackCapacity {

    /** SOC percent that must be covered before a figure is shown. */
    const val MIN_TOTAL_SOC = 100

    private const val CHUNK_SOC = 10
    private const val MIN_CHUNKS = 8
    private const val MIN_CHARGES = 3
    private const val MIN_CHARGE_SOC = 20
    private const val TOP_SOC = 98
    private const val LOW_SOC = 10
    private const val MIN_TEMP_C = 0
    private const val OUTLIER_SHARE = 0.20
    private const val SAME_KWH = 1e-6
    private const val CIRCULAR_MIN_TRIPS = 3
    private const val CIRCULAR_SHARE = 0.3
    private val PLAUSIBLE = 0.4..1.6
    private val COUNTER_SOURCES = setOf("autoservice_cap_delta", "autoservice_cap_session")

    private data class Sample(val kwh: Double, val soc: Int) {
        val capacity: Double get() = kwh / soc * 100.0
    }

    /** Null until enough driving is logged; [tripSocCovered] tells how far along that is. */
    fun fromTrips(trips: List<TripEntity>, nominalKwh: Double): MeasuredCapacity? =
        robust(chunks(usable(trips, nominalKwh)), nominalKwh, MIN_CHUNKS)
            ?.let { (kwh, n) -> MeasuredCapacity(kwh, CapacitySource.TRIPS, n) }

    fun tripSocCovered(trips: List<TripEntity>, nominalKwh: Double): Int =
        chunks(usable(trips, nominalKwh)).sumOf { it.soc }

    fun fromCharges(
        snapshots: List<BatterySnapshotEntity>,
        charges: List<ChargeEntity>,
        nominalKwh: Double,
    ): MeasuredCapacity? {
        val counted = charges.filter { it.detectionSource in COUNTER_SOURCES }.map { it.id }.toSet()
        val samples = snapshots
            .filter { it.chargeId in counted && it.socEnd - it.socStart >= MIN_CHARGE_SOC }
            .map { Sample(it.kwhCharged, it.socEnd - it.socStart) }
        return robust(samples, nominalKwh, MIN_CHARGES)
            ?.let { (kwh, n) -> MeasuredCapacity(kwh, CapacitySource.CHARGES, n) }
    }

    /**
     * Trips that say something about the pack. The first percent below 100 lasts longer than
     * the rest and the last ones above empty shorter, frost lowers what the pack gives, and on
     * a hybrid the engine charges it on the way.
     */
    private fun usable(trips: List<TripEntity>, nominalKwh: Double): List<TripEntity> {
        val measured = trips.filter { isMeasured(it) && !equalsSetting(it, nominalKwh) }
        val circular = circularCapacities(measured)
        return measured.filterNot { it.source != TripSource.ENERGYDATA && capacityKey(it) in circular }
            .sortedBy { it.startTs }
    }

    private fun isMeasured(t: TripEntity): Boolean {
        val start = t.socStart ?: return false
        val end = t.socEnd ?: return false
        val kwh = t.kwhConsumed ?: return false
        val inBand = start <= TOP_SOC && end >= LOW_SOC && start - end >= -1
        val warm = (t.exteriorTemp ?: MIN_TEMP_C) >= MIN_TEMP_C
        val engineRan = (t.fuelLiters ?: 0.0) > 0.0 || (t.hevKm ?: 0.0) > 0.0
        return kwh >= 0.0 && inBand && warm && !engineRan
    }

    private fun equalsSetting(t: TripEntity, nominalKwh: Double): Boolean {
        val estimate = TripEnergySanity.socEstimate(t.socStart, t.socEnd, nominalKwh) ?: return false
        return abs(estimate - (t.kwhConsumed ?: 0.0)) < SAME_KWH
    }

    /** The setting may have been different back then: one exact figure on many trips is a setting too. */
    private fun circularCapacities(trips: List<TripEntity>): Set<Long> {
        val keys = trips.filter { it.source != TripSource.ENERGYDATA }.mapNotNull { capacityKey(it) }
        return keys.groupingBy { it }.eachCount()
            .filterValues { it >= CIRCULAR_MIN_TRIPS && it >= keys.size * CIRCULAR_SHARE }.keys
    }

    private fun capacityKey(t: TripEntity): Long? {
        val soc = (t.socStart ?: return null) - (t.socEnd ?: return null)
        val kwh = t.kwhConsumed ?: return null
        return if (soc > 0) Math.round(kwh / soc * 1e8) else null
    }

    /** SOC is a whole number, so one 3% trip may be off by a third: short trips are added up first. */
    private fun chunks(trips: List<TripEntity>): List<Sample> {
        val out = mutableListOf<Sample>()
        var kwh = 0.0
        var soc = 0
        for (t in trips) {
            kwh += t.kwhConsumed ?: 0.0
            soc += (t.socStart ?: 0) - (t.socEnd ?: 0)
            if (soc >= CHUNK_SOC) {
                out += Sample(kwh, soc)
                kwh = 0.0
                soc = 0
            }
        }
        return out
    }

    /** Total energy over total SOC of the samples near their weighted median. */
    private fun robust(samples: List<Sample>, nominalKwh: Double, minSamples: Int): Pair<Double, Int>? {
        val sane = samples.filter { it.capacity / nominalKwh in PLAUSIBLE }.sortedBy { it.capacity }
        if (sane.isEmpty()) return null
        val half = sane.sumOf { it.soc } / 2.0
        var seen = 0
        val median = sane.first { seen += it.soc; seen >= half }.capacity
        val kept = sane.filter { abs(it.capacity - median) <= OUTLIER_SHARE * median }
        val soc = kept.sumOf { it.soc }
        if (kept.size < minSamples || soc < MIN_TOTAL_SOC) return null
        return kept.sumOf { it.kwh } / soc * 100.0 to kept.size
    }
}
