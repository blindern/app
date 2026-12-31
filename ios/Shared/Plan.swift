import Foundation

struct Meal: Codable, Hashable, Sendable {
    let kind: String
    let name: String
    let from: String
    let to: String
    let closes: String

    var isDinner: Bool { kind == "dinner" }
    /// Packed food is handed out during dinner.
    var isInHall: Bool { kind != "packed" }
}

struct Hours: Codable, Hashable, Sendable {
    let days: String
    let meals: [Meal]
}

struct Event: Codable, Hashable, Sendable {
    static let icon = "party.popper"

    let title: String
    let place: String?
    let info: String?
    let from: String
    let to: String
    let time: String?
    let endTime: String?

    func isOver(now: Date) -> Bool {
        guard let endTime, let end = Oslo.date(to, endTime) else { return to < Oslo.day(now) }
        return now >= end
    }

    func when(now: Date) -> String {
        guard let start = Oslo.date(from) else { return "" }
        if from < Oslo.day(now), let end = Oslo.date(to) {
            return "Til \(Oslo.relative(end, now: now))"
        }
        let day = Oslo.relative(start, now: now).capitalizedFirst
        return time.map { "\(day) \($0.asClock)" } ?? day
    }
}

struct Day: Codable, Hashable, Sendable {
    let date: String
    let meals: [Meal]
    let dishes: [String]
    let text: String
    let events: [Event]

    var dinner: Meal? { meals.first(where: \.isDinner) }
    var dish: String { dishes.isEmpty ? "Ikke på menyen ennå" : dishes.joined(separator: ", ") }

    func time(_ clock: String) -> Date { Oslo.date(date, clock) ?? .distantPast }
}

struct Plan: Codable, Sendable {
    let days: [Day]
    /// The regular hours, for each kind of day.
    var hours: [Hours]?

    func day(_ date: Date) -> Day? {
        let key = Oslo.day(date)
        return days.first { $0.date == key }
    }

    /// Each event once, on its first day, or today when it is already running.
    func events(from now: Date) -> [(day: String, event: Event)] {
        let today = Oslo.day(now)
        return days.filter { $0.date >= today }.flatMap { day in
            day.events
                .filter { max($0.from, today) == day.date && !$0.isOver(now: now) }
                .map { (day.date, $0) }
        }
    }

    /// Moments when something shown to the user changes.
    func changes(from now: Date, to end: Date) -> [Date] {
        days.flatMap { day in
            [day.time("00:00")] + day.meals.map { day.time($0.closes) }
                + day.events.compactMap { event in event.endTime.flatMap { Oslo.date(event.to, $0) } }
        }
        .filter { $0 > now && $0 <= end }
    }
}

/// The next dinner. The hours are the regular ones, so it can't say that something is open right now.
struct Kitchen: Hashable, Sendable {
    let label: String
    let dish: String
    let detail: String
    let status: String
    /// The status with the day, for widgets without the label.
    let short: String
    let today: Day

    init?(plan: Plan, now: Date) {
        guard let today = plan.day(now) else { return nil }
        self.today = today
        let later = plan.days.filter { $0.date > today.date }
        let nextOpen = later.first { !$0.meals.isEmpty }
        let isOver = today.meals.allSatisfy { now >= today.time($0.closes) }
        let relative = { (day: Day) in Oslo.relative(day.time("12:00"), now: now) }

        if today.meals.isEmpty || (isOver && nextOpen?.date != Oslo.day(Oslo.adding(days: 1, to: now))) {
            label = "Kjøkkenet"
            dish = "Stengt"
            detail = today.text
            status = nextOpen.map { "Åpner igjen \(relative($0))" } ?? ""
            short = status
            return
        }
        let next = ([today] + later).first { day in day.dinner.map { now < day.time($0.closes) } ?? false }
        guard let next, let dinner = next.dinner else {
            label = "Middag"
            dish = "Ikke på menyen ennå"
            (detail, status, short) = ("", "", "")
            return
        }
        let hours = "\(dinner.from.asClock)–\(dinner.to.asClock)"
        label = "Middag \(relative(next))"
        dish = next.dish
        detail = next.text
        status = "Vanligvis \(hours)"
        short = next == today ? status : "\(relative(next).capitalizedFirst) \(hours)"
    }
}
