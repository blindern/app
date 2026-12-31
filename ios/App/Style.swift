import SwiftUI

struct MainButtonStyle: ButtonStyle {
    var quiet = false
    @Environment(\.isEnabled) private var isEnabled

    func makeBody(configuration: Configuration) -> some View {
        configuration.label
            .fontWeight(.semibold)
            .frame(maxWidth: .infinity, minHeight: 50)
            .foregroundStyle(quiet ? Color.rose : .onRose)
            .background(quiet ? Color.blush : .rose, in: .rect(cornerRadius: 14))
            .opacity(isEnabled ? (configuration.isPressed ? 0.75 : 1) : 0.4)
    }
}

extension ButtonStyle where Self == MainButtonStyle {
    static var main: MainButtonStyle { MainButtonStyle() }
    static var quiet: MainButtonStyle { MainButtonStyle(quiet: true) }
}

extension View {
    func card(_ color: Color = .card) -> some View {
        padding(16)
            .frame(maxWidth: .infinity, alignment: .leading)
            .background(color, in: .rect(cornerRadius: 18))
    }

    func screenTitle(_ title: String) -> some View {
        navigationTitle(title).toolbarTitleDisplayMode(.inlineLarge)
    }

    func wall() -> some View {
        scrollContentBackground(.hidden).background(Color.wall)
    }
}
