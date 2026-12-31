import SwiftUI
import WidgetKit

@main
struct Widgets: WidgetBundle {
    var body: some Widget {
        TodayWidget()
        EventWidget()
    }
}

struct Entry: TimelineEntry {
    let date: Date
    let now: Date
    let plan: Plan?
}

struct Provider: TimelineProvider {
    func placeholder(in context: Context) -> Entry { Entry(date: .now, now: Clock.now, plan: PlanFile.load()) }

    func getSnapshot(in context: Context, completion: @escaping @Sendable (Entry) -> Void) {
        completion(placeholder(in: context))
    }

    func getTimeline(in context: Context, completion: @escaping @Sendable (Timeline<Entry>) -> Void) {
        Task {
            let plan = (try? await PlanFile.refresh()) ?? PlanFile.load()
            let now = Clock.now, end = now.addingTimeInterval(24 * 3600)
            // The mark for now moves every half hour. The text changes to the minute.
            let steps = (1...48).map { now.addingTimeInterval(Double($0) * 1800) }
            let times = Set([now] + steps + (plan?.changes(from: now, to: end) ?? []))
            let entries = times.sorted().map { Entry(date: Clock.onPhone($0), now: $0, plan: plan) }
            let retry = Date().addingTimeInterval(plan == nil ? 15 * 60 : 6 * 3600)
            completion(Timeline(entries: entries, policy: .after(retry)))
        }
    }
}

struct TodayWidget: Widget {
    var body: some WidgetConfiguration {
        StaticConfiguration(kind: "today", provider: Provider()) { TodayWidgetView(entry: $0) }
            .configurationDisplayName("I dag")
            .description("Middagen, de vanlige spisetidene og det neste som skjer.")
            .supportedFamilies([.systemSmall, .systemMedium, .accessoryRectangular, .accessoryInline])
    }
}

struct TodayWidgetView: View {
    let entry: Entry
    @Environment(\.widgetFamily) private var family

    var body: some View {
        if let plan = entry.plan, let kitchen = Kitchen(plan: plan, now: entry.now) {
            switch family {
            case .accessoryInline:
                Text("\(kitchen.dish) \(kitchen.short.lowercased())").containerBackground(.clear, for: .widget)
            case .accessoryRectangular:
                VStack(alignment: .leading, spacing: 1) {
                    Text(kitchen.dish).font(.system(.headline, design: .serif)).widgetAccentable()
                    Text(kitchen.short)
                    if let next = plan.events(from: entry.now).first {
                        Text("\(next.event.when(now: entry.now)): \(next.event.title)")
                    }
                }
                .font(.caption).lineLimit(1)
                .frame(maxWidth: .infinity, alignment: .leading)
                .containerBackground(.clear, for: .widget)
            case .systemMedium:
                HStack(alignment: .top, spacing: 16) {
                    food(kitchen)
                    VStack(alignment: .leading, spacing: 8) {
                        ForEach(plan.events(from: entry.now).prefix(2), id: \.event) { _, event in
                            VStack(alignment: .leading, spacing: 0) {
                                Text(event.when(now: entry.now)).font(.caption).opacity(0.75)
                                Text(event.title).font(.subheadline.weight(.medium)).lineLimit(2)
                            }
                        }
                    }
                    .frame(maxWidth: .infinity, alignment: .leading)
                }
                .sun()
            default:
                food(kitchen).sun()
            }
        } else {
            Text("Åpne appen for å hente menyen.").font(.footnote).sun()
        }
    }

    private func food(_ kitchen: Kitchen) -> some View {
        VStack(alignment: .leading, spacing: 2) {
            Text(kitchen.label).font(.footnote)
            Text(kitchen.dish)
                .font(.system(size: 24, weight: .semibold, design: .serif))
                .minimumScaleFactor(0.6).lineLimit(3)
            Text(kitchen.status).font(.footnote.weight(.medium))
            Spacer(minLength: 0)
            if !kitchen.today.meals.isEmpty { DayBar(day: kitchen.today, now: entry.now, height: 9) }
        }
        .frame(maxWidth: .infinity, alignment: .leading)
    }
}

struct EventWidget: Widget {
    var body: some WidgetConfiguration {
        StaticConfiguration(kind: "event", provider: Provider()) { EventWidgetView(entry: $0) }
            .configurationDisplayName("Neste arrangement")
            .description("Det neste som skjer på huset.")
            .supportedFamilies([.systemSmall, .accessoryRectangular])
    }
}

struct EventWidgetView: View {
    let entry: Entry
    @Environment(\.widgetFamily) private var family

    var body: some View {
        let next = entry.plan?.events(from: entry.now).first?.event
        VStack(alignment: .leading, spacing: 2) {
            Text(next?.when(now: entry.now) ?? "Neste arrangement").font(.footnote)
            Text(next?.title ?? "Ingenting planlagt")
                .font(family == .systemSmall ? .title3.weight(.semibold) : .headline)
                .minimumScaleFactor(0.7).lineLimit(family == .systemSmall ? 4 : 2)
                .widgetAccentable()
            if let place = next?.place { Text(place).font(.footnote).lineLimit(1) }
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topLeading)
        .foregroundStyle(family == .systemSmall ? Color.ink : .primary)
        .containerBackground(for: .widget) { family == .systemSmall ? Color.card : .clear }
    }
}

private extension View {
    func sun() -> some View {
        frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topLeading)
            .foregroundStyle(Color.roof)
            .containerBackground(Color.sun, for: .widget)
    }
}
