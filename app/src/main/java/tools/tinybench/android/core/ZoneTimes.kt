package tools.tinybench.android.core

import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.temporal.ChronoUnit
import java.util.Locale
import kotlin.math.abs

/** What time it is elsewhere. */
object ZoneTimes {
    /** Cities and UTC. The older names, such as EST, mean the same as one of these, and mislead. */
    val all: List<String> by lazy { (ZoneId.getAvailableZoneIds().filter { '/' in it && it.substringBefore('/') in PARTS } + "UTC").sorted() }
    private val PARTS = setOf("Africa", "America", "Antarctica", "Arctic", "Asia", "Atlantic", "Australia", "Europe", "Indian", "Pacific")

    fun usual(own: String) = listOf(own, "UTC", "America/Los_Angeles", "America/New_York", "Europe/London", "Asia/Kolkata", "Asia/Tokyo").distinct()

    fun city(zone: String) = zone.substringAfterLast('/').replace('_', ' ')
    /** "UTC+05:30". */
    fun offset(zone: String, at: Instant): String = ZoneId.of(zone).rules.getOffset(at).totalSeconds.let { "UTC%s%02d:%02d".format(Locale.ROOT, if (it < 0) "\u2212" else "+", abs(it) / 3600, abs(it) / 60 % 60) }
    /** How many days later it is there. */
    fun dayShift(from: String, to: String, at: Instant) = ChronoUnit.DAYS.between(at.atZone(ZoneId.of(from)).toLocalDate(), at.atZone(ZoneId.of(to)).toLocalDate()).toInt()

    enum class Fit { WORK, EDGE, NIGHT }
    /** If people are likely to be at work, awake or asleep. */
    fun fit(hour: Int) = when (hour) { in 9..16 -> Fit.WORK; in 7..20 -> Fit.EDGE; else -> Fit.NIGHT }

    fun isKnown(zone: String) = try { ZoneId.of(zone) !is ZoneOffset } catch (_: Exception) { false }
}
