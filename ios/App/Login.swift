import AuthenticationServices
import CryptoKit
import SwiftUI

struct LoginPrompt: View {
    let title: String
    let text: String
    @Environment(\.webAuthenticationSession) private var session
    @Environment(AppModel.self) private var model

    var body: some View {
        ContentUnavailableView {
            Label(title, systemImage: "person.crop.circle")
        } description: {
            Text(text)
        } actions: {
            Button { Task { await login() } } label: { Text("Logg inn").frame(width: 220) }
                .buttonStyle(.main)
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .background(Color.wall)
    }

    private func login() async {
        let verifier = Self.random(), state = Self.random()
        let challenge = Data(SHA256.hash(data: Data(verifier.utf8))).base64URL
        let url = API.base.appending(path: "login").appending(queryItems: [
            URLQueryItem(name: "code_challenge", value: challenge),
            URLQueryItem(name: "state", value: state),
        ])
        guard let callback = try? await session.authenticate(
            using: url, callback: .customScheme("no.foreningenbs.app"), additionalHeaderFields: [:])
        else { return }
        let items = URLComponents(url: callback, resolvingAgainstBaseURL: false)?.queryItems ?? []
        let value = { name in items.first { $0.name == name }?.value }
        guard value("state") == state, let code = value("code") else {
            model.error = "Innloggingen feilet. Prøv igjen."
            return
        }
        await model.finishLogin(code: code, verifier: verifier)
    }

    private static func random() -> String {
        SymmetricKey(size: .bits256).withUnsafeBytes { Data($0) }.base64URL
    }
}

private extension Data {
    var base64URL: String {
        base64EncodedString()
            .replacingOccurrences(of: "+", with: "-")
            .replacingOccurrences(of: "/", with: "_")
            .replacingOccurrences(of: "=", with: "")
    }
}
