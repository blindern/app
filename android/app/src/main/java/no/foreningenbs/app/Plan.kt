package no.foreningenbs.app

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import kotlinx.serialization.Serializable

@Serializable
data class Meal(val kind: String, val name: String, val from: String, val to: String, val closes: String) {
    val isDinner get() = kind == "dinner"

    /** Packed food is handed out during dinner. */
    val isInHall get() = kind != "packed"
    val hours get() = "${from.asClock}–${to.asClock}"
}

@Serializable
data class Event(
    val title: String,
    val place: String? = null,
    val info: String? = null,
    val from: String,
    val to: String,
    val time: String? = null,
    val endTime: String? = null,
) {
    val end: LocalDateTime get() = LocalDate.parse(to).atTime(endTime?.let(LocalTime::parse) ?: LocalTime.MAX)
    fun isOver(now: LocalDateTime) = now >= end

    fun at(now: LocalDateTime): String {
        val today = now.toLocalDate()
        if (from < today.toString()) return "Til ${LocalDate.parse(to).relativeTo(today)}"
        val day = LocalDate.parse(from).relativeTo(today).capitalized()
        return if (time == null) day else "$day ${time.asClock}"
    }
}

@Serializable
data class Day(
    val date: String,
    val meals: List<Meal>,
    val dishes: List<String>,
    val text: String,
    val events: List<Event>,
) {
    val day: LocalDate get() = LocalDate.parse(date)
    val dinner get() = meals.find { it.isDinner }
    val dish get() = if (dishes.isEmpty()) "Ikke på menyen ennå" else dishes.joinToString()

    fun time(clock: String): LocalDateTime = day.atTime(LocalTime.parse(clock))

    /** Only the first day, so that a long event isn't repeated every day. */
    fun newEvents(today: String) = events.filter { maxOf(it.from, today) == date }
}

/** The regular hours for some kind of day. */
@Serializable
data class Hours(val days: String, val meals: List<Meal>)

@Serializable
data class Plan(val days: List<Day>, val hours: List<Hours> = emptyList()) {
    /** Each event once, on its first day, or today when it is already running. */
    fun events(now: LocalDateTime): List<Event> {
        val today = now.toLocalDate().toString()
        return days.filter { it.date >= today }.flatMap { it.newEvents(today) }.filterNot { it.isOver(now) }
    }

    /** The next time something shown to the user changes. */
    fun nextChange(now: LocalDateTime): LocalDateTime? = days
        .flatMap { day -> listOf(day.time("00:00")) + day.meals.map { day.time(it.closes) } + day.events.map { it.end } }
        .filter { it > now }
        .minOrNull()
}

/** The next dinner. The hours are the regular ones, so it can't say that something is open right now. */
data class Kitchen(
    val label: String,
    val dish: String,
    val detail: String,
    val status: String,
    val today: Day,
)

fun Plan.kitchen(now: LocalDateTime): Kitchen? {
    val date = now.toLocalDate()
    val today = days.find { it.date == date.toString() } ?: return null
    val later = days.filter { it.date > today.date }
    val nextOpen = later.find { it.meals.isNotEmpty() }
    val isOver = today.meals.all { now >= today.time(it.closes) }

    if (today.meals.isEmpty() || (isOver && nextOpen?.day != date.plusDays(1))) {
        val status = nextOpen?.let { "Åpner igjen ${it.day.relativeTo(date)}" }.orEmpty()
        return Kitchen("Kjøkkenet", "Stengt", today.text, status, today)
    }
    val next = (listOf(today) + later).find { day -> day.dinner?.let { now < day.time(it.closes) } == true }
    val dinner = next?.dinner ?: return Kitchen("Middag", "Ikke på menyen ennå", "", "", today)
    return Kitchen("Middag ${next.day.relativeTo(date)}", next.dish, next.text, "Vanligvis ${dinner.hours}", today)
}
