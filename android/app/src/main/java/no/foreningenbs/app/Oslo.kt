package no.foreningenbs.app

import androidx.core.content.edit
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale

/** The house runs on Oslo time and Norwegian text, wherever the phone is. */
val oslo: ZoneId = ZoneId.of("Europe/Oslo")
private val norwegian = Locale.forLanguageTag("nb-NO")

fun LocalDate.text(pattern: String): String = format(DateTimeFormatter.ofPattern(pattern, norwegian))
val LocalDate.weekday: String get() = text("EEE").removeSuffix(".")
val LocalDateTime.clock: String get() = format(DateTimeFormatter.ofPattern("HH.mm"))
val String.asClock: String get() = replace(':', '.')
fun String.capitalized() = replaceFirstChar { it.uppercase(norwegian) }

/** "i dag", "i morgen", "fredag", or "mandag 18. januar" when a week or more away. */
fun LocalDate.relativeTo(today: LocalDate): String = when (ChronoUnit.DAYS.between(today, this)) {
    0L -> "i dag"
    1L -> "i morgen"
    in 2..6 -> text("EEEE")
    else -> text("EEEE d. MMMM")
}

object Clock {
    /** The test server can run on another time than the phone. */
    var offset: Duration
        get() = if (BuildConfig.DEBUG) Duration.ofSeconds(Store.prefs.getLong("clockOffset", 0)) else Duration.ZERO
        set(value) = Store.prefs.edit { putLong("clockOffset", value.seconds) }

    fun now(): LocalDateTime = LocalDateTime.now(oslo) + offset
    fun onPhone(time: LocalDateTime): Long = (time - offset).atZone(oslo).toInstant().toEpochMilli()
}
