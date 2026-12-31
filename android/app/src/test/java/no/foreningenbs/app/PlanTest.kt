package no.foreningenbs.app

import java.time.LocalDateTime
import org.junit.Assert.assertEquals
import org.junit.Test

class PlanTest {
    private val breakfast = Meal("breakfast", "Frokost", "07:15", "09:30", "10:00")
    private val dinner = Meal("dinner", "Middag", "15:00", "17:30", "18:00")
    private val supper = Meal("supper", "Kveldsmat", "19:30", "20:30", "21:00")
    private val packed = Meal("packed", "Matpakkestasjon", "15:00", "17:30", "18:00")
    private val uka = Event("UKA", from = "2027-01-07", to = "2027-01-09")

    private fun day(date: String, meals: List<Meal>, dish: String? = null, text: String = "", events: List<Event> = emptyList()) =
        Day(date, meals, listOfNotNull(dish), text, events)

    private val week = Plan(
        listOf(
            day("2027-01-06", listOf(breakfast, dinner, supper), "Tartiflett"),
            day("2027-01-07", listOf(breakfast, dinner, supper), "Pølse", events = listOf(uka)),
            day("2027-01-08", listOf(breakfast, dinner, packed), "Laksa", events = listOf(uka)),
            day("2027-01-09", emptyList(), text = "God jul", events = listOf(uka)),
            day("2027-01-10", emptyList()),
            day("2027-01-11", listOf(breakfast, dinner), "Lasagne"),
        ),
    )

    private fun at(time: String) = LocalDateTime.parse(time)

    private fun check(time: String, label: String, dish: String, status: String, short: String) {
        val kitchen = week.kitchen(at(time))!!
        assertEquals(listOf(label, dish, status, short), listOf(kitchen.label, kitchen.dish, kitchen.status, kitchen.short))
    }

    @Test
    fun kitchenThroughTheWeek() {
        check("2027-01-06T08:00", "Middag i dag", "Tartiflett", "Frokost til 09.30. Matsalen stenger 10.00", "15.00–17.30, stenger 18.00")
        check("2027-01-06T12:00", "Middag i dag", "Tartiflett", "Middag fra 15.00 til 17.30", "15.00–17.30, stenger 18.00")
        check("2027-01-06T16:40", "Middag nå", "Tartiflett", "Serveres til 17.30. Matsalen stenger 18.00", "Til 17.30, stenger 18.00")
        check("2027-01-06T17:45", "Middag i dag", "Tartiflett", "Matsalen stenger 18.00", "Stenger 18.00")
        check("2027-01-06T18:30", "Middag i morgen", "Pølse", "Kveldsmat fra 19.30 til 20.30", "15.00–17.30")
        check("2027-01-06T22:00", "Middag i morgen", "Pølse", "Frokost i morgen fra 07.15", "15.00–17.30")
        check("2027-01-08T19:00", "Kjøkkenet", "Stengt", "Åpner mandag 07.15", "Åpner mandag 07.15")
        check("2027-01-10T12:00", "Kjøkkenet", "Stengt", "Åpner i morgen 07.15", "Åpner i morgen 07.15")
    }

    @Test
    fun longEventIsListedOnce() {
        assertEquals(listOf(uka), week.events(at("2027-01-06T12:00")))
        assertEquals(listOf(uka), week.events(at("2027-01-08T12:00")))
        assertEquals("Torsdag", uka.at(at("2027-01-05T12:00")))
        assertEquals("Til i morgen", uka.at(at("2027-01-08T12:00")))
    }

    @Test
    fun remindersFollowTheKitchen() {
        val kinds = setOf(ReminderKind.Closing, ReminderKind.Dinner, ReminderKind.Event)
        val all = planReminders(week, emptyList(), at("2027-01-06T16:00"), kinds)
        assertEquals(
            listOf(
                "closing/2027-01-06", "event/2027-01-07/UKA", "dinner/2027-01-07", "closing/2027-01-07",
                "dinner/2027-01-08", "closing/2027-01-08", "dinner/2027-01-11", "closing/2027-01-11",
            ),
            all.map { it.id },
        )
        assertEquals(at("2027-01-06T17:00"), all.first().at)
    }

    @Test
    fun earlyEventsAreRemindedBeforeTheyStart() {
        fun time(start: String): LocalDateTime {
            val event = Event("Tur", from = "2027-01-06", to = "2027-01-06", time = start)
            val plan = Plan(listOf(day("2027-01-06", emptyList(), events = listOf(event))))
            return planReminders(plan, emptyList(), at("2027-01-06T06:00"), setOf(ReminderKind.Event)).single().at
        }
        assertEquals(at("2027-01-06T08:00"), time("09:00"))
        assertEquals(at("2027-01-06T12:00"), time("19:00"))
    }

    @Test
    fun laundryRemindersChangeAfterCheckIn() {
        val booking = Booking("nordfloy", "2027-01-07T18", machines = 2, dryers = 2, checkedIn = false)
        fun plan(booking: Booking) = planReminders(null, listOf(booking), at("2027-01-06T16:00"), setOf(ReminderKind.Laundry))
        assertEquals(
            listOf(at("2027-01-06T20:00"), at("2027-01-07T17:30"), at("2027-01-07T18:00")),
            plan(booking).map { it.at },
        )
        val after = plan(booking.copy(checkedIn = true)).single()
        assertEquals("Vasken er ferdig", after.title)
        assertEquals(at("2027-01-07T19:00"), after.at)
    }

    @Test
    fun lateReminderIsGoneAfterCheckInOrTooLate() {
        val booking = Booking("nordfloy", "2027-01-07T18", machines = 2, dryers = 2, checkedIn = false)
        fun due(booking: Booking, time: String) = planReminders(null, listOf(booking), at(time), setOf(ReminderKind.Laundry))
            .filter { it.at <= at(time) }.map { it.title }
        assertEquals(listOf("Vasketiden din er nå"), due(booking, "2027-01-07T18:03"))
        assertEquals(emptyList<String>(), due(booking.copy(checkedIn = true), "2027-01-07T18:03"))
        assertEquals(emptyList<String>(), due(booking, "2027-01-07T18:10"))
    }
}
