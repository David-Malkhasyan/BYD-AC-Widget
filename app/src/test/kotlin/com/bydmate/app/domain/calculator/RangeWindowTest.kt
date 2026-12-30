package com.bydmate.app.domain.calculator

import com.bydmate.app.data.local.entity.OdometerSampleEntity
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

/** The range estimate's consumption: the last 100 km, the newest 25 km counting for half. */
class RangeWindowTest {

    private val dao = FakeOdometerSampleDao()
    private val buffer = OdometerConsumptionBuffer(dao) { FALLBACK }
    private var km = 10_000.0
    private var kwh = 1_500.0
    private var ts = 0L

    private suspend fun row(session: Long) {
        dao.insert(OdometerSampleEntity(
            mileageKm = km, totalElecKwh = kwh, socPercent = 50, sessionId = session, timestamp = ts))
    }

    /** One trip in 1 km steps at 60 km/h. */
    private suspend fun trip(session: Long, distance: Int, per100: Double) {
        row(session)
        repeat(distance) {
            km += 1.0
            kwh += per100 / 100.0
            ts += 60_000L
            row(session)
        }
    }

    @Test fun `steady driving gives that consumption`() = runBlocking {
        trip(1, 120, 16.0)
        assertEquals(16.0, buffer.rangeAvgConsumption(), 0.01)
    }

    @Test fun `the newest 25 km make up half of a full window`() = runBlocking {
        trip(1, 75, 14.0)
        trip(2, 25, 22.0)
        assertEquals(18.0, buffer.rangeAvgConsumption(), 0.01)
    }

    @Test fun `a short thirsty trip weighs only its kilometres`() = runBlocking {
        trip(1, 97, 15.0)
        trip(2, 3, 25.0)
        // Full window 15.3, newest 25 km 16.2: a third of the way between them.
        assertEquals(15.6, buffer.rangeAvgConsumption(), 0.01)
    }

    @Test fun `energy spent between trips is left out`() = runBlocking {
        trip(1, 50, 16.0)
        kwh += 5.0
        trip(2, 50, 16.0)
        assertEquals(16.0, buffer.rangeAvgConsumption(), 0.01)
    }

    @Test fun `a long stop with the climate on is left out`() = runBlocking {
        trip(1, 60, 16.0)
        km += 0.1
        kwh += 0.4
        ts += 40 * 60_000L
        trip(1, 60, 16.0)
        assertEquals(16.0, buffer.rangeAvgConsumption(), 0.01)
    }

    @Test fun `energy given back downhill counts`() = runBlocking {
        repeat(5) {
            trip(1, 10, 30.0)
            trip(1, 10, -10.0)
        }
        assertEquals(10.0, buffer.rangeAvgConsumption(), 1.5)
    }

    @Test fun `a counter glitch is skipped`() = runBlocking {
        trip(1, 50, 16.0)
        km += 1.0
        kwh += 300.0
        ts += 60_000L
        trip(1, 50, 16.0)
        assertEquals(16.0, buffer.rangeAvgConsumption(), 0.01)
    }

    @Test fun `the fallback fills in until 25 km are driven`() = runBlocking {
        assertEquals(FALLBACK, buffer.rangeAvgConsumption(), 0.01)
        trip(1, 5, 28.0)
        // 5 of 25 km: a fifth of the way from 18 to 28.
        assertEquals(20.0, buffer.rangeAvgConsumption(), 0.01)
    }

    private companion object {
        const val FALLBACK = 18.0
    }
}
