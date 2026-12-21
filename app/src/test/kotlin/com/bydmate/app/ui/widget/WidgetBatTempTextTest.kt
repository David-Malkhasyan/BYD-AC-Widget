package com.bydmate.app.ui.widget

import org.junit.Assert.assertEquals
import org.junit.Test

class WidgetBatTempTextTest {

    @Test
    fun `the battery slot shows the coldest and the warmest cell apart`() {
        assertEquals("21°/25°", widgetBatTempText(min = 21, max = 25))
        assertEquals("-5°/-1°", widgetBatTempText(min = -5, max = -1))
    }

    @Test
    fun `equal ends still show both so the slot never looks like an average`() {
        assertEquals("23°/23°", widgetBatTempText(min = 23, max = 23))
    }

    @Test
    fun `one missing end shows the other alone, none shows a dash`() {
        assertEquals("21°", widgetBatTempText(min = 21, max = null))
        assertEquals("25°", widgetBatTempText(min = null, max = 25))
        assertEquals("—", widgetBatTempText(min = null, max = null))
    }
}
