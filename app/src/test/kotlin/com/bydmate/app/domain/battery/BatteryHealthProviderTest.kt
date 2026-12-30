package com.bydmate.app.domain.battery

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.bydmate.app.data.local.dao.BatterySnapshotDao
import com.bydmate.app.data.local.dao.ChargeDao
import com.bydmate.app.data.local.dao.TripDao
import com.bydmate.app.data.local.entity.TripEntity
import com.bydmate.app.data.remote.diParsData
import com.bydmate.app.data.repository.SettingsRepository
import com.bydmate.app.data.trips.TripSource
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29])
class BatteryHealthProviderTest {

    private val context: Context get() = ApplicationProvider.getApplicationContext()
    private val day = BatteryDailyLog.DAY_MS
    private val now = 20_000 * day

    @Before fun clean() {
        context.getSharedPreferences(BatteryDailyLog.PREFS_NAME, Context.MODE_PRIVATE).edit().clear().commit()
    }

    private fun live(soc: Int = 50, deltaV: Double = 0.012, powerKw: Double = 1.0, remain: Double? = 35.0, temp: Int = 20) =
        diParsData(soc = soc).copy(
            minCellVoltage = 3.300, maxCellVoltage = 3.300 + deltaV, power = powerKw, batteryPowerW = null,
            batteryRemainKwh = remain, avgBatTemp = temp,
        )

    /** Twenty 10% trips a day apart that end at [end], off a pack of [packKwh]. */
    private fun trips(packKwh: Double, end: Long) = List(20) {
        TripEntity(startTs = end - it * day, kwhConsumed = packKwh / 10.0, socStart = 70, socEnd = 60, source = TripSource.ENERGYDATA)
    }

    private suspend fun compute(trips: List<TripEntity> = emptyList(), soh: Float? = null, log: BatteryDailyLog = BatteryDailyLog(context)): BatteryHealthReport? {
        val tripDao = mockk<TripDao> { coEvery { getAllSnapshot() } returns trips }
        val chargeDao = mockk<ChargeDao> { every { getAll() } returns flowOf(emptyList()) }
        val snapshots = mockk<BatterySnapshotDao> { every { getAll() } returns flowOf(emptyList()) }
        val settings = mockk<SettingsRepository> { coEvery { getBatteryCapacity() } returns 72.9 }
        return BatteryHealthProvider(tripDao, chargeDao, snapshots, settings, log).compute(soh, now)
    }

    @Test fun `with no history the card collects data`() = runTest {
        val report = compute()!!
        assertEquals(BatteryHealthReport.Verdict.COLLECTING, report.verdict)
        assertEquals(0, report.progressPercent)
    }

    @Test fun `trips a year apart give the yearly change`() = runTest {
        val report = compute(trips(68.0, now) + trips(70.0, now - 365 * day), soh = 96f)!!
        assertEquals(68.0, report.capacity!!.kwh, 0.01)
        assertEquals(-2.86, report.yearChangePercent!!, 0.01)
        assertEquals(BatteryHealthReport.Verdict.GOOD, report.verdict)
        assertNull(compute(trips(68.0, now))!!.yearChangePercent)
    }

    @Test fun `the daily log feeds the cell difference and the battery's own capacity`() = runTest {
        val log = BatteryDailyLog(context)
        for (d in 0L..2L) log.onSample(live(), now - d * day)
        val report = compute(log = BatteryDailyLog(context))!!
        assertEquals(12, report.cellDeltaMv)
        assertEquals(CapacitySource.CAR_ENERGY, report.capacity!!.source)
        assertEquals(70.0, report.capacity!!.kwh, 0.01)
    }

    @Test fun `the log takes a sample a minute and averages the day`() {
        val log = BatteryDailyLog(context)
        log.onSample(live(deltaV = 0.010), now)
        log.onSample(live(deltaV = 0.500), now + 1_000)
        log.onSample(live(deltaV = 0.020), now + 60_000)
        val only = log.days().single()
        assertEquals(2, only.cellSamples)
        assertEquals(15.0, only.cellMv!!, 0.01)
    }

    @Test fun `cells are read only at rest, warm and in the middle of the range`() {
        assertEquals(12.0, BatteryDailyLog.cellDeltaMv(live())!!, 0.01)
        for (bad in listOf(live(soc = 95), live(soc = 10), live(powerKw = 40.0), live(powerKw = -30.0), live(temp = -5))) {
            assertNull(BatteryDailyLog.cellDeltaMv(bad))
        }
        assertNull("a car that answers a flat zero", BatteryDailyLog.fullKwh(live(remain = 0.0)))
    }

    @Test fun `a damaged log is skipped and old days are dropped`() {
        val prefs = context.getSharedPreferences(BatteryDailyLog.PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit().putString("days", "junk;1,2;100,1,5.0,0,0.0").commit()
        val log = BatteryDailyLog(context)
        assertEquals(1, log.days().size)
        log.onSample(live(), now)
        assertTrue(log.days().all { it.epochDay == now / day })
    }
}
