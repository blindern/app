import SwiftUI

struct TodayView: View {
    @Environment(AppModel.self) private var model
    @State private var showsSettings = false
    @State private var showsHours = false

    var body: some View {
        NavigationStack {
            TimelineView(.periodic(from: .now, by: 20)) { _ in
                content(now: Clock.now)
            }
            .toolbar {
                Button("Innstillinger", systemImage: "gearshape") { showsSettings = true }
            }
            .sheet(isPresented: $showsSettings) { SettingsView() }
            .sheet(isPresented: $showsHours) { HoursView(hours: model.plan?.hours ?? []) }
        }
    }

    private func content(now: Date) -> some View {
        ScrollView {
            VStack(spacing: 12) {
                if let plan = model.plan, let kitchen = Kitchen(plan: plan, now: now) {
                    KitchenCard(kitchen: kitchen, now: now, showHours: plan.hours == nil ? nil : { showsHours = true })
                } else if model.offline {
                    ContentUnavailableView(
                        "Får ikke hentet menyen", systemImage: "wifi.slash",
                        description: Text("Dra ned for å prøve igjen."))
                } else {
                    ProgressView().frame(maxWidth: .infinity, minHeight: 200)
                }
                ForEach(model.bookings.filter { !$0.isDone(now: now) }) { BookingCard(booking: $0, now: now) }
                if let events = model.plan?.events(from: now).prefix(3), !events.isEmpty {
                    VStack(alignment: .leading, spacing: 14) {
                        Label("Arrangementer", systemImage: Event.icon).font(.headline).foregroundStyle(Color.rose)
                        ForEach(events, id: \.event) { EventRow(event: $0.event, now: now) }
                    }
                    .card()
                }
                LinksCard()
            }
            .padding(.horizontal, 16)
            .padding(.bottom, 24)
        }
        .refreshable { await model.refresh() }
        .wall()
        .screenTitle(Oslo.format(now, "EEEE d. MMMM").capitalizedFirst)
    }
}

struct KitchenCard: View {
    let kitchen: Kitchen
    let now: Date
    let showHours: (() -> Void)?

    var body: some View {
        VStack(alignment: .leading, spacing: 4) {
            Text(kitchen.label)
            Text(kitchen.dish)
                .font(.system(size: 38, weight: .semibold, design: .serif))
                .minimumScaleFactor(0.6)
                .lineLimit(3)
            if !kitchen.detail.isEmpty { Text(kitchen.detail) }
            Text(kitchen.status).padding(.top, 2)
            if !kitchen.today.meals.isEmpty {
                DayBar(day: kitchen.today, now: now, labels: true).padding(.top, 10)
            }
            ForEach(kitchen.today.meals.filter { !$0.isInHall }, id: \.self) { meal in
                Text("\(meal.name) \(meal.from.asClock)–\(meal.to.asClock)").font(.footnote).padding(.top, 6)
            }
            if let showHours {
                Button(action: showHours) {
                    HStack(spacing: 4) {
                        Text("Vanlige åpningstider").fontWeight(.semibold)
                        Image(systemName: "chevron.right").font(.footnote.weight(.semibold))
                    }
                    .frame(minHeight: 44)
                    .contentShape(.rect)
                }
                .buttonStyle(.plain)
                .padding(.top, 4).padding(.bottom, -14)
            }
        }
        .foregroundStyle(Color.roof)
        .card(.sun)
    }
}

struct EventRow: View {
    let event: Event
    let now: Date

    var body: some View {
        VStack(alignment: .leading, spacing: 2) {
            Text(event.when(now: now)).font(.subheadline).foregroundStyle(Color.dim)
            Text(event.title).fontWeight(.medium)
            if let place = event.place { Text(place).font(.subheadline).foregroundStyle(Color.dim) }
        }
        .accessibilityElement(children: .combine)
    }
}

struct BookingCard: View {
    let booking: Booking
    let now: Date
    @Environment(AppModel.self) private var model
    @State private var asks = false

