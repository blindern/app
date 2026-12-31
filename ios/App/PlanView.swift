import SwiftUI

struct PlanView: View {
    enum Filter: String, CaseIterable { case all = "Alt", menu = "Meny", events = "Arrangementer" }

    @Environment(AppModel.self) private var model
    @State private var filter = Filter.all

    var body: some View {
        NavigationStack {
            List {
                Picker("Vis", selection: $filter) {
                    ForEach(Filter.allCases, id: \.self) { Text($0.rawValue) }
                }
                .pickerStyle(.segmented)
                .listRowBackground(Color.clear)
                .listRowInsets(EdgeInsets())
                .listRowSeparator(.hidden)

                ForEach(months, id: \.name) { month in
                    Section(month.name) {
                        ForEach(month.days, id: \.date) { DayRow(day: $0, filter: filter) }
                    }
                    .listRowBackground(Color.card)
                    .listRowSeparatorTint(.line)
                }
            }
            .contentMargins(.top, 8, for: .scrollContent)
            .refreshable { await model.refresh() }
            .wall()
            .screenTitle("Plan")
            .overlay {
                if model.plan == nil {
                    if model.offline {
                        ContentUnavailableView("Får ikke hentet planen", systemImage: "wifi.slash")
                    } else {
                        ProgressView()
                    }
                }
            }
        }
    }

    private var months: [(name: String, days: [Day])] {
        let today = Oslo.day(Clock.now)
        let days = (model.plan?.days ?? []).filter { day in
            guard day.date >= today else { return false }
            let food = !day.dishes.isEmpty || !day.text.isEmpty
            let events = !DayRow.events(of: day).isEmpty
            return switch filter {
            case .all: food || events
            case .menu: food
            case .events: events
            }
        }
        return Dictionary(grouping: days) { $0.date.prefix(7) }
            .sorted { $0.key < $1.key }
            .map { (Oslo.format($1[0].time("12:00"), "LLLL yyyy").capitalizedFirst, $1) }
    }
}

private struct DayRow: View {
    let day: Day
    let filter: PlanView.Filter

    /// Only the first day, so that a long event isn't repeated every day.
    static func events(of day: Day) -> [Event] {
        day.events.filter { max($0.from, Oslo.day(Clock.now)) == day.date }
    }

    var body: some View {
        HStack(alignment: .top, spacing: 14) {
            VStack(spacing: 0) {
                Text(Oslo.format(day.time("12:00"), "EEE").replacingOccurrences(of: ".", with: ""))
                    .font(.subheadline).foregroundStyle(Color.dim)
                Text(Oslo.format(day.time("12:00"), "d")).font(.title3.weight(.semibold)).monospacedDigit()
            }
            .frame(width: 38)
            VStack(alignment: .leading, spacing: 8) {
                if filter != .events, !day.dishes.isEmpty || !day.text.isEmpty {
                    HStack(alignment: .firstTextBaseline, spacing: 8) {
                        Image(systemName: "fork.knife").font(.subheadline).foregroundStyle(Color.dim).frame(width: 20)
                            .accessibilityLabel("Middag")
                        VStack(alignment: .leading, spacing: 2) {
                            if !day.dishes.isEmpty {
                                Text(day.dish).font(.system(.title3, design: .serif, weight: .semibold))
                            }
                            if !day.text.isEmpty { Text(day.text).font(.subheadline).foregroundStyle(Color.dim) }
                        }
                    }
                    .padding(.horizontal, 10)
                }
                if filter != .menu {
                    ForEach(Self.events(of: day), id: \.self) { event in
                        HStack(alignment: .firstTextBaseline, spacing: 8) {
                            Image(systemName: Event.icon).font(.subheadline).foregroundStyle(Color.rose).frame(width: 20)
                                .accessibilityLabel("Arrangement")
                            VStack(alignment: .leading, spacing: 2) {
                                Text(event.title).fontWeight(.semibold).foregroundStyle(Color.rose)
                                let detail = detail(event)
                                if !detail.isEmpty { Text(detail).font(.subheadline) }
                                if let info = event.info { Text(info).font(.subheadline).foregroundStyle(Color.dim) }
                            }
                        }
                        .padding(.horizontal, 10).padding(.vertical, 8)
                        .frame(maxWidth: .infinity, alignment: .leading)
                        .background(Color.blush, in: .rect(cornerRadius: 12))
                    }
                }
            }
            .frame(maxWidth: .infinity, alignment: .leading)
        }
        .padding(.vertical, 2)
        .accessibilityElement(children: .combine)
    }

    private func detail(_ event: Event) -> String {
        let end = event.to > event.from
            ? Oslo.date(event.to).map { "til \(Oslo.format($0, "EEEE d. MMMM"))" } : nil
        return [event.time?.asClock, end, event.place].compactMap(\.self).joined(separator: ", ").capitalizedFirst
    }
}
