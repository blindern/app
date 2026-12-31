import BackgroundTasks
import SwiftUI
import WidgetKit

@MainActor @Observable
final class AppModel {
    static let shared = AppModel()
    static let refreshTask = "no.foreningenbs.app.refresh"

    enum Tab { case today, plan, laundry, residents }

    var tab = Tab.today
    var error: String?
    private(set) var remindersBlocked = false
    private(set) var plan = PlanFile.load()
    private(set) var offline = false
    private(set) var me: Resident?
    /// Kept between launches, since the laundry rooms are in the basement.
    private(set) var bookings = UserDefaults.standard.data(forKey: "bookings")
        .flatMap { try? JSONDecoder().decode([Booking].self, from: $0) } ?? [] {
        didSet {
            bookingsVersion += 1
            UserDefaults.standard.set(try? JSONEncoder().encode(bookings), forKey: "bookings")
        }
    }
    @ObservationIgnored private var bookingsVersion = 0
    private(set) var isLoggedIn = Keychain.token != nil

    var api: API { API(token: Keychain.token) }

    func refresh() async {
        do {
            plan = try await PlanFile.refresh()
            offline = false
        } catch {
            offline = true
        }
        if isLoggedIn {
            await attempt(silent: true) {
                let token = Keychain.token
                let me = try await self.api.me()
                if Keychain.token == token { self.me = me }
                try await self.loadBookings()
            }
        }
        updateReminders()
        WidgetCenter.shared.reloadAllTimelines()
    }

    func refreshInBackground() async {
        scheduleRefresh()
        await refresh()
    }

    func scheduleRefresh() {
        let request = BGAppRefreshTaskRequest(identifier: Self.refreshTask)
        request.earliestBeginDate = Date().addingTimeInterval(6 * 3600)
        try? BGTaskScheduler.shared.submit(request)
    }

    func askForReminders() async {
        remindersBlocked = !(await Reminders.askIfNeeded())
        updateReminders()
    }

    func updateReminders() {
        Reminders.schedule(plan: plan, bookings: bookings)
    }

    func finishLogin(code: String, verifier: String) async {
        await attempt {
            Keychain.token = try await API().token(code: code, verifier: verifier)
            self.isLoggedIn = true
        }
        if isLoggedIn { await refresh() }
    }

    func logout() async {
        let api = api
        forgetUser()
        try? await api.logout()
    }

    @discardableResult
    func book(room: String, start: String, machines: Int) async -> Bool {
        await changeLaundry { try await self.api.book(room: room, start: start, machines: machines) }
    }

    @discardableResult
    func release(_ id: Booking.ID) async -> Bool {
        await changeLaundry { try await self.api.release(id) }
    }

    @discardableResult
    func checkIn(_ id: Booking.ID) async -> Bool {
        await changeLaundry { try await self.api.checkIn(id) }
    }

    /// Shows what went wrong, and logs out when the server no longer knows us.
    @discardableResult
    func attempt(silent: Bool = false, _ work: () async throws -> Void) async -> Bool {
        let token = Keychain.token
        do {
            try await work()
            return true
        } catch is CancellationError {
            return false
        } catch let error as URLError where error.code == .cancelled {
            return false
        } catch let error as APIError {
            let isLoggedOut = ["unauthorized", "not_resident"].contains(error.code)
            // The user can log out, and in again, while the request is on its way.
            if isLoggedOut, Keychain.token != token { return false }
            if isLoggedOut { forgetUser() }
            if isLoggedOut || !silent { self.error = error.message }
        } catch {
            if !silent { self.error = "Får ikke kontakt. Sjekk nettet og prøv igjen." }
        }
        return false
    }

    /// The answer is old if the bookings changed while it was on its way.
    private func loadBookings() async throws {
        let version = bookingsVersion
        let loaded = try await api.bookings()
        if version == bookingsVersion { bookings = loaded }
    }

    private func changeLaundry(_ change: () async throws -> [Booking]) async -> Bool {
        let token = Keychain.token
        let done = await attempt {
            let changed = try await change()
            if Keychain.token == token { self.bookings = changed }
        }
        // Someone else may have taken the machines.
        if !done, isLoggedIn { await attempt(silent: true) { try await self.loadBookings() } }
        updateReminders()
        return done
    }

    private func forgetUser() {
        Keychain.token = nil
        isLoggedIn = false
        me = nil
        bookings = []
        Reminders.removeShown()
        updateReminders()
    }
}
