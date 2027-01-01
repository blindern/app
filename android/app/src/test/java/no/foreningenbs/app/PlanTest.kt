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

    private fun check(time: String, label: String, dish: String, status: String) {
        val kitchen = week.kitchen(at(time))!!
        assertEquals(listOf(label, dish, status), listOf(kitchen.label, kitchen.dish, kitchen.status))
    }

    @Test
    fun kitchenThroughTheWeek() {
        check("2027-01-06T08:00", "Middag i dag", "Tartiflett", "Vanligvis 15.00–17.30")
        check("2027-01-06T17:45", "Middag i dag", "Tartiflett", "Vanligvis 15.00–17.30")
        check("2027-01-06T18:00", "Middag i morgen", "Pølse", "Vanligvis 15.00–17.30")
        check("2027-01-06T22:00", "Middag i morgen", "Pølse", "Vanligvis 15.00–17.30")
        check("2027-01-08T19:00", "Kjøkkenet", "Stengt", "Åpner igjen mandag")
        check("2027-01-10T12:00", "Kjøkkenet", "Stengt", "Åpner igjen i morgen")
    }

    @Test
    fun dinnerIsNextAfterTheLastBreakfast() {
        val plan = Plan(listOf(day("2027-01-06", listOf(breakfast), text = "Stenger etter frokost"), day("2027-01-07", emptyList()), week.days[5]))
        assertEquals("Middag mandag", plan.kitchen(at("2027-01-06T08:00"))?.label)
        assertEquals("Stengt", plan.kitchen(at("2027-01-06T10:00"))?.dish)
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
    fun laundryRemindersUntilTheWashIsDone() {
        val booking = Booking("nordfloy", "2027-01-07T18", listOf(1, 2, 3, 5))
        val all = planReminders(null, listOf(booking), at("2027-01-06T16:00"), setOf(ReminderKind.Laundry))
        assertEquals(
            listOf(at("2027-01-06T20:00"), at("2027-01-07T17:30"), at("2027-01-07T18:00"), at("2027-01-07T19:00")),
            all.map { it.at },
        )
        assertEquals("Nordfløy, maskin 1–3 og 5", all[1].body)
        assertEquals("Nordfløy. Tørketromlene er dine til 20.00.", all[3].body)
        assertEquals(listOf(true, true, true, false), all.map { it.booking != null })
    }

    @Test
    fun lateReminderIsGoneWhenItIsTooLateToStart() {
        val booking = Booking("nordfloy", "2027-01-07T18", listOf(1))
        fun due(time: String) = planReminders(null, listOf(booking), at(time), setOf(ReminderKind.Laundry))
            .filter { it.at <= at(time) }.map { it.title }
        assertEquals(listOf("Vasketiden din er nå"), due("2027-01-07T18:03"))
        assertEquals(emptyList<String>(), due("2027-01-07T18:10"))
    }

    @Test
    fun bookingsAreDoneAfterTheDryers() {
        val evening = Booking("nordfloy", "2027-01-07T18", listOf(1))
        assertEquals(listOf(false, true), listOf("2027-01-07T19:59", "2027-01-07T20:00").map { evening.isDone(at(it)) })
        assertEquals(true, Booking("nordfloy", "2027-01-07T23", listOf(1)).isDone(at("2027-01-08T00:00")))
    }
}
