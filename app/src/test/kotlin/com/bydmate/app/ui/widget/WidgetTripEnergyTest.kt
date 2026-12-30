package com.bydmate.app.ui.widget

import android.content.Context
import com.bydmate.app.R
import com.bydmate.app.service.TrackingService
import io.mockk.every
import io.mockk.mockk
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.util.Locale

class WidgetTripEnergyTest {

    private val context = mockk<Context>().also { ctx ->
        fun stub(id: Int, format: String) {
            every { ctx.getString(id, *anyVararg()) } answers {
                String.format(Locale.US, format, *secondArg<Array<Any>>())
            }
        }
        stub(R.string.widget_trip_kwh_value, "%1$.1fkWh")
        stub(R.string.widget_trip_km_value, "%1$.1f km")
        stub(R.string.widget_trip_km_whole, "%1$.0f km")
    }

    @Test
    fun `energy and battery percent are joined with a slash`() {
        assertEquals("2.0kWh/3%", widgetTripEnergyText(context, kwh = 2.0, socUsed = 3))
        assertEquals("0.0kWh/0%", widgetTripEnergyText(context, kwh = 0.0, socUsed = 0))
    }

    @Test
    fun `a missing part is left out`() {
        assertEquals("2.0kWh", widgetTripEnergyText(context, kwh = 2.0, socUsed = null))
        assertEquals("3%", widgetTripEnergyText(context, kwh = null, socUsed = 3))
        assertEquals("—", widgetTripEnergyText(context, kwh = null, socUsed = null))
    }

    @Test
    fun `trip distance drops tenths from 100 km on`() {
        assertEquals("2.5 km", widgetTripKmText(context, 2.5))
        assertEquals("99.9 km", widgetTripKmText(context, 99.9))
        assertEquals("100 km", widgetTripKmText(context, 99.97))
        assertEquals("—", widgetTripKmText(context, null))
    }

    @Test
    fun `battery percent used is start minus now`() {
        assertEquals(3, TrackingService.tripSocUsed(startSoc = 80, soc = 77))
        assertNull("charged above the start", TrackingService.tripSocUsed(startSoc = 80, soc = 85))
        assertNull(TrackingService.tripSocUsed(startSoc = null, soc = 77))
        assertNull(TrackingService.tripSocUsed(startSoc = 80, soc = null))
    }
}
