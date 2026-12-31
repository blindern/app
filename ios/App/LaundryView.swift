import SwiftUI

struct LaundryView: View {
    @Environment(AppModel.self) private var model
    @AppStorage("laundryRoom") private var roomID = "nordfloy"
    @State private var date = Oslo.calendar.startOfDay(for: Clock.now)
    @State private var rooms: [LaundryRoom] = []
    @State private var roomsDate: Date?
    @State private var failed = false
    @State private var selected: LaundryRoom.Slot?
    @State private var scroll = ScrollPosition()
    @State private var hours = HourPosition()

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
            .navigationBarTitleDisplayMode(.inline)
        }
        .onChange(of: model.isLoggedIn) {
            rooms = []
            roomsDate = nil
        }
    }

    private var schedule: some View {
        ScrollView {
            Group {
                if failed, !isCurrent {
                    ContentUnavailableView(
                        "Får ikke hentet vasketidene", systemImage: "wifi.slash",
                        description: Text("Dra ned for å prøve igjen."))
                } else if let room {
                    if room.slots.isEmpty {
                        Text("Ingen tider å bestille.").foregroundStyle(Color.dim).padding(.top, 40)
                    } else {
                        VStack(spacing: 0) {
                            ForEach(room.slots) { slot in
                                SlotRow(room: room, slot: slot) { selected = slot }
                                if slot.id != room.slots.last?.id { Divider().overlay(Color.line) }
                            }
                        }
                        .onGeometryChange(for: Double.self) { $0.size.height } action: { hours.listHeight = $0 }
                        .padding(.horizontal, 16)
                        .background(Color.card, in: .rect(cornerRadius: 18))
                        .disabled(!isCurrent)
                        .opacity(isCurrent ? 1 : 0.5)
                    }
                } else {
                    ProgressView().padding(.top, 60)
                }
            }
            .frame(maxWidth: .infinity)
            .padding(.horizontal, 16).padding(.bottom, 24)
        }
        .scrollPosition($scroll)
        .onScrollGeometryChange(for: ScrollGeometry.self) { $0 } action: { _, geometry in hours.geometry = geometry }
        .refreshable { await load() }
        .safeAreaInset(edge: .top, spacing: 0) { choices }
        .wall()
        .task(id: date) {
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

    private var choices: some View {
        VStack(spacing: 10) {
            Picker("Vaskeri", selection: Binding { roomID } set: { id in keepHour { roomID = id } }) {
                Text("Vestfløy").tag("vestfloy")
                Text("Nordfløy").tag("nordfloy")
            }
            .pickerStyle(.segmented)
            DayStrip(date: Binding { date } set: { day in keepHour { date = day } })
            Text("Prøveversjon: Bestillingene er ikke ekte ennå.").font(.footnote).foregroundStyle(Color.dim)
        }
        .padding(.horizontal, 16).padding(.bottom, 10)
        .background(Color.wall)
    }

    private var room: LaundryRoom? { rooms.first { $0.id == roomID } }

    private var isCurrent: Bool { roomsDate == date }

    private func load() async {
        // The app can stay in memory past midnight.
        date = max(date, Oslo.calendar.startOfDay(for: Clock.now))
        let day = date
        let done = await model.attempt(silent: true) {
            let loaded = try await model.api.laundry(on: day)
            guard day == date else { return }
            let isNewDay = !isCurrent
            rooms = loaded
            roomsDate = day
            if isNewDay { restoreHour() }
        }
        if !Task.isCancelled, day == date { failed = !done }
    }

    private func keepHour(_ change: () -> Void) {
        if isCurrent { hours.save(room) }
        change()
        if isCurrent { restoreHour() }
    }

    private func restoreHour() {
        if let y = hours.offset(in: room) { scroll.scrollTo(y: y) }
    }
}

/// Keeps the same hour at the top when the room or day changes, as some days start later or end earlier.
private final class HourPosition {
    var geometry: ScrollGeometry?
    var listHeight = 0.0
    private var rowHeight = 0.0
    private var hour: Int?
    private var offset = 0.0

    func save(_ room: LaundryRoom?) {
        guard let geometry, let slots = room?.slots, !slots.isEmpty, listHeight > 0 else { return }
        rowHeight = listHeight / Double(slots.count)
        let y = max(0, geometry.contentOffset.y + geometry.contentInsets.top)
        let end = geometry.contentSize.height - geometry.containerSize.height
        let index = min(Int(y / rowHeight), slots.count - 1)
        let top = slots[index].hour
        // This day doesn't reach the hour, so keep it for the next one.
        if let hour, (hour < top && y < 1) || (hour > top && y > end - 1) { return }
        hour = top
        offset = y - Double(index) * rowHeight
    }

    func offset(in room: LaundryRoom?) -> Double? {
        guard let hour, let slots = room?.slots, !slots.isEmpty else { return nil }
        let index = slots.firstIndex { $0.hour >= hour } ?? slots.count - 1
        return Double(index) * rowHeight + (slots[index].hour == hour ? offset : 0)
    }
}

private extension LaundryRoom.Slot {
    var hour: Int { Oslo.calendar.component(.hour, from: date) }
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
