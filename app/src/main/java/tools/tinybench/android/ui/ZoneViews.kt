package tools.tinybench.android.ui

import android.text.format.DateFormat
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.time.Duration
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.math.abs
import tools.tinybench.android.R
import tools.tinybench.android.core.ZoneTimes
import tools.tinybench.android.desk.DeskJob
import tools.tinybench.android.desk.TimeZones
import tools.tinybench.android.job.Cities

@Composable
private fun pattern(skeleton: String): DateTimeFormatter = LocalConfiguration.current.locales[0].let { DateTimeFormatter.ofPattern(DateFormat.getBestDateTimePattern(it, skeleton), it) }
private val hours @Composable get() = pattern(if (DateFormat.is24HourFormat(LocalContext.current)) "Hm" else "hm")

/** The same moment in each city. */
@Composable
fun ZoneRows(job: DeskJob, shown: TimeZones.Shown) = Column {
    val locale = LocalConfiguration.current.locales[0]
    Label(R.string.cities)
    val (time, day) = hours to pattern("EEEMMMd")
    for (zone in shown.cities) {
        val there = shown.at.atZone(ZoneId.of(zone))
        val shift = ZoneTimes.dayShift(shown.from, zone, shown.at)
        val city = Cities.name(zone, locale)
        Row(Modifier.fillMaxWidth().background(if (zone == shown.from) Theme.sunken else Theme.background).padding(vertical = 6.dp).testTag("zone-$zone"), Arrangement.spacedBy(4.dp), Alignment.CenterVertically) {
            Column(Modifier.weight(1f).padding(start = if (zone == shown.from) 8.dp else 0.dp)) {
                Text(city, style = Theme.bodyStrong, color = Theme.ink)
                Text(ZoneTimes.offset(zone, shown.at), style = Theme.small, color = Theme.muted)
            }
            Column(horizontalAlignment = Alignment.End) {
                Text(there.format(time), style = Theme.bodyStrong, color = Theme.ink)
                Text(there.format(day) + if (shift == 0) "" else " (${if (shift > 0) "+" else "\u2212"}${abs(shift)})", style = Theme.small, color = Theme.muted)
            }
            SymbolButton(R.drawable.ic_up, stringResource(R.string.use_as_source, city), enabled = zone != shown.from) { TimeZones.choose(job, zone) }
            SymbolButton(R.drawable.ic_close, stringResource(R.string.remove, city)) { TimeZones.remove(job, zone) }
        }
        Rule(1.dp, Theme.row)
    }
    Text(stringResource(R.string.cities_kept), Modifier.padding(top = 10.dp), style = Theme.small, color = Theme.muted)
}

/** The day in each city, next to each other, to find an hour that suits everyone. */
@Composable
fun ZonePlanner(job: DeskJob, shown: TimeZones.Shown) = Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
    if (shown.cities.isEmpty()) return@Column
    val locale = LocalConfiguration.current.locales[0]
    Label(R.string.meeting_planner)
    Text(stringResource(R.string.planner_hint), style = Theme.small, color = Theme.muted)
    val chosen = Duration.between(shown.midnight, shown.at).toHours().toInt()
    val spot = rememberScrollState()
    val density = LocalDensity.current
    LaunchedEffect(shown.from) { spot.scrollTo(with(density) { (CELL * (chosen - 3)).roundToPx() }.coerceAtLeast(0)) }
    Row(Modifier.testTag("planner")) {
        Column(Modifier.width(96.dp)) {
            for (zone in shown.cities) Box(Modifier.height(CELL).padding(end = 6.dp), Alignment.CenterStart) { Text(Cities.name(zone, locale), style = Theme.smallStrong, color = Theme.ink, maxLines = 1, overflow = TextOverflow.Ellipsis) }
        }
        Row(Modifier.horizontalScroll(spot)) {
            for (hour in 0..23) {
                val at = shown.midnight.plusSeconds(hour * 3600L)
                val isChosen = hour == chosen
                val spoken = shown.cities.joinToString { "${Cities.name(it, locale)} ${at.atZone(ZoneId.of(it)).hour}:00" }
                Column(
                    Modifier.testTag("hour-$hour").then(if (isChosen) Modifier.border(3.dp, Theme.ink) else Modifier)
                        .clickable(role = Role.Button) { TimeZones.chooseHour(job, at) }.semantics(mergeDescendants = true) { contentDescription = spoken },
                ) {
                    for (zone in shown.cities) {
                        val there = at.atZone(ZoneId.of(zone)).hour
                        val fit = ZoneTimes.fit(there)
                        Box(Modifier.size(CELL).padding(1.dp).background(when (fit) { ZoneTimes.Fit.WORK -> GOOD; ZoneTimes.Fit.EDGE -> FAIR; else -> Theme.sunken }), Alignment.Center) {
                            Text("$there", style = Theme.smallStrong, color = if (fit == ZoneTimes.Fit.NIGHT) Theme.muted else Color.Black)
                        }
                    }
                }
            }
        }
    }
}

private val CELL = 40.dp
private val GOOD = Color(0xFF8FD9A8)
private val FAIR = Color(0xFFF6D67A)
