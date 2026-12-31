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

struct Event: Codable, Hashable, Sendable {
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
            [day.time("00:00")] + day.meals.flatMap { [$0.from, $0.to, $0.closes].map(day.time) }
                + day.events.compactMap { event in event.endTime.flatMap { Oslo.date(event.to, $0) } }
        }
        .filter { $0 > now && $0 <= end }
    }
}

/// What to say about food right now.
struct Kitchen: Hashable, Sendable {
    let label: String
    let dish: String
    let detail: String
    let status: String
    /// When dinner is served and the hall closes, for the widgets.
    let short: String
    let today: Day

    init?(plan: Plan, now: Date) {
        guard let today = plan.day(now) else { return nil }
        self.today = today
        let later = plan.days.filter { $0.date > today.date }
        let nextOpen = later.first { !$0.meals.isEmpty }
        let left = today.meals.filter { $0.isInHall && now < today.time($0.closes) }
        let tomorrow = Oslo.day(Oslo.adding(days: 1, to: now))

        if today.meals.isEmpty || (left.isEmpty && nextOpen?.date != tomorrow) {
            label = "Kjøkkenet"
            dish = "Stengt"
            detail = today.text
            if let nextOpen, let meal = nextOpen.meals.first {
                let day = Oslo.relative(nextOpen.time(meal.from), now: now)
                status = "Åpner \(day) \(meal.from.asClock)"
            } else {
                status = ""
            }
            short = status
            return
        }

        if let dinner = today.dinner, now < today.time(dinner.closes) {
            let serving = now >= today.time(dinner.from) && now < today.time(dinner.to)
            label = serving ? "Middag nå" : "Middag i dag"
            dish = today.dish
            detail = today.text
            short = now < today.time(dinner.from)
                ? "\(dinner.from.asClock)–\(dinner.to.asClock), stenger \(dinner.closes.asClock)"
                : (serving ? "Til \(dinner.to.asClock), stenger" : "Stenger") + " \(dinner.closes.asClock)"
        } else if let next = later.first(where: { $0.dinner != nil }), let dinner = next.dinner {
            let day = Oslo.relative(next.time(dinner.from), now: now)
            label = "Middag \(day)"
            dish = next.dish
            detail = next.text
            short = "\(day.capitalizedFirst) \(dinner.from.asClock)–\(dinner.to.asClock)"
        } else {
            label = "Middag"
            dish = "Ikke på menyen ennå"
            detail = ""
            short = ""
        }

        if let meal = left.first {
            let closes = "Matsalen stenger \(meal.closes.asClock)"
            if now < today.time(meal.from) {
                status = "\(meal.name) fra \(meal.from.asClock) til \(meal.to.asClock)"
            } else if now < today.time(meal.to) {
                status = "\(meal.isDinner ? "Serveres" : meal.name) til \(meal.to.asClock). \(closes)"
            } else {
                status = closes
            }
        } else if let meal = nextOpen?.meals.first {
            status = "\(meal.name) i morgen fra \(meal.from.asClock)"
        } else {
            status = ""
        }
    }
}
