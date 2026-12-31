import SwiftUI
import UserNotifications

@main
struct BlindernApp: App {
    @UIApplicationDelegateAdaptor private var delegate: AppDelegate
    @Environment(\.scenePhase) private var phase
    @State private var model = AppModel.shared

    var body: some Scene {
        WindowGroup {
            RootView()
                .environment(model)
                .tint(.rose)
                .foregroundStyle(Color.ink)
                .environment(\.locale, Oslo.calendar.locale!)
        }
        .onChange(of: phase, initial: true) {
            if phase == .active {
                Task { await model.refresh() }
                Task { await model.askForReminders() }
            }
            if phase == .background { model.scheduleRefresh() }
        }
        .backgroundTask(.appRefresh(AppModel.refreshTask)) { await model.refreshInBackground() }
    }
}

struct RootView: View {
    @Environment(AppModel.self) private var model

    var body: some View {
        @Bindable var model = model
        TabView(selection: $model.tab) {
            Tab("I dag", systemImage: "fork.knife", value: .today) { TodayView() }
            Tab("Plan", systemImage: "calendar", value: .plan) { PlanView() }
            Tab("Vaskeri", systemImage: "washer", value: .laundry) { LaundryView() }
            Tab("Beboere", systemImage: "person.2", value: .residents) { ResidentsView() }
        }
        .alert(model.error ?? "", isPresented: Binding { model.error != nil } set: { _ in model.error = nil }) {
            Button("OK") {}
        }
    }
}

/// The answers to the notification center must come on the main thread, so these are not nonisolated.
final class AppDelegate: NSObject, UIApplicationDelegate, @preconcurrency UNUserNotificationCenterDelegate {
    func application(
        _ application: UIApplication, didFinishLaunchingWithOptions options: [UIApplication.LaunchOptionsKey: Any]?
    ) -> Bool {
        UNUserNotificationCenter.current().delegate = self
        Reminders.registerActions()
        return true
    }

    func userNotificationCenter(
        _ center: UNUserNotificationCenter, willPresent notification: UNNotification
    ) async -> UNNotificationPresentationOptions { [.banner, .sound] }

    func userNotificationCenter(
        _ center: UNUserNotificationCenter, didReceive response: UNNotificationResponse
    ) async {
        guard let booking = response.notification.request.content.userInfo["booking"] as? String else { return }
        await AppModel.shared.answer(response.actionIdentifier, booking: booking)
    }
}

extension AppModel {
    func answer(_ action: String, booking: Booking.ID) async {
        switch action {
        case "release": if !(await release(booking)) { tellFailure() }
        case "check-in": if !(await checkIn(booking)) { tellFailure() }
        default: tab = .today
        }
    }

    /// The answer came from the lock screen, so an alert in the app would be seen too late.
    private func tellFailure() {
        Reminders.show(title: "Vaskeriet fikk ikke svaret ditt", body: error ?? "Åpne appen og prøv igjen.")
        error = nil
    }
}
