import Foundation

struct Resident: Codable, Hashable, Identifiable, Sendable {
    let username: String
    let name: String
    let phone: String?
    let groups: [String]
    var id: String { username }
}

struct Booking: Codable, Hashable, Identifiable, Sendable {
    let room: String
    let start: String
    let machines: Int
    let dryers: Int
    let checkedIn: Bool

    var id: String { "\(room)/\(start)" }
    var date: Date { Oslo.date(hour: start) ?? .distantPast }
    var roomName: String { room == "vestfloy" ? "Vestfløy" : "Nordfløy" }

    /// Machines may only be started during the first ten minutes.
    func canCheckIn(now: Date) -> Bool {
        !checkedIn && now >= date && now < date.addingTimeInterval(10 * 60)
    }

    func isDone(now: Date) -> Bool {
        let length = checkedIn ? (dryers > 0 ? 120 : 60) : 10.0
        return now >= date.addingTimeInterval(length * 60)
    }
}

struct LaundryRoom: Codable, Hashable, Identifiable, Sendable {
    struct Slot: Codable, Hashable, Identifiable, Sendable {
        struct Entry: Codable, Hashable, Sendable {
            let name: String
            let machines: Int
            let checkedIn: Bool
        }

        let start: String
        let free: Int
        let unclaimed: Int
        let dryers: Int
        let mine: Booking?
        let bookings: [Entry]
        var id: String { start }
        var date: Date { Oslo.date(hour: start) ?? .distantPast }
    }

    let id: String
    let name: String
    let washers: Int
    let dryers: Int
    let slots: [Slot]
}

struct APIError: LocalizedError, Decodable {
    let code: String
    let message: String
    var errorDescription: String? { message }
}

struct API: Sendable {
    static let base = URL(string: Bundle.main.object(forInfoDictionaryKey: "APIURL") as! String)!
    /// The shared session would keep tokens and residents in a cache on disk.
    static let session = URLSession(configuration: .ephemeral)

    func plan(from: Date, days: Int) async throws -> Plan {
        let to = Oslo.adding(days: days, to: from)
        return try await get("plan", ["from": Oslo.day(from), "to": Oslo.day(to)], needsLogin: false)
    }

    func me() async throws -> Resident { try await get("me") }

    func residents() async throws -> [Resident] {
        struct Reply: Decodable { let residents: [Resident] }
        return (try await get("residents") as Reply).residents
    }

    func laundry() async throws -> [LaundryRoom] {
        struct Reply: Decodable { let rooms: [LaundryRoom] }
        return (try await get("laundry/rooms") as Reply).rooms
    }

    func bookings() async throws -> [Booking] { try await laundry("GET", "mine") }

    func book(room: String, start: String, machines: Int) async throws -> [Booking] {
        try await laundry("PUT", "\(room)/\(start)/booking", body: ["machines": machines])
    }

    func release(_ id: Booking.ID) async throws -> [Booking] { try await laundry("DELETE", "\(id)/booking") }

    func checkIn(_ id: Booking.ID) async throws -> [Booking] { try await laundry("POST", "\(id)/check-in") }

    private func laundry(
        _ method: String, _ path: String, body: [String: any Sendable]? = nil
    ) async throws -> [Booking] {
        struct Reply: Decodable { let bookings: [Booking] }
        let data = try await send(method, "laundry/\(path)", body: body)
        return try JSONDecoder().decode(Reply.self, from: data).bookings
    }

    #if DEBUG
    func syncClock() async throws {
        struct Reply: Decodable { let time: String }
        let reply: Reply = try await get("test/clock", needsLogin: false)
        let parts = reply.time.split(separator: "T")
        guard let minute = Oslo.date(String(parts[0]), String(parts[1].prefix(5))) else { return }
        let seconds = Double(parts[1].suffix(2)) ?? 0
        let offset = minute.addingTimeInterval(seconds).timeIntervalSinceNow
        Clock.offset = abs(offset) < 5 ? 0 : offset
    }
    #endif

    private func get<T: Decodable>(
        _ path: String, _ query: [String: String] = [:], needsLogin: Bool = true
    ) async throws -> T {
        try JSONDecoder().decode(T.self, from: await send("GET", path, query: query, needsLogin: needsLogin))
    }

    private func send(
        _ method: String, _ path: String, query: [String: String] = [:], body: [String: any Sendable]? = nil,
        needsLogin: Bool = true
    ) async throws -> Data {
        var url = Self.base.appending(path: path)
        if !query.isEmpty { url.append(queryItems: query.map(URLQueryItem.init)) }
        var request = URLRequest(url: url, cachePolicy: .reloadIgnoringLocalCacheData, timeoutInterval: 15)
        request.httpMethod = method
        if let body {
            request.httpBody = try JSONSerialization.data(withJSONObject: body)
            request.setValue("application/json", forHTTPHeaderField: "Content-Type")
        }
        let tokens = needsLogin ? Session.tokens : nil
        var (data, status) = try await Self.load(request, token: tokens?.access)
        if status == 401, let tokens {
            (data, status) = try await Self.load(request, token: Session.shared.refresh(tokens))
        }
        guard (200..<300).contains(status) else {
            throw (try? JSONDecoder().decode(APIError.self, from: data))
                ?? APIError(code: "error", message: "Noe gikk galt.")
        }
        return data
    }

    private static func load(_ request: URLRequest, token: String?) async throws -> (Data, Int) {
        var request = request
        if let token { request.setValue("Bearer \(token)", forHTTPHeaderField: "Authorization") }
        let (data, response) = try await session.data(for: request)
        return (data, (response as! HTTPURLResponse).statusCode)
    }
}

/// The last plan we got, shared by the app and the widgets, so both work offline.
enum PlanFile {
    private static let url = FileManager.default
        .containerURL(forSecurityApplicationGroupIdentifier: Shared.group)!
        .appending(path: "plan.json")

    static func load() -> Plan? {
        (try? Data(contentsOf: url)).flatMap { try? JSONDecoder().decode(Plan.self, from: $0) }
    }

    static func refresh() async throws -> Plan {
        #if DEBUG
        try? await API().syncClock()
        #endif
        let plan = try await API().plan(from: Clock.now, days: 180)
        try JSONEncoder().encode(plan).write(to: url, options: .atomic)
        return plan
    }
}