    var body: some View {
        VStack(alignment: .leading, spacing: 12) {
            VStack(alignment: .leading, spacing: 2) {
                Text(title).font(.headline)
                Text(detail).font(.subheadline).foregroundStyle(Color.dim)
            }
            if booking.canCheckIn(now: now) {
                Button("Jeg er her") { Task { await model.checkIn(booking.id) } }.buttonStyle(.main)
            }
            if !booking.checkedIn {
                Button("Gi fra meg tiden") { asks = true }.buttonStyle(.quiet)
                    .confirmationDialog("Gi fra deg tiden \(clock(0))?", isPresented: $asks, titleVisibility: .visible) {
                        Button("Gi fra meg tiden", role: .destructive) { Task { await model.release(booking.id) } }
                    }
            }
        }
        .card()
    }

    private func clock(_ hours: Double) -> String {
        Oslo.format(booking.date.addingTimeInterval(hours * 3600), "HH.mm")
    }

    private var title: String {
        if now >= booking.date.addingTimeInterval(3600) { return "Tørk nå, til \(clock(2))" }
        if now >= booking.date { return booking.checkedIn ? "Vasker nå, til \(clock(1))" : "Vasketiden din er nå" }
        return "Vasketid \(Oslo.relative(booking.date, now: now)) \(clock(0))"
    }

    private var detail: String {
        let dryers = booking.dryers == 0
            ? "Ingen tørketrommel"
            : "\(booking.dryers == 1 ? "1 tørketrommel" : "\(booking.dryers) tørketromler") fra \(clock(1))"
        return "\(booking.roomName), \(booking.machines.machines). \(dryers)"
    }
}

struct LinksCard: View {
    private let links = [
        ("Hjemmesiden", "house", "https://www.blindern-studenterhjem.no/"),
        ("Internsiden", "lock", "https://foreningenbs.no/intern/"),
        ("Wiki", "book", "https://foreningenbs.no/confluence/"),
        ("Småbruket", "tree", "https://foreningenbs.no/smaabruket/"),
        ("Slack", "bubble.left.and.bubble.right", "https://foreningenbs.no/slack/"),
    ]

    var body: some View {
        VStack(spacing: 0) {
            ForEach(links, id: \.0) { name, icon, url in
                Link(destination: URL(string: url)!) {
                    HStack(spacing: 12) {
                        Image(systemName: icon).frame(width: 26).foregroundStyle(Color.rose)
                        Text(name)
                        Spacer()
                        Image(systemName: "arrow.up.right").font(.footnote).foregroundStyle(Color.dim)
                    }
                    .frame(minHeight: 46)
                    .contentShape(.rect)
                }
                .foregroundStyle(Color.ink)
                if name != links.last?.0 { Divider().overlay(Color.line) }
            }
        }
        .padding(.vertical, -10)
        .card()
    }
}

/// The regular hours only, as nobody registers the exceptions.
struct HoursView: View {
    let hours: [Hours]
    @Environment(\.dismiss) private var dismiss

    var body: some View {
        NavigationStack {
            List {
                ForEach(hours, id: \.days) { group in
                    Section(group.days) {
                        ForEach(group.meals, id: \.self) { meal in
                            LabeledContent {
                                Text("\(meal.from.asClock)–\(meal.to.asClock)").monospacedDigit().foregroundStyle(Color.ink)
                            } label: {
                                Text(meal.name)
                                if meal.isInHall { Text("Matsalen stenger \(meal.closes.asClock)") }
                            }
                        }
                    }
                    .listRowBackground(Color.card)
                    .listRowSeparatorTint(.line)
                }
                Section {
                    Link("Mer om måltidene på wikien", destination: URL(string: "https://foreningenbs.no/confluence/x/eQYf")!)
                        .foregroundStyle(Color.rose)
                } footer: {
                    Text("Tidene kan være annerledes i ferier og på enkelte dager.")
                }
                .listRowBackground(Color.card)
            }
            .wall()
            .navigationTitle("Vanlige åpningstider")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar { Button("Ferdig") { dismiss() } }
        }
        .foregroundStyle(Color.ink)
        .tint(.rose)
    }
}
