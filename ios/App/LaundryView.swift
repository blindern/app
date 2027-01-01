import SwiftUI

struct LaundryView: View {
    @Environment(AppModel.self) private var model
    @AppStorage("laundryRoom") private var roomID = "nordfloy"
    @State private var date: Date? = Oslo.calendar.startOfDay(for: Clock.now)
    @State private var laundry: Laundry?
    @State private var failed = false
    @State private var selected: Selection?
    @State private var top = ListTop(hour: Oslo.calendar.component(.hour, from: Clock.now), offset: 0)

    var body: some View {
        NavigationStack {
            Group {
                if !model.isLoggedIn {
                    LoginPrompt(
                        title: "Bestill vasketid", icon: "washer",
                        text: "Logg inn for å se ledige maskiner og bestille.")
                } else if let laundry, let room = laundry.rooms.first(where: { $0.id == roomID }) {
                    schedule(room, notice: laundry.notice)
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
        .onChange(of: model.isLoggedIn) { laundry = nil }
        .task(id: model.isLoggedIn) {
            while model.isLoggedIn, !Task.isCancelled {
                await load()
                try? await Task.sleep(for: .seconds(20))
            }
        }
    }

    private func schedule(_ room: LaundryRoom, notice: String?) -> some View {
        VStack(spacing: 0) {
            VStack(spacing: 10) {
                Picker("Vaskeri", selection: $roomID) {
                    Text("Vestfløy").tag("vestfloy")
                    Text("Nordfløy").tag("nordfloy")
                }
                .pickerStyle(.segmented)
                if let notice {
                    Text(notice).font(.footnote.weight(.medium)).foregroundStyle(Color.roof)
                        .padding(.horizontal, 12).padding(.vertical, 8)
                        .frame(maxWidth: .infinity, alignment: .leading)
                        .background(Color.sun, in: .rect(cornerRadius: 12))
                }
                DayStrip(days: days, date: Binding { date } set: { day in withAnimation { date = day } })
                MachineHeader(washers: room.washers).padding(.horizontal, SlotList.inset)
            }
            .padding(.horizontal, 16).padding(.bottom, 6)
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
        .sheet(item: $selected) { selection in
            if let slot = room.slots.first(where: { $0.id == selection.id }) {
                BookingSheet(room: room, slot: slot, machines: selection.machines, changed: load)
            } else {
                Text("Timen er over.").presentationDetents([.medium])
            }
        }
    }

    private var days: [Date] {
        let today = Oslo.calendar.startOfDay(for: Clock.now)
        return (0...7).map { Oslo.adding(days: $0, to: today) }
    }

    private func load() async {
        // The app can stay in memory past midnight.
        if let date, date < days[0] { self.date = days[0] }
        let done = await model.attempt(silent: true) { laundry = try await model.api.laundry() }
        if !Task.isCancelled { failed = !done }
    }
}

/// An hour, and the machines to begin with there.
private struct Selection: Identifiable {
    let id: LaundryRoom.Slot.ID
    let machines: [Int]
}

/// The hour at the top of the list, and how far into it. The same for all days and rooms.
private struct ListTop: Equatable {
    let hour: Int
    let offset: Double
}

private struct SlotList: View {
    static let inset = 10.0
    let room: LaundryRoom
    let slots: [LaundryRoom.Slot]
    let isShown: Bool
    @Binding var top: ListTop
    let open: (Selection) -> Void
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
            VStack(alignment: .leading, spacing: 12) {
                if slots.isEmpty {
                    Text("Ingen tider å bestille.").foregroundStyle(Color.dim)
                        .frame(maxWidth: .infinity).padding(.top, 40)
                } else {
                    VStack(spacing: 0) {
                        ForEach(slots) { slot in
                            SlotRow(room: room, slot: slot) { open(Selection(id: slot.id, machines: $0)) }
                        }
                    }
                    .onGeometryChange(for: Double.self) { $0.size.height } action: { height = $0 }
                    .padding(.horizontal, Self.inset).padding(.vertical, 8)
                    .background(Color.card, in: .rect(cornerRadius: 18))
                }
                FaultList(room: room)
            }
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

private struct FaultList: View {
    let room: LaundryRoom

    var body: some View {
        ForEach(faults("Vaskemaskin", room.washers) + faults("Tørketrommel", room.dryers), id: \.self) {
            Text($0).font(.subheadline).foregroundStyle(Color.rose)
        }
        .padding(.horizontal, SlotList.inset)
    }

    private func faults(_ kind: String, _ machines: [LaundryRoom.Machine]) -> [String] {
        machines.compactMap { machine in
            machine.fault.map { "\(kind) \(machine.number) er ute av drift\($0.isEmpty ? "" : ": \($0)")" }
        }
    }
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

/// The hour, and then one column for each machine. A cell can cover several of them.
private struct MachineColumns<Label: View, Cell: Identifiable, Content: View>: View {
    let cells: [Cell]
    let span: (Cell) -> Int
    @ViewBuilder let label: Label
    @ViewBuilder let content: (Cell) -> Content
    private let gap = 4.0

    var body: some View {
        HStack(spacing: gap) {
            label.frame(width: 52, alignment: .leading)
            GeometryReader { box in
                let count = cells.map(span).reduce(0, +)
                let width = (box.size.width - gap * Double(count - 1)) / Double(count)
                HStack(spacing: gap) {
                    ForEach(cells) { cell in
                        content(cell).frame(width: width * Double(span(cell)) + gap * Double(span(cell) - 1))
                    }
                }
            }
        }
        .dynamicTypeSize(...DynamicTypeSize.xLarge)
    }
}

private struct MachineHeader: View {
    let washers: [LaundryRoom.Machine]

    var body: some View {
        MachineColumns(cells: washers) { _ in 1 } label: {
            Text("Maskin")
        } content: { washer in
            Text("\(washer.number)").strikethrough(washer.fault != nil)
                .foregroundStyle(washer.fault == nil ? Color.dim : .rose)
                .frame(maxWidth: .infinity)
        }
        .font(.footnote).foregroundStyle(Color.dim)
        .frame(height: 18)
        .accessibilityHidden(true)
    }
}

extension LaundryRoom.Machine: Identifiable {
    var id: Int { number }
}

private struct SlotRow: View {
    let room: LaundryRoom
    let slot: LaundryRoom.Slot
    let open: ([Int]) -> Void

    /// The same person on machines next to each other is one wide cell.
    private struct Cell: Identifiable {
        let id: Int
        var span = 1
        let booking: LaundryRoom.Slot.Entry?
        let isBroken: Bool
    }

    var body: some View {
        MachineColumns(cells: cells, span: \.span) {
            Button { open(slot.open ? room.available(slot) : slot.mine) } label: {
                Text(hours).font(.subheadline.weight(.semibold)).monospacedDigit()
                    .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .leading)
                    .contentShape(.rect)
            }
            .accessibilityLabel("\(hours), hele timen")
        } content: { cell in
            Button { open(slot.mine + (isFree(cell) && slot.open ? [cell.id] : [])) } label: {
                Text(text(cell)).font(.footnote.weight(cell.booking?.mine == true ? .semibold : .regular)).lineLimit(1)
                    .padding(.horizontal, 3)
                    .frame(maxWidth: .infinity, maxHeight: .infinity)
                    .foregroundStyle(cell.booking?.mine == true ? Color.onRose : .ink)
                    .background(fill(cell), in: .rect(cornerRadius: 8))
                    .overlay { if isFree(cell) { RoundedRectangle(cornerRadius: 8).strokeBorder(Color.taken, lineWidth: 1.5) } }
                    .contentShape(.rect)
            }
            .disabled(cell.isBroken && cell.booking == nil)
            .accessibilityLabel("\(hours), maskin \(Array(cell.id..<cell.id + cell.span).ranges), \(state(cell))")
        }
        .buttonStyle(.plain)
        .opacity(slot.open ? 1 : 0.6)
        .padding(.vertical, 2)
        .frame(height: 48)
    }

    private var hours: String { String(format: "%02d–%02d", slot.hour, slot.hour + 1) }

    private var cells: [Cell] {
        var cells: [Cell] = []
        for washer in room.washers {
            let booking = slot.bookings.first { $0.machine == washer.number }
            if let booking, let last = cells.last?.booking, last.name == booking.name, last.mine == booking.mine {
                cells[cells.count - 1].span += 1
            } else {
                cells.append(Cell(id: washer.number, booking: booking, isBroken: washer.fault != nil))
            }
        }
        return cells
    }

    private func isFree(_ cell: Cell) -> Bool { cell.booking == nil && !cell.isBroken }

    private func text(_ cell: Cell) -> String {
        guard let booking = cell.booking else { return "" }
        if booking.mine { return "Deg" }
        return cell.span == 1 ? String(booking.name.prefix { $0 != " " }) : booking.name
    }

    private func fill(_ cell: Cell) -> Color {
        guard let booking = cell.booking else { return cell.isBroken ? .taken.opacity(0.35) : .clear }
        return booking.mine ? .rose : .taken
    }

    private func state(_ cell: Cell) -> String {
        if let booking = cell.booking { return booking.mine ? "din" : booking.name }
        return cell.isBroken ? "ute av drift" : "ledig"
    }
}

private struct BookingSheet: View {
    let room: LaundryRoom
    let slot: LaundryRoom.Slot
    @State var machines: [Int]
    let changed: () async -> Void
    @Environment(AppModel.self) private var model
    @Environment(\.dismiss) private var dismiss
    @State private var working = false

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 16) {
                VStack(alignment: .leading, spacing: 2) {
                    Text("\(Oslo.relative(slot.date, now: Clock.now).capitalizedFirst) \(clock(0))–\(clock(60))")
                        .font(.title2.bold())
                    Text(room.name).foregroundStyle(Color.dim)
                }
                if slot.open, !available.isEmpty { choices }
                if !slot.bookings.isEmpty {
                    bookings
                } else if !slot.open {
                    Text("Ingen har bestilt.").foregroundStyle(Color.dim)
                }
            }
            .frame(maxWidth: .infinity, alignment: .leading)
            .padding(20).padding(.top, 8)
        }
        .foregroundStyle(Color.ink)
        .presentationDetents([.medium, .large])
        .presentationDragIndicator(.visible)
        .presentationBackground(Color.card)
    }

    private var available: [Int] { room.available(slot) }
    /// Someone else may have taken a machine after it was picked.
    private var picked: [Int] { machines.filter(available.contains).sorted() }

    private var choices: some View {
        VStack(alignment: .leading, spacing: 16) {
            HStack(spacing: 8) {
                ForEach(room.washers) { washer in
                    let isPicked = picked.contains(washer.number)
                    Button { toggle(washer.number) } label: {
                        Text("\(washer.number)")
                            .font(.title3.weight(.semibold))
                            .frame(maxWidth: .infinity, minHeight: 50)
                            .foregroundStyle(isPicked ? Color.onRose : .ink)
                            .background(isPicked ? Color.rose : .blush, in: .rect(cornerRadius: 13))
                            .opacity(available.contains(washer.number) ? 1 : 0.35)
                    }
                    .disabled(!available.contains(washer.number))
                    .accessibilityLabel("Maskin \(washer.number)")
                    .accessibilityAddTraits(isPicked ? .isSelected : [])
                }
            }
            .buttonStyle(.plain)
            Text(rules).font(.subheadline).foregroundStyle(Color.dim)
            if !brokenOfMine.isEmpty {
                Text("Maskin \(brokenOfMine.ranges) er ute av drift.").font(.subheadline).foregroundStyle(Color.rose)
            }
            VStack(spacing: 10) {
                if !picked.isEmpty, picked != slot.mine {
                    Button(slot.mine.isEmpty ? "Bestill \(picked.count.machines)" : "Endre til maskin \(picked.ranges)") {
                        run { await model.book(room: room.id, start: slot.start, machines: picked) }
                    }
                    .buttonStyle(.main)
                }
                if !slot.mine.isEmpty {
                    Button("Gi fra meg tiden") { run { await model.release("\(room.id)/\(slot.start)") } }
                        .buttonStyle(.quiet)
                }
            }
            .disabled(working)
        }
    }

    private var bookings: some View {
        VStack(alignment: .leading, spacing: 0) {
            Text("Bestilt av").font(.headline).padding(.bottom, 4)
            ForEach(people, id: \.name) { name, machines in
                Divider().overlay(Color.line)
                HStack {
                    Text(name)
                    Spacer()
                    Text("Maskin \(machines.ranges)").foregroundStyle(Color.dim)
                }
                .padding(.vertical, 11)
                .accessibilityElement(children: .combine)
            }
        }
    }

    private var people: [(name: String, machines: [Int])] {
        Dictionary(grouping: slot.bookings, by: \.name)
            .map { (name: $0.key, machines: $0.value.map(\.machine).sorted()) }
            .sorted { $0.machines[0] < $1.machines[0] }
    }

    private var brokenOfMine: [Int] {
        room.washers.filter { $0.fault != nil && slot.mine.contains($0.number) }.map(\.number)
    }

    private var rules: String {
        if picked.isEmpty { return "Trykk på de ledige maskinene du vil ha." }
        let drying = slot.hour == 23
            ? "Vaskeriet stenger 00.00, så tørk følger ikke med."
            : "Tørketromlene er dine \(clock(60))–\(clock(120))."
        return "\(drying) Start maskinene innen \(clock(10))."
    }

    private func clock(_ minutes: Double) -> String {
        Oslo.format(slot.date.addingTimeInterval(minutes * 60), "HH.mm")
    }

    private func toggle(_ machine: Int) {
        machines = picked.contains(machine) ? picked.filter { $0 != machine } : picked + [machine]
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
