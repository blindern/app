import SwiftUI

struct LaundryView: View {
    @Environment(AppModel.self) private var model
    @AppStorage("laundryRoom") private var roomID = "nordfloy"
    @State private var date = Oslo.calendar.startOfDay(for: Clock.now)
    @State private var rooms: [LaundryRoom] = []
    @State private var failed = false
    @State private var selected: LaundryRoom.Slot?

    var body: some View {
        NavigationStack {
            Group {
                if model.isLoggedIn {
                    schedule
                } else {
                    LoginPrompt(title: "Vasketider", text: "Logg inn for å se ledige maskiner og bestille.")
                }
            }
            .navigationTitle("Vaskeri")
        }
    }

    private var schedule: some View {
        ScrollView {
            VStack(spacing: 14) {
                Picker("Vaskeri", selection: $roomID) {
                    Text("Vestfløy").tag("vestfloy")
                    Text("Nordfløy").tag("nordfloy")
                }
                .pickerStyle(.segmented)
                DayStrip(date: $date)
                Text("Prøveversjon: Bestillingene er ikke ekte ennå.").font(.footnote).foregroundStyle(Color.dim)
                if let room {
                    if room.slots.isEmpty {
                        Text("Ingen tider å bestille.").foregroundStyle(Color.dim).padding(.top, 40)
                    } else {
                        LazyVStack(spacing: 0) {
                            ForEach(room.slots) { slot in
                                SlotRow(room: room, slot: slot) { selected = slot }
                                if slot.id != room.slots.last?.id { Divider().overlay(Color.line) }
                            }
                        }
                        .padding(.horizontal, 16).padding(.vertical, 4)
                        .background(Color.card, in: .rect(cornerRadius: 18))
                    }
                } else if failed {
                    ContentUnavailableView(
                        "Får ikke hentet vasketidene", systemImage: "wifi.slash",
                        description: Text("Dra ned for å prøve igjen."))
                } else {
                    ProgressView().padding(.top, 60)
                }
            }
            .padding(.horizontal, 16).padding(.bottom, 24)
        }
        .refreshable { await load() }
        .wall()
        .task(id: date) {
            rooms = []
            while !Task.isCancelled {
                await load()
                try? await Task.sleep(for: .seconds(20))
            }
        }
        .sheet(item: $selected) { slot in
            if let room {
                BookingSheet(room: room, slot: slot) { await load() }
            }
        }
    }

    private var room: LaundryRoom? { rooms.first { $0.id == roomID } }

    private func load() async {
        // The app can stay in memory past midnight.
        date = max(date, Oslo.calendar.startOfDay(for: Clock.now))
        let date = date
        let done = await model.attempt(silent: true) {
            let rooms = try await model.api.laundry(on: date)
            if date == self.date { self.rooms = rooms }
        }
        if !Task.isCancelled { failed = !done }
    }
}

private struct DayStrip: View {
    @Binding var date: Date

    var body: some View {
        HStack(spacing: 0) {
            ForEach(0..<8) { offset in
                let day = Oslo.adding(days: offset, to: Oslo.calendar.startOfDay(for: Clock.now))
                let isSelected = day == date
                Button { date = day } label: {
                    VStack(spacing: 1) {
                        Text(Oslo.format(day, "EEE").replacingOccurrences(of: ".", with: "")).font(.footnote)
                            .foregroundStyle(isSelected ? Color.wall : .dim)
                        Text(Oslo.format(day, "d")).fontWeight(.semibold).monospacedDigit()
                            .foregroundStyle(isSelected ? Color.wall : .ink)
                    }
                    .frame(maxWidth: .infinity, minHeight: 50)
                    .background(isSelected ? Color.ink : .clear, in: .rect(cornerRadius: 12))
                    .contentShape(.rect)
                }
                .buttonStyle(.plain)
                .accessibilityLabel(Oslo.format(day, "EEEE d. MMMM"))
                .accessibilityAddTraits(isSelected ? .isSelected : [])
            }
        }
    }
}

private struct SlotRow: View {
    let room: LaundryRoom
    let slot: LaundryRoom.Slot
    let open: () -> Void

    var body: some View {
        Button(action: open) {
            HStack {
                VStack(alignment: .leading, spacing: 1) {
                    Text(Oslo.format(slot.date, "HH.mm")).fontWeight(.semibold).monospacedDigit()
                    Text(text).font(.subheadline).foregroundStyle(Color.dim)
                }
                Spacer()
                if slot.unclaimed > 0, slot.mine == nil {
                    Text("Kapre").fontWeight(.semibold)
                        .padding(.horizontal, 14).padding(.vertical, 8)
                        .foregroundStyle(Color.onRose)
                        .background(Color.rose, in: .rect(cornerRadius: 11))
                } else {
                    dots
                }
            }
            .frame(minHeight: 60)
            .contentShape(.rect)
        }
        .buttonStyle(.plain)
        .disabled(slot.free == 0 && slot.mine == nil)
    }

