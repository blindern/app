import ContactsUI
import SwiftUI

struct ResidentsView: View {
    @Environment(AppModel.self) private var model

    var body: some View {
        if model.isLoggedIn {
            NavigationStack { ResidentList() }
        } else {
            NavigationStack {
                LoginPrompt(
                    title: "Finn en beboer", icon: "person.2",
                    text: "Logg inn for å se navn og telefonnummer."
                )
                .screenTitle("Beboere")
            }
        }
    }
}

/// Holds the residents, so that they and an open resident are gone after logout.
private struct ResidentList: View {
    @Environment(AppModel.self) private var model
    @State private var residents: [Resident]?
    @State private var failed = false
    @State private var search = ""

    var body: some View {
        List(matches) { resident in
            NavigationLink(value: resident) {
                VStack(alignment: .leading, spacing: 2) {
                    Text(resident.name)
                    if !resident.groups.isEmpty {
                        Text(resident.groups.joined(separator: ", ")).font(.subheadline).foregroundStyle(Color.dim)
                    }
                }
            }
            .listRowBackground(Color.card)
            .listRowSeparatorTint(.line)
        }
        .overlay {
            if residents == nil {
                if failed {
                    ContentUnavailableView("Får ikke hentet beboerne", systemImage: "wifi.slash")
                } else {
                    ProgressView()
                }
            } else if matches.isEmpty {
                ContentUnavailableView.search(text: search)
            }
        }
        .searchable(text: $search, placement: .navigationBarDrawer(displayMode: .always), prompt: "Navn eller gruppe")
        .autocorrectionDisabled()
        .contentMargins(.top, 12, for: .scrollContent)
        .refreshable { await load() }
        .wall()
        .screenTitle("Beboere")
        .navigationDestination(for: Resident.self) { ResidentView(resident: $0) }
        .task { await load() }
    }

    private var matches: [Resident] {
        let words = search.split(separator: " ")
        return (residents ?? []).filter { resident in
            let text = ([resident.name] + resident.groups).joined(separator: " ")
            return words.allSatisfy { text.localizedStandardContains($0) }
        }
    }

    private func load() async {
        failed = !(await model.attempt(silent: true) {
            let locale = Oslo.calendar.locale
            residents = try await model.api.residents()
                .sorted { $0.name.compare($1.name, locale: locale) == .orderedAscending }
        })
    }
}

private struct ResidentView: View {
    let resident: Resident
    @State private var saves = false

    var body: some View {
        ScrollView {
            VStack(spacing: 12) {
                if let phone = resident.phone {
                    HStack(spacing: 12) {
                        Link(destination: URL(string: "tel:\(phone)")!) { Label("Ring", systemImage: "phone.fill") }
                        Link(destination: URL(string: "sms:\(phone)")!) { Label("Melding", systemImage: "message.fill") }
                    }
                    .buttonStyle(.main)
                    row("Telefon", phone)
                    Button("Lagre som kontakt") { saves = true }.buttonStyle(.quiet)
                } else {
                    row("Telefon", "Ikke registrert")
                }
                if !resident.groups.isEmpty { row("Grupper", resident.groups.joined(separator: ", ")) }
            }
            .padding(.horizontal, 16)
        }
        .wall()
        .navigationTitle(resident.name)
        .navigationBarTitleDisplayMode(.large)
        .sheet(isPresented: $saves) { NewContact(resident: resident).ignoresSafeArea() }
    }

    private func row(_ title: String, _ value: String) -> some View {
        VStack(alignment: .leading, spacing: 2) {
            Text(title).font(.subheadline).foregroundStyle(Color.dim)
            Text(value).textSelection(.enabled)
        }
        .card()
    }
}

private struct NewContact: UIViewControllerRepresentable {
    let resident: Resident
    @Environment(\.dismiss) private var dismiss

    func makeUIViewController(context: Context) -> UINavigationController {
        let contact = CNMutableContact()
        let name = PersonNameComponentsFormatter().personNameComponents(from: resident.name)
        contact.givenName = [name?.givenName, name?.middleName].compactMap(\.self).joined(separator: " ")
        contact.familyName = name?.familyName ?? ""
        if let phone = resident.phone {
            contact.phoneNumbers = [
                CNLabeledValue(label: CNLabelPhoneNumberMobile, value: CNPhoneNumber(stringValue: phone))
            ]
        }
        let controller = CNContactViewController(forNewContact: contact)
        controller.delegate = context.coordinator
        return UINavigationController(rootViewController: controller)
    }

    func updateUIViewController(_ controller: UINavigationController, context: Context) {}
    func makeCoordinator() -> Coordinator { Coordinator { dismiss() } }

    final class Coordinator: NSObject, CNContactViewControllerDelegate {
        let done: () -> Void
        init(done: @escaping () -> Void) { self.done = done }
        func contactViewController(_ controller: CNContactViewController, didCompleteWith contact: CNContact?) { done() }
    }
}
