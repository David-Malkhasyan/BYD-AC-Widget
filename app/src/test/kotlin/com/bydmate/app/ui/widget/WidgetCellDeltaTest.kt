package com.bydmate.app.ui.widget

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class WidgetCellDeltaTest {

    @Test
    fun `delta is max minus min in whole millivolts`() {
        assertEquals(12, widgetCellDeltaMv(minV = 3.301, maxV = 3.313))
        assertEquals(0, widgetCellDeltaMv(minV = 3.3, maxV = 3.3))
    }

    @Test
    fun `no delta until both ends are known`() {
        assertNull(widgetCellDeltaMv(minV = null, maxV = 3.313))
        assertNull(widgetCellDeltaMv(minV = 3.301, maxV = null))
    }
}
