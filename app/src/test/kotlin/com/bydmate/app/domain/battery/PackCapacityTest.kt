package com.bydmate.app.domain.battery

import com.bydmate.app.data.local.entity.BatterySnapshotEntity
import com.bydmate.app.data.local.entity.ChargeEntity
import com.bydmate.app.data.local.entity.TripEntity
import com.bydmate.app.data.trips.TripSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import kotlin.random.Random

class PackCapacityTest {

    private fun trip(kwh: Double?, from: Int, to: Int, n: Int, source: String = TripSource.ENERGYDATA) =
        TripEntity(startTs = n * 1000L, kwhConsumed = kwh, socStart = from, socEnd = to, source = source)

    /** Short city trips off a pack of [packKwh], with the whole-number SOC the car shows. */
    private fun cityTrips(packKwh: Double, count: Int, seed: Int = 1): List<TripEntity> {
        val random = Random(seed)
        var soc = 90.0
        return List(count) { n ->
            if (soc < 25.0) soc = 90.0
            val kwh = random.nextDouble(0.3, 3.0)
            val from = soc
            soc -= kwh / packKwh * 100.0
            trip(kwh, from.toInt(), soc.toInt(), n)
        }
    }

    @Test
    fun `short trips measure a worn pack within two percent`() {
        for (seed in 1..20) {
            val result = PackCapacity.fromTrips(cityTrips(62.0, 200, seed), nominalKwh = 72.9)!!
            assertEquals("seed $seed", 62.0, result.kwh, 1.3)
            assertEquals(CapacitySource.TRIPS, result.source)
        }
    }

    @Test
    fun `too little driving gives no figure but shows progress`() {
        val trips = cityTrips(62.0, 15)
        assertNull(PackCapacity.fromTrips(trips, 72.9))
        assertEquals(true, PackCapacity.tripSocCovered(trips, 72.9) in 10..60)
    }

    /** Energy the app derived from the setting would only return the setting. */
    @Test
    fun `trips computed from the capacity setting are not a measurement`() {
        val current = List(30) { trip((5 + it % 7) / 100.0 * 72.9, 80, 75 - it % 7, it, TripSource.NATIVE_POLLING) }
        assertNull(PackCapacity.fromTrips(current, 72.9))
        assertNull("the setting was changed later", PackCapacity.fromTrips(current, 60.0))
    }

    @Test
    fun `trips that would skew the figure are left out`() {
        val good = cityTrips(70.0, 200)
        val expected = PackCapacity.fromTrips(good, 72.9)
        val skewed = List(40) { trip(9.0, 100, 95, 1000 + it) } +
            List(40) { trip(3.0, 60, 50, 2000 + it).copy(exteriorTemp = -12) } +
            List(40) { trip(5.0, 60, 50, 3000 + it).copy(fuelLiters = 1.0) } +
            List(40) { trip(null, 60, 50, 4000 + it) }
        assertEquals(expected, PackCapacity.fromTrips(good + skewed, 72.9))
    }

    @Test
    fun `a few broken records do not move the result`() {
        val broken = List(5) { trip(30.0, 60, 40, 500 + it) }
        val result = PackCapacity.fromTrips(cityTrips(70.0, 300) + broken, 72.9)!!
        assertEquals(70.0, result.kwh, 1.5)
    }

    @Test
    fun `only charges metered by the car count`() {
        fun charge(id: Long, source: String) = ChargeEntity(id = id, startTs = id, detectionSource = source)
        fun snap(id: Long, kwh: Double, from: Int = 30, to: Int = 80) =
            BatterySnapshotEntity(timestamp = id, socStart = from, socEnd = to, kwhCharged = kwh, chargeId = id)
        val snaps = listOf(snap(1, 33.0), snap(2, 33.5), snap(3, 34.0), snap(4, 36.45), snap(5, 5.0, 70, 78))
        val metered = listOf(1L, 2L, 3L, 5L).map { charge(it, "autoservice_cap_delta") }
        val result = PackCapacity.fromCharges(snaps, metered + charge(4, "autoservice_soc_estimate"), 72.9)
        assertNotNull(result)
        assertEquals(67.0, result!!.kwh, 1e-9)
        assertEquals(3, result.samples)
        assertNull(PackCapacity.fromCharges(snaps, snaps.map { charge(it.id, "autoservice_soc_fallback") }, 72.9))
    }
}
