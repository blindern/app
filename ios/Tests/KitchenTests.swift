import Foundation
import Testing
@testable import Blindern

private func at(_ day: String, _ time: String) -> Date { Oslo.date(day, time)! }

private let breakfast = Meal(kind: "breakfast", name: "Frokost", from: "07:15", to: "09:30", closes: "10:00")
private let dinner = Meal(kind: "dinner", name: "Middag", from: "15:00", to: "17:30", closes: "18:00")
private let supper = Meal(kind: "supper", name: "Kveldsmat", from: "19:30", to: "20:30", closes: "21:00")
private let packed = Meal(kind: "packed", name: "Matpakkestasjon", from: "15:00", to: "17:30", closes: "18:00")

private func day(_ date: String, _ meals: [Meal], _ dish: String? = nil, text: String = "", events: [Event] = []) -> Day {
    Day(date: date, meals: meals, dishes: dish.map { [$0] } ?? [], text: text, events: events)
}

private let uka = Event(title: "UKA", place: nil, info: nil, from: "2027-01-07", to: "2027-01-09", time: nil, endTime: nil)
private let week = Plan(days: [
    day("2027-01-06", [breakfast, dinner, supper], "Tartiflett"),
    day("2027-01-07", [breakfast, dinner, supper], "Pølse", events: [uka]),
    day("2027-01-08", [breakfast, dinner, packed], "Laksa", events: [uka]),
    day("2027-01-09", [], text: "God jul", events: [uka]),
    day("2027-01-10", []),
    day("2027-01-11", [breakfast, dinner], "Lasagne"),
])

@Test(arguments: [
    ("2027-01-06", "08:00", "Middag i dag", "Tartiflett", "Vanligvis 15.00–17.30"),
    ("2027-01-06", "17:45", "Middag i dag", "Tartiflett", "Vanligvis 15.00–17.30"),
    ("2027-01-06", "18:00", "Middag i morgen", "Pølse", "Vanligvis 15.00–17.30"),
    ("2027-01-06", "22:00", "Middag i morgen", "Pølse", "Vanligvis 15.00–17.30"),
    ("2027-01-08", "19:00", "Kjøkkenet", "Stengt", "Åpner igjen mandag"),
    ("2027-01-09", "12:00", "Kjøkkenet", "Stengt", "Åpner igjen mandag"),
    ("2027-01-10", "12:00", "Kjøkkenet", "Stengt", "Åpner igjen i morgen"),
])
func kitchen(date: String, time: String, label: String, dish: String, status: String) throws {
    let kitchen = try #require(Kitchen(plan: week, now: at(date, time)))
    #expect(kitchen.label == label)
    #expect(kitchen.dish == dish)
    #expect(kitchen.status == status)
}

@Test(arguments: [
    ("12:00", "Vanligvis 15.00–17.30"), ("18:30", "I morgen 15.00–17.30"),
])
func widgetSaysWhenDinnerIs(time: String, short: String) {
    #expect(Kitchen(plan: week, now: at("2027-01-06", time))?.short == short)
}

@Test func dinnerIsNextAfterTheLastBreakfast() {
    let plan = Plan(days: [day("2027-01-06", [breakfast], text: "Stenger etter frokost"), day("2027-01-07", []), week.days[5]])
    #expect(Kitchen(plan: plan, now: at("2027-01-06", "08:00"))?.label == "Middag mandag")
    #expect(Kitchen(plan: plan, now: at("2027-01-06", "10:00"))?.dish == "Stengt")
}

@Test func longEventIsListedOnce() {
    #expect(week.events(from: at("2027-01-06", "12:00")).map(\.day) == ["2027-01-07"])
    let running = week.events(from: at("2027-01-08", "12:00"))
    #expect(running.map(\.day) == ["2027-01-08"])
    #expect(running[0].event.when(now: at("2027-01-08", "12:00")) == "Til i morgen")
}

