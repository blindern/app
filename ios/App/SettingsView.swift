import SwiftUI
import UserNotifications

struct SettingsView: View {
    @Environment(AppModel.self) private var model
    @Environment(\.dismiss) private var dismiss
    @Environment(\.openURL) private var openURL

    var body: some View {
        NavigationStack {
            Form {
                Section {
                    ForEach(Reminders.Kind.allCases) { kind in
                        if kind != .laundry || model.isLoggedIn {
                            ReminderToggle(kind: kind)
                        }
                    }
                } header: {
                    Text("Påminnelser")
                } footer: {
                    if model.remindersBlocked {
                        Button("Varsler er slått av for appen. Åpne innstillingene.") {
                            openURL(URL(string: UIApplication.openNotificationSettingsURLString)!)
                        }
                        .font(.footnote)
                    }
                }
                .listRowBackground(Color.card)
                if model.isLoggedIn {
                    Section("Konto") {
                        if let me = model.me { LabeledContent("Innlogget som", value: me.name) }
                        Button("Logg ut") { Task { await model.logout() } }.foregroundStyle(Color.rose)
                    }
                    .listRowBackground(Color.card)
                }
            }
            .wall()
            .navigationTitle("Innstillinger")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar { Button("Ferdig") { dismiss() } }
        }
        .foregroundStyle(Color.ink)
        .tint(.rose)
    }
}

private struct ReminderToggle: View {
    let kind: Reminders.Kind
    @AppStorage private var isOn: Bool
    @Environment(AppModel.self) private var model

    init(kind: Reminders.Kind) {
        self.kind = kind
        _isOn = AppStorage(wrappedValue: false, kind.key, store: Shared.defaults)
    }

    var body: some View {
        Toggle(isOn: $isOn) {
            Text(kind.title)
            Text(kind.detail)
        }
        .onChange(of: isOn) { Task { await model.askForReminders() } }
    }
}
