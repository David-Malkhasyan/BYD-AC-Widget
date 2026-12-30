package com.bydmate.app.ui.tech

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bydmate.app.R
import com.bydmate.app.domain.battery.BatteryHealthReport
import com.bydmate.app.domain.battery.BatteryHealthReport.Reason
import com.bydmate.app.domain.battery.BatteryHealthReport.Verdict
import com.bydmate.app.domain.battery.CapacitySource
import com.bydmate.app.ui.components.HelpIcon
import com.bydmate.app.ui.theme.AccentGreen
import com.bydmate.app.ui.theme.CardSurface
import com.bydmate.app.ui.theme.SocRed
import com.bydmate.app.ui.theme.SocYellow
import com.bydmate.app.ui.theme.TextMuted
import com.bydmate.app.ui.theme.TextPrimary
import com.bydmate.app.ui.theme.TextSecondary

/** The verdict across the top of the screen: words on the left, the numbers behind them on the right. */
@Composable
internal fun BatteryHealthCard(report: BatteryHealthReport, openHint: String?, onHint: (String) -> Unit) {
    val color = verdictColor(report.verdict)
    Card(
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = CardSurface),
        border = BorderStroke(1.dp, color.copy(alpha = 0.5f)),
        modifier = Modifier.fillMaxWidth().padding(bottom = 10.dp),
    ) {
        Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(24.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        SectionHeader(stringResource(R.string.health_title))
                        HelpIcon { onHint(HINT_KEY) }
                    }
                    Text(stringResource(verdictTitle(report)), color = color, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                    Text(verdictText(report), color = TextSecondary, fontSize = 12.sp, lineHeight = 16.sp)
                    basisText(report)?.let { Text(it, color = TextMuted, fontSize = 10.sp) }
                }
                Column(modifier = Modifier.weight(1f)) { HealthRows(report) }
            }
            Hint(openHint, HINT_KEY, R.string.health_hint)
        }
    }
}

@Composable
private fun HealthRows(report: BatteryHealthReport) {
    TechRow(
        stringResource(R.string.health_label_capacity),
        report.capacity?.let { stringResource(R.string.health_value_capacity, it.kwh, report.nominalKwh) } ?: DASH,
    )
    TechRow(stringResource(R.string.health_label_car), report.carSohPercent?.let { "$it%" } ?: DASH)
    TechRow(
        stringResource(R.string.health_label_cells),
        report.cellDeltaMv?.let { stringResource(R.string.tech_value_mv, it) } ?: DASH,
    )
    report.yearChangePercent?.let {
        TechRow(stringResource(R.string.health_label_year), stringResource(R.string.health_value_year, it))
    }
}

private const val HINT_KEY = "health"

private fun verdictColor(verdict: Verdict): Color = when (verdict) {
    Verdict.GOOD -> AccentGreen
    Verdict.FAIR, Verdict.CHECK_CAPACITY -> SocYellow
    Verdict.POOR -> SocRed
    Verdict.COLLECTING -> TextPrimary
}

internal fun verdictTitle(report: BatteryHealthReport): Int = when (report.verdict) {
    Verdict.GOOD -> R.string.health_good
    Verdict.FAIR -> if (report.reason == Reason.CELLS) R.string.health_fair_cells else R.string.health_fair
    Verdict.POOR -> R.string.health_poor
    Verdict.CHECK_CAPACITY -> R.string.health_check
    Verdict.COLLECTING -> R.string.health_collecting
}

@Composable
private fun verdictText(report: BatteryHealthReport): String {
    val percent = report.percent ?: 0
    val cells = report.cellDeltaMv ?: 0
    val byCells = report.reason == Reason.CELLS
    return when (report.verdict) {
        Verdict.GOOD -> stringResource(R.string.health_good_text, percent)
        Verdict.FAIR ->
            if (byCells) stringResource(R.string.health_fair_cells_text, cells)
            else stringResource(R.string.health_fair_text, percent)
        Verdict.POOR ->
            if (byCells) stringResource(R.string.health_poor_cells_text, cells)
            else stringResource(R.string.health_poor_text, percent)
        Verdict.CHECK_CAPACITY -> stringResource(R.string.health_check_text, report.nominalKwh)
        Verdict.COLLECTING -> stringResource(R.string.health_collecting_text, report.progressPercent)
    }
}

/** What the percentage rests on. */
@Composable
private fun basisText(report: BatteryHealthReport): String? {
    val n = report.capacity?.samples ?: 0
    return when (report.capacity?.source) {
        CapacitySource.TRIPS -> stringResource(R.string.health_basis_trips, n)
        CapacitySource.CHARGES -> stringResource(R.string.health_basis_charges, n)
        CapacitySource.CAR_ENERGY -> stringResource(R.string.health_basis_energy, n)
        null -> report.carSohPercent?.let { stringResource(R.string.health_basis_soh, report.progressPercent) }
    }
}
