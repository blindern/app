import SwiftUI

struct LaundryView: View {
    @Environment(AppModel.self) private var model
    @AppStorage("laundryRoom") private var roomID = "nordfloy"
    @State private var date: Date? = Oslo.calendar.startOfDay(for: Clock.now)
    @State private var rooms: [LaundryRoom] = []
    @State private var failed = false
    @State private var selected: LaundryRoom.Slot?
    @State private var top = ListTop(hour: Oslo.calendar.component(.hour, from: Clock.now), offset: 0)

    var body: some View {
        NavigationStack {
            Group {
                if !model.isLoggedIn {
                    LoginPrompt(
                        title: "Bestill vasketid", icon: "washer",
                        text: "Logg inn for å se ledige maskiner og bestille.")
                } else if let room = rooms.first(where: { $0.id == roomID }) {
                    schedule(room)
                } else if failed {
                    ScrollView {
                        ContentUnavailableView(
                            "Får ikke hentet vasketidene", systemImage: "wifi.slash",
                            description: Text("Dra ned for å prøve igjen."))
                    }
                    .refreshable { await load() }
                    .wall()
                } else {
                    ProgressView().frame(maxWidth: .infinity, maxHeight: .infinity).background(Color.wall)
                }
            }
            .screenTitle("Vaskeri")
        }
        .onChange(of: model.isLoggedIn) { rooms = [] }
        .task(id: model.isLoggedIn) {
            while model.isLoggedIn, !Task.isCancelled {
                await load()
                try? await Task.sleep(for: .seconds(20))
            }
        }
    }

    private func schedule(_ room: LaundryRoom) -> some View {
        VStack(spacing: 0) {
            VStack(spacing: 10) {
                Picker("Vaskeri", selection: $roomID) {
                    Text("Vestfløy").tag("vestfloy")
                    Text("Nordfløy").tag("nordfloy")
                }
                .pickerStyle(.segmented)
                DayStrip(days: days, date: Binding { date } set: { day in withAnimation { date = day } })
                Text("Prøveversjon: Bestillingene er ikke ekte ennå.").font(.footnote).foregroundStyle(Color.dim)
            }
            .padding(.horizontal, 16).padding(.bottom, 10)
            .background(Color.wall)
            .zIndex(1)
            ScrollView(.horizontal) {
                HStack(spacing: 0) {
                    ForEach(days, id: \.self) { day in
                        SlotList(
                            room: room, slots: room.slots.filter { $0.start.hasPrefix(Oslo.day(day)) },
                            isShown: day == date, top: $top, open: { selected = $0 }, refresh: load
                        )
                        .containerRelativeFrame(.horizontal)
                        .accessibilityHidden(day != date)
                    }
                }
                .scrollTargetLayout()
            }
            .scrollTargetBehavior(.paging)
            .scrollPosition(id: $date)
            .scrollIndicators(.hidden)
            .scrollClipDisabled()
        }
        .background(Color.wall)
        .sheet(item: $selected) { slot in
            BookingSheet(room: room, slot: room.slots.first { $0.id == slot.id } ?? slot, changed: load)
        }
    }

    private var days: [Date] {
        let today = Oslo.calendar.startOfDay(for: Clock.now)
        return (0...7).map { Oslo.adding(days: $0, to: today) }
    }

    private func load() async {
        // The app can stay in memory past midnight.
        if let date, date < days[0] { self.date = days[0] }
        let done = await model.attempt(silent: true) { rooms = try await model.api.laundry() }
        if !Task.isCancelled { failed = !done }
    }
}

/// The hour at the top of the list, and how far into it. The same for all days and rooms.
private struct ListTop: Equatable {
    let hour: Int
    let offset: Double
}

private struct SlotList: View {
    let room: LaundryRoom
    let slots: [LaundryRoom.Slot]
    let isShown: Bool
    @Binding var top: ListTop
    let open: (LaundryRoom.Slot) -> Void
    let refresh: () async -> Void
    @State private var scroll = ScrollPosition()
    @State private var height = 0.0
    @State private var latest = Latest()

    /// Not observed, as it changes all the time while scrolling.
    private final class Latest {
        var y = 0.0
        var isScrolling = false
    }

