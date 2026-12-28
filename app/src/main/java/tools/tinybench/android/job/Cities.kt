package tools.tinybench.android.job

import android.icu.text.TimeZoneNames
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import tools.tinybench.android.core.ZoneTimes

/** The city of a time zone, as Android calls it in this language: "Londres" for "Europe/London". */
object Cities {
    private val known = ConcurrentHashMap<Pair<Locale, String>, String>()

    fun name(zone: String, locale: Locale): String =
        if (locale.language == "en" || '/' !in zone) ZoneTimes.city(zone)
        else known.getOrPut(locale to zone) { TimeZoneNames.getInstance(locale).getExemplarLocationName(zone)?.takeIf { it.isNotBlank() } ?: ZoneTimes.city(zone) }
}
