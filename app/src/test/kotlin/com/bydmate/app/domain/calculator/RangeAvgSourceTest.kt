package com.bydmate.app.domain.calculator

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

class RangeAvgSourceTest {

    @Test fun `a plausible average passes through`() = runBlocking {
        assertEquals(15.7, RangeAvgSource(avgProvider = { 15.7 }).recentAvgConsumption(), 0.001)
    }

    @Test fun `an implausible average falls back to the constant`() = runBlocking {
        for (bad in listOf(5000.0, 0.0, -4.0, Double.NaN)) {
            val avg = RangeAvgSource(avgProvider = { bad }).recentAvgConsumption()
            assertEquals("avg $bad", RangeAvgSource.FALLBACK_KWH_PER_100KM, avg, 0.001)
        }
    }
}
