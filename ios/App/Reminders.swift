import UserNotifications

struct Reminder: Hashable {
    let id: String
    let date: Date
    let title: String
    let body: String
    var category = ""
    var booking: Booking.ID?
}

enum Reminders {
    enum Kind: String, CaseIterable, Identifiable {
        case closing, dinner, event, laundry
        var id: String { rawValue }
        var key: String { "reminder.\(rawValue)" }

        var title: String {
            switch self {
            case .closing: "Middagen slutter snart"
            case .dinner: "Dagens middag"
            case .event: "Arrangement i dag"
            case .laundry: "Vasketid"
            }
        }

        var detail: String {
            switch self {
            case .closing: "30 minutter før, mandag til fredag"
            case .dinner: "Klokka 14 når det er middag"
            case .event: "Klokka 12 samme dag, eller en time før hvis det starter tidlig"
            case .laundry: "Kvelden før, 30 minutter før, når timen starter og når vasken er ferdig"
            }
        }
    }

    static func isOn(_ kind: Kind) -> Bool { Shared.defaults.bool(forKey: kind.key) }

    static func plan(
        _ plan: Plan?, bookings: [Booking], now: Date, kinds: Set<Kind>
    ) -> [Reminder] {
        var all: [Reminder] = []
        for day in plan?.days ?? [] {
            if let dinner = day.dinner {
                let end = day.time(dinner.to)
                if kinds.contains(.closing), !Oslo.calendar.isDateInWeekend(end) {
                    all.append(Reminder(
                        id: "closing/\(day.date)", date: end.addingTimeInterval(-30 * 60),
                        title: "Middagen slutter vanligvis \(dinner.to.asClock)", body: day.dish))
                }
                if kinds.contains(.dinner), !day.dishes.isEmpty {
                    all.append(Reminder(
                        id: "dinner/\(day.date)", date: day.time("14:00"),
                        title: "Middag: \(day.dish)",
                        body: "Vanligvis \(dinner.from.asClock)–\(dinner.to.asClock)"))
                }
            }
            if kinds.contains(.event) {
                for event in day.events where event.from == day.date {
                    let noon = day.time("12:00")
                    let hourBefore = event.time.map { day.time($0).addingTimeInterval(-3600) } ?? noon
                    all.append(Reminder(
                        id: "event/\(day.date)/\(event.title)", date: min(noon, hourBefore),
                        title: event.title,
                        body: [event.time.map { "I dag \($0.asClock)" } ?? "I dag", event.place]
                            .compactMap(\.self).joined(separator: ", ")))
                }
            }
        }
        if kinds.contains(.laundry) {
            for booking in bookings {
                if booking.checkedIn {
                    let end = Oslo.format(booking.date.addingTimeInterval(2 * 3600), "HH.mm")
                    all.append(Reminder(
                        id: "laundry/done/\(booking.id)", date: booking.date.addingTimeInterval(3600),
                        title: "Vasken er ferdig",
                        body: booking.dryers > 0
                            ? "\(booking.roomName). Tørketrommel til \(end)." : "\(booking.roomName)."))
                    continue
                }
                let clock = Oslo.format(booking.date, "HH.mm")
                let what = "\(booking.roomName), \(booking.machines.machines)"
                let before = Oslo.day(Oslo.adding(days: -1, to: booking.date))
                all.append(Reminder(
                    id: "laundry/before/\(booking.id)", date: Oslo.date(before, "20:00")!,
                    title: "Vasketid i morgen \(clock)", body: "\(what). Rekker du den?",
                    category: "upcoming", booking: booking.id))
                all.append(Reminder(
                    id: "laundry/soon/\(booking.id)", date: booking.date.addingTimeInterval(-30 * 60),
                    title: "Vasketid \(clock)", body: what, category: "upcoming", booking: booking.id))
                all.append(Reminder(
                    id: "laundry/now/\(booking.id)", date: booking.date,
                    title: "Vasketiden din er nå",
                    body: "\(what). Si at du er her innen fem over, ellers kan andre kapre maskinene.",
                    category: "now", booking: booking.id))
            }
        }
        // iOS keeps at most 64 waiting notifications.
        return Array(all.filter { $0.date > now }.sorted { $0.date < $1.date }.prefix(60))
    }

    @MainActor
    static func schedule(plan: Plan?, bookings: [Booking]) {
        let center = UNUserNotificationCenter.current()
        center.removeAllPendingNotificationRequests()
        let kinds = Set(Kind.allCases.filter(isOn))
        for reminder in Self.plan(plan, bookings: bookings, now: Clock.now, kinds: kinds) {
            let content = UNMutableNotificationContent()
            content.title = reminder.title
            content.body = reminder.body
            content.sound = .default
            content.categoryIdentifier = reminder.category
            if let booking = reminder.booking { content.userInfo = ["booking": booking] }
            let wait = max(1, Clock.onPhone(reminder.date).timeIntervalSinceNow)
            center.add(UNNotificationRequest(
                identifier: reminder.id, content: content,
                trigger: UNTimeIntervalNotificationTrigger(timeInterval: wait, repeats: false)))
        }
    }

    /// The buttons on them would act for whoever logs in next.
    static func removeShown() {
        UNUserNotificationCenter.current().removeAllDeliveredNotifications()
    }

    static func show(title: String, body: String) {
        let content = UNMutableNotificationContent()
        content.title = title
        content.body = body
        content.sound = .default
        UNUserNotificationCenter.current().add(
            UNNotificationRequest(identifier: UUID().uuidString, content: content, trigger: nil))
    }

    /// The switches can outlive the permission, such as on a new phone.
    /// iOS only asks the first time.
    static func askIfNeeded() async -> Bool {
        guard Kind.allCases.contains(where: isOn) else { return true }
        let allowed = try? await UNUserNotificationCenter.current().requestAuthorization(options: [.alert, .sound])
        return allowed == true
    }

    static func registerActions() {
        let release = UNNotificationAction(identifier: "release", title: "Gi fra meg tiden", options: .destructive)
        let checkIn = UNNotificationAction(identifier: "check-in", title: "Jeg er her")
        UNUserNotificationCenter.current().setNotificationCategories([
            UNNotificationCategory(identifier: "upcoming", actions: [release], intentIdentifiers: []),
            UNNotificationCategory(identifier: "now", actions: [checkIn, release], intentIdentifiers: []),
        ])
    }
}

extension Int {
    var machines: String { self == 1 ? "1 maskin" : "\(self) maskiner" }
}