    var body: some View {
        ScrollView {
            Group {
                if slots.isEmpty {
                    Text("Ingen tider å bestille.").foregroundStyle(Color.dim).padding(.top, 40)
                } else {
                    VStack(spacing: 0) {
                        ForEach(slots) { slot in
                            SlotRow(room: room, slot: slot) { open(slot) }
                            if slot.id != slots.last?.id { Divider().overlay(Color.line) }
                        }
                    }
                    .onGeometryChange(for: Double.self) { $0.size.height } action: { height = $0 }
                    .padding(.horizontal, 16)
                    .background(Color.card, in: .rect(cornerRadius: 18))
                }
            }
            .frame(maxWidth: .infinity)
            .padding(.horizontal, 16).padding(.bottom, 24)
        }
        // Shows the list behind the tab bar, as on the other tabs.
        .scrollClipDisabled()
        .scrollPosition($scroll)
        .onScrollGeometryChange(for: Double.self) { $0.contentOffset.y + $0.contentInsets.top } action: { _, new in
            latest.y = new
        }
        .onScrollPhaseChange { _, new in
            if new == .idle, isShown { save() }
            latest.isScrolling = new != .idle && new != .animating
        }
        // The list can still be moving when another day is picked.
        .onChange(of: isShown) { if !isShown { save() } }
        .onChange(of: top) { restore() }
        .onChange(of: height) { restore() }
        .onChange(of: slots.map(\.hour)) { restore() }
        .refreshable { await refresh() }
    }

    private var rowHeight: Double { height / Double(max(1, slots.count)) }

    private func save() {
        guard latest.isScrolling, !slots.isEmpty, height > 0 else { return }
        let y = max(0, latest.y)
        let index = min(Int(y / rowHeight), slots.count - 1)
        top = ListTop(hour: slots[index].hour, offset: y - Double(index) * rowHeight)
    }

    /// Some days start later or end earlier, and then show the closest hour.
    private func restore() {
        guard !slots.isEmpty, height > 0 else { return }
        let index = slots.firstIndex { $0.hour >= top.hour } ?? slots.count - 1
        scroll.scrollTo(y: Double(index) * rowHeight + (slots[index].hour == top.hour ? top.offset : 0))
    }
}

private extension LaundryRoom.Slot {
    var hour: Int { Int(start.suffix(2)) ?? 0 }
    /// Nothing more can be started after ten past.
    var isStarted: Bool { Clock.now >= date.addingTimeInterval(10 * 60) }
}

private struct DayStrip: View {
    let days: [Date]
    @Binding var date: Date?

    var body: some View {
        HStack(spacing: 0) {
            ForEach(days, id: \.self) { day in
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
            .padding(.vertical, 8)
            .frame(minHeight: 60)
            .contentShape(.rect)
        }
        .buttonStyle(.plain)
    }

    private var text: String {
        if let mine = slot.mine {
            return mine.dryers > 0 ? "Din, tørk \(Oslo.format(slot.date.addingTimeInterval(3600), "HH.mm"))" : "Din"
        }
        if slot.unclaimed > 0 {
            return slot.unclaimed == 1 ? "1 maskin er ikke tatt i bruk" : "\(slot.unclaimed) maskiner er ikke tatt i bruk"
        }
        return switch slot.free {
        case 0: slot.isStarted ? "I gang" : "Fullt"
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
                if canBook { choices }
                if !slot.bookings.isEmpty {
                    VStack(alignment: .leading, spacing: 0) {
                        Text("Bestilt av").font(.headline).padding(.bottom, 4)
                        ForEach(slot.bookings, id: \.self) { booking in
                            Divider().overlay(Color.line)
                            HStack {
                                Text(booking.name)
                                Spacer()
                                Text(detail(booking)).foregroundStyle(Color.dim)
                            }
                            .padding(.vertical, 11)
                            .accessibilityElement(children: .combine)
                        }
                    }
                }
            }
            .padding(20).padding(.top, 8)
        }
        .foregroundStyle(Color.ink)
        .presentationDetents([.medium, .large])
        .presentationDragIndicator(.visible)
        .presentationBackground(Color.card)
        .onAppear { machines = slot.mine?.machines ?? 1 }
    }

    private var canBook: Bool { slot.free > 0 || slot.mine != nil }

    private func detail(_ booking: LaundryRoom.Slot.Entry) -> String {
        let unused = slot.unclaimed > 0 && !booking.checkedIn
        return booking.machines.machines + (unused ? ", ikke tatt i bruk" : "")
    }

    private var choices: some View {
        VStack(alignment: .leading, spacing: 16) {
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
        let drying = if slot.hour == 23 {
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
