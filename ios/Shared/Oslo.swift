import Foundation

/// The house runs on Oslo time and Norwegian text, wherever the phone is.
enum Oslo {
    static let calendar: Calendar = {
        var calendar = Calendar(identifier: .iso8601)
        calendar.timeZone = TimeZone(identifier: "Europe/Oslo")!
        calendar.locale = Locale(identifier: "nb_NO")
        return calendar
    }()

    static func day(_ date: Date) -> String { format(date, "yyyy-MM-dd") }

    static func hour(_ date: Date) -> String { format(date, "yyyy-MM-dd'T'HH") }

    static func date(_ day: String, _ time: String = "00:00") -> Date? {
        formatter("yyyy-MM-dd HH:mm").date(from: "\(day) \(time)")
    }

    static func date(hour: String) -> Date? {
        formatter("yyyy-MM-dd'T'HH").date(from: hour)
    }

    static func adding(days: Int, to date: Date) -> Date {
        calendar.date(byAdding: .day, value: days, to: date)!
    }

    static func format(_ date: Date, _ pattern: String) -> String {
        formatter(pattern).string(from: date)
    }

    /// "i dag", "i morgen", "fredag", or "mandag 18. januar" when a week or more away.
    static func relative(_ date: Date, now: Date) -> String {
        let days = calendar.dateComponents(
            [.day], from: calendar.startOfDay(for: now), to: calendar.startOfDay(for: date)
        ).day!
        return switch days {
        case 0: "i dag"
        case 1: "i morgen"
        case 2...6: format(date, "EEEE")
        default: format(date, "EEEE d. MMMM")
        }
    }

    private static func formatter(_ pattern: String) -> DateFormatter {
        let formatter = DateFormatter()
        formatter.calendar = calendar
        formatter.timeZone = calendar.timeZone
        formatter.locale = calendar.locale
        formatter.dateFormat = pattern
        return formatter
    }
}

extension String {
    var capitalizedFirst: String { prefix(1).uppercased() + dropFirst() }
    var asClock: String { replacingOccurrences(of: ":", with: ".") }
}

enum Shared {
    static let group = Bundle.main.object(forInfoDictionaryKey: "AppGroup") as! String
    nonisolated(unsafe) static let defaults = UserDefaults(suiteName: group)!
}

enum Clock {
    #if DEBUG
    /// The test server can run on another time than the phone.
    static var offset: TimeInterval {
        get { Shared.defaults.double(forKey: "clockOffset") }
        set { Shared.defaults.set(newValue, forKey: "clockOffset") }
    }
    #else
    static let offset: TimeInterval = 0
    #endif

    static var now: Date { Date().addingTimeInterval(offset) }
    static func onPhone(_ date: Date) -> Date { date.addingTimeInterval(-offset) }
}
