package com.bydmate.app.ui.tech

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.bydmate.app.R
import com.bydmate.app.data.local.LocalePreferences
import com.bydmate.app.util.appLocalizedContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29])
class BatteryHealthI18nTest {
    private val ctx: Context get() = ApplicationProvider.getApplicationContext()

    private fun get(l: String, id: Int, vararg args: Any): String {
        LocalePreferences(ctx).setLanguage(l)
        val res = ctx.appLocalizedContext()
        return if (args.isEmpty()) res.getString(id) else res.getString(id, *args)
    }

    @Test fun `every text formats in every language`() {
        val percent = listOf(R.string.health_good_text, R.string.health_fair_text, R.string.health_poor_text, R.string.health_collecting_text, R.string.health_basis_soh)
        for (l in listOf("ru", "be", "en", "pl", "pt", "zh")) {
            for (id in percent) assertTrue(l, "93%" in get(l, id, 93) && "%%" !in get(l, id, 93))
            for (id in listOf(R.string.health_fair_cells_text, R.string.health_poor_cells_text)) assertTrue(l, "93" in get(l, id, 93))
            assertTrue(l, "100%" in get(l, R.string.health_fair_cells_text, 93))
            assertTrue(l, "72" in get(l, R.string.health_check_text, 72.9))
            assertTrue(l, "80-90%" in get(l, R.string.health_hint) && "%%" !in get(l, R.string.health_hint))
        }
        assertEquals("68.4 of 72.9 kWh", get("en", R.string.health_value_capacity, 68.4, 72.9))
        assertEquals("-2.9%", get("en", R.string.health_value_year, -2.86))
    }
}
