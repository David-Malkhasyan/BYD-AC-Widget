package com.bydmate.app.domain.battery

import com.bydmate.app.domain.battery.BatteryHealthReport.Reason
import com.bydmate.app.domain.battery.BatteryHealthReport.Verdict
import org.junit.Assert.assertEquals
import org.junit.Test

class BatteryHealthTest {

    private fun report(kwh: Double?, soh: Int? = null, cellMv: Int? = null) = BatteryHealth.report(
        kwh?.let { MeasuredCapacity(it, CapacitySource.TRIPS, 10) }, nominalKwh = 100.0, carSohPercent = soh, cellDeltaMv = cellMv,
    )

    @Test
    fun `the measured capacity decides the verdict`() {
        val cases = listOf(
            104.0 to Verdict.GOOD, 90.0 to Verdict.GOOD, 89.0 to Verdict.FAIR, 80.0 to Verdict.FAIR,
            79.0 to Verdict.POOR, 50.0 to Verdict.POOR, 49.0 to Verdict.CHECK_CAPACITY, 111.0 to Verdict.CHECK_CAPACITY,
        )
        for ((kwh, verdict) in cases) assertEquals("$kwh", verdict, report(kwh).verdict)
        assertEquals("never above a new battery", 100, report(104.0).percent)
    }

    @Test
    fun `a measurement far from the car's own estimate asks to check the setting`() {
        assertEquals(Verdict.CHECK_CAPACITY, report(75.0, soh = 98).verdict)
        assertEquals(Verdict.FAIR, report(86.0, soh = 98).verdict)
        assertEquals(Verdict.POOR, report(75.0, soh = 78).verdict)
    }

    @Test
    fun `without a measurement the car's estimate stands in`() {
        assertEquals(Verdict.COLLECTING, report(null).verdict)
        assertEquals(Verdict.GOOD, report(null, soh = 97).verdict)
        assertEquals(97, report(null, soh = 97).percent)
    }

    @Test
    fun `uneven cells lower the verdict and become its reason`() {
        assertEquals(Verdict.GOOD to Reason.CAPACITY, report(95.0, cellMv = 49).let { it.verdict to it.reason })
        assertEquals(Verdict.FAIR to Reason.CELLS, report(95.0, cellMv = 50).let { it.verdict to it.reason })
        assertEquals(Verdict.POOR to Reason.CELLS, report(null, cellMv = 90).let { it.verdict to it.reason })
        assertEquals(Verdict.POOR to Reason.CAPACITY, report(70.0, cellMv = 60).let { it.verdict to it.reason })
        assertEquals("good cells alone prove nothing", Verdict.COLLECTING, report(null, cellMv = 10).verdict)
    }
}