    private var text: String {
        if let mine = slot.mine {
            return mine.dryers > 0 ? "Din, tørk \(Oslo.format(slot.date.addingTimeInterval(3600), "HH.mm"))" : "Din"
        }
        if slot.unclaimed > 0 {
            return slot.unclaimed == 1 ? "1 maskin er ikke tatt i bruk" : "\(slot.unclaimed) maskiner er ikke tatt i bruk"
        }
        return switch slot.free {
        case 0: "Fullt"
        case 1: "1 ledig"
        default: "\(slot.free) ledige"
        }
    }

    private var dots: some View {
        let mine = slot.mine?.machines ?? 0
        return HStack(spacing: 5) {
            ForEach(0..<room.washers, id: \.self) { index in
                let isMine = index < mine, isFree = index >= room.washers - slot.free
                Circle()
                    .fill(isMine ? Color.rose : isFree ? .clear : .taken)
                    .strokeBorder(isMine || isFree ? Color.rose : .taken, lineWidth: 2)
                    .frame(width: 15, height: 15)
            }
        }
        .accessibilityHidden(true)
    }
}

private struct BookingSheet: View {
    let room: LaundryRoom
    let slot: LaundryRoom.Slot
    let changed: () async -> Void
    @Environment(AppModel.self) private var model
    @Environment(\.dismiss) private var dismiss
    @State private var machines = 1
    @State private var working = false

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 16) {
                VStack(alignment: .leading, spacing: 2) {
                    Text("\(Oslo.relative(slot.date, now: Clock.now).capitalizedFirst) \(clock(0, 0))–\(clock(1, 0))")
                        .font(.title2.bold())
                    Text("\(room.name), \(available) av \(room.washers) ledige").foregroundStyle(Color.dim)
                }
                HStack(spacing: 8) {
                    ForEach(1...room.washers, id: \.self) { count in
                        Button { machines = count } label: {
                            Text("\(count)")
                                .font(.title3.weight(.semibold))
                                .frame(maxWidth: .infinity, minHeight: 50)
                                .foregroundStyle(count == machines ? Color.onRose : .ink)
                                .background(count == machines ? Color.rose : .blush, in: .rect(cornerRadius: 13))
                                .opacity(options.contains(count) ? 1 : 0.35)
                        }
                        .disabled(!options.contains(count))
                        .accessibilityLabel(count.machines)
                        .accessibilityAddTraits(count == machines ? .isSelected : [])
                    }
                }
                .buttonStyle(.plain)
                Text(rules).font(.subheadline).foregroundStyle(Color.dim)
                VStack(spacing: 10) {
                    if machines != slot.mine?.machines {
                        Button(action) {
                            run { await model.book(room: room.id, start: slot.start, machines: machines) }
                        }
                        .buttonStyle(.main)
                    }
                    if let mine = slot.mine, !mine.checkedIn {
                        Button("Gi fra meg tiden") { run { await model.release(mine.id) } }.buttonStyle(.quiet)
                    }
                }
                .disabled(working)
            }
            .padding(20).padding(.top, 8)
        }
        .foregroundStyle(Color.ink)
        .presentationDetents([.medium])
        .presentationDragIndicator(.visible)
        .presentationBackground(Color.card)
        .onAppear { machines = slot.mine?.machines ?? 1 }
    }

    /// Machines in use can't be given back.
    private var options: ClosedRange<Int> {
        let fewest = slot.mine.map { $0.checkedIn ? $0.machines : 1 } ?? 1
        return fewest...max(fewest, available)
    }

    private var available: Int { slot.free + (slot.mine?.machines ?? 0) }

    private var action: String {
        if slot.mine != nil { return "Endre til \(machines.machines)" }
        return "\(slot.unclaimed > 0 ? "Kapre" : "Bestill") \(machines.machines)"
    }

    private var rules: String {
        let dryers = min(machines, slot.dryers)
        let drying = if Oslo.calendar.component(.hour, from: slot.date) == 23 {
            "Vaskeriet stenger 00.00, så tørk følger ikke med."
        } else if dryers == 0 {
            "Det er ingen tørketromler igjen til denne timen."
        } else if dryers < machines {
            "Bare \(dryers == 1 ? "1 tørketrommel" : "\(dryers) tørketromler") \(clock(1, 0))–\(clock(2, 0)) følger med."
        } else {
            "Tørk \(clock(1, 0))–\(clock(2, 0)) følger med."
        }
        return "\(drying) Start maskinen innen \(clock(0, 10)). Etter \(clock(0, 5)) kan andre kapre den."
    }

    private func clock(_ hours: Double, _ minutes: Double) -> String {
        Oslo.format(slot.date.addingTimeInterval(hours * 3600 + minutes * 60), "HH.mm")
    }

    private func run(_ change: @escaping () async -> Bool) {
        working = true
        Task {
            _ = await change()
            await changed()
            dismiss()
        }
    }
}
