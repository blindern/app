import SwiftUI

extension Color {
    static let sun = Color(hex: 0xfbc957)
    static let roof = Color(hex: 0x271c18)
    static let wall = Color(light: 0xfff4da, dark: 0x1b1411)
    static let card = Color(light: 0xfffdf7, dark: 0x2b211c)
    static let ink = Color(light: 0x271c18, dark: 0xfff4da)
    static let dim = Color(light: 0x75655a, dark: 0xbfae9f)
    static let line = Color(light: 0xf0dfba, dark: 0x443730)
    static let taken = Color(light: 0xe3d6c0, dark: 0x55473e)
    static let rose = Color(light: 0xb3202c, dark: 0xff8a85)
    static let blush = Color(light: 0xfbe3d6, dark: 0x4a2a27)
    static let onRose = Color(light: 0xffffff, dark: 0x271c18)
    /// On yellow, which is the same in light and dark.
    static let marker = Color(hex: 0xb3202c)

    init(hex: UInt32) {
        self.init(uiColor: UIColor(hex: hex))
    }

    init(light: UInt32, dark: UInt32) {
        self.init(uiColor: UIColor { UIColor(hex: $0.userInterfaceStyle == .dark ? dark : light) })
    }
}

private extension UIColor {
    convenience init(hex: UInt32) {
        self.init(
            red: CGFloat(hex >> 16 & 0xff) / 255, green: CGFloat(hex >> 8 & 0xff) / 255,
            blue: CGFloat(hex & 0xff) / 255, alpha: 1)
    }
}

/// The day from 07 to 21, with the meals as fields and a mark for now.
struct DayBar: View {
    let day: Day
    let now: Date
    var labels = false
    var height: CGFloat = 12

    var body: some View {
        VStack(spacing: 5) {
            GeometryReader { box in
                let width = box.size.width
                ZStack(alignment: .leading) {
                    Capsule().fill(.primary.opacity(0.13)).frame(height: height)
                    ForEach(meals, id: \.self) { meal in
                        let from = position(day.time(meal.from)), to = position(day.time(meal.to))
                        Capsule().fill(.white.opacity(meal.isDinner ? 1 : 0.7))
                            .frame(width: (to - from) * width, height: height)
                            .offset(x: from * width)
                    }
                    Capsule().fill(Color.marker)
                        .frame(width: 4, height: height + 10)
                        .offset(x: position(now) * (width - 4))
                }
                .frame(height: height + 10)
            }
            .frame(height: height + 10)
            if labels {
                LabelRow(positions: meals.map { (position(day.time($0.from)) + position(day.time($0.to))) / 2 }) {
                    ForEach(meals, id: \.self) { meal in
                        VStack(spacing: 1) {
                            Text(meal.name).fontWeight(.medium)
                            Text("\(meal.from.asClock)–\(meal.to.asClock)").opacity(0.75).monospacedDigit()
                        }
                        .font(.caption).lineLimit(1).fixedSize()
                        .dynamicTypeSize(...DynamicTypeSize.xxLarge)
                    }
                }
            }
        }
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(meals.map { "\($0.name) \($0.from.asClock) til \($0.to.asClock)" }.joined(separator: ", "))
    }

    private var meals: [Meal] { day.meals.filter(\.isInHall) }

    private func position(_ date: Date) -> CGFloat {
        let start = day.time("07:00"), end = day.time("21:00")
        return min(1, max(0, date.timeIntervalSince(start) / end.timeIntervalSince(start)))
    }
}

/// Centers each label under its field, but keeps it inside the row and off its neighbour.
private struct LabelRow: Layout {
    let positions: [CGFloat]

    func sizeThatFits(proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) -> CGSize {
        let height = subviews.map { $0.sizeThatFits(.unspecified).height }.max() ?? 0
        return CGSize(width: proposal.width ?? 300, height: height)
    }

    func placeSubviews(in bounds: CGRect, proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) {
        var end = bounds.width
        for (view, position) in zip(subviews, positions).reversed() {
            let width = view.sizeThatFits(.unspecified).width
            let x = max(0, min(position * bounds.width - width / 2, end - width))
            view.place(at: CGPoint(x: bounds.minX + x, y: bounds.minY), proposal: .unspecified)
            end = x - 6
        }
    }
}