@Test func remindersFollowTheKitchen() {
    let all = Reminders.plan(week, bookings: [], now: at("2027-01-06", "16:00"), kinds: [.closing, .dinner, .event])
    #expect(all.map(\.id) == [
        "closing/2027-01-06", "event/2027-01-07/UKA", "dinner/2027-01-07", "closing/2027-01-07",
        "dinner/2027-01-08", "closing/2027-01-08", "dinner/2027-01-11", "closing/2027-01-11",
    ])
    #expect(all[0].date == at("2027-01-06", "17:00"))
    #expect(Reminders.plan(week, bookings: [], now: at("2027-01-06", "16:00"), kinds: []).isEmpty)
}

@Test func earlyEventsAreRemindedBeforeTheyStart() {
    let event = { Event(title: "Tur", place: nil, info: nil, from: "2027-01-06", to: "2027-01-06", time: $0, endTime: nil) }
    let time = { (start: String) in
        Reminders.plan(
            Plan(days: [day("2027-01-06", [], events: [event(start)])]), bookings: [],
            now: at("2027-01-06", "06:00"), kinds: [.event]
        ).map(\.date)
    }
    #expect(time("09:00") == [at("2027-01-06", "08:00")])
    #expect(time("19:00") == [at("2027-01-06", "12:00")])
}

@Test func laundryRemindersUntilTheWashIsDone() {
    let booking = Booking(room: "nordfloy", start: "2027-01-07T18", machines: [1, 2, 3, 5])
    let all = Reminders.plan(nil, bookings: [booking], now: at("2027-01-06", "16:00"), kinds: [.laundry])
    #expect(all.map(\.date) == [
        at("2027-01-06", "20:00"), at("2027-01-07", "17:30"), at("2027-01-07", "18:00"), at("2027-01-07", "19:00"),
    ])
    #expect(all[1].body == "Nordfløy, maskin 1–3 og 5")
    #expect(all[3].body == "Nordfløy. Tørketromlene er dine til 20.00.")
    #expect(all.map { $0.booking != nil } == [true, true, true, false])
}

@Test func bookingsAreDoneAfterTheDryers() {
    let evening = Booking(room: "nordfloy", start: "2027-01-07T18", machines: [1])
    #expect(!evening.isDone(now: at("2027-01-07", "19:59")))
    #expect(evening.isDone(now: at("2027-01-07", "20:00")))
    let last = Booking(room: "nordfloy", start: "2027-01-07T23", machines: [1])
    #expect(last.isDone(now: at("2027-01-08", "00:00")))
}

@MainActor @Test func silentAttemptHidesServerErrors() async {
    let model = AppModel()
    let work = { throw APIError(code: "error", message: "Noe gikk galt.") }
    #expect(await model.attempt(silent: true, work) == false)
    #expect(model.error == nil)
    #expect(await model.attempt(work) == false)
    #expect(model.error == "Noe gikk galt.")
}

@Test func eventsAreGoneWhenTheyEnd() {
    let lunch = Event(title: "Lunsj", place: nil, info: nil, from: "2027-01-06", to: "2027-01-06", time: "11:00", endTime: "12:00")
    let party = Event(title: "Fest", place: nil, info: nil, from: "2027-01-06", to: "2027-01-07", time: "21:00", endTime: "02:00")
    let plan = Plan(days: [day("2027-01-06", [], events: [lunch, party]), day("2027-01-07", [], events: [party])])
    let titles = { plan.events(from: $0).map(\.event.title) }
    #expect(titles(at("2027-01-06", "11:30")) == ["Lunsj", "Fest"])
    #expect(titles(at("2027-01-06", "12:00")) == ["Fest"])
    #expect(titles(at("2027-01-07", "01:59")) == ["Fest"])
    #expect(titles(at("2027-01-07", "02:00")).isEmpty)
    #expect(Set(plan.changes(from: at("2027-01-07", "01:00"), to: at("2027-01-07", "03:00"))) == [at("2027-01-07", "02:00")])
}
