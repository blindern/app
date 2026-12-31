import Foundation
import Security

struct Tokens: Codable {
    /// The same until the user logs out.
    let login: String
    let access: String
    let refresh: String
}

/// The login at foreningenbs.no. The access token lasts an hour, and the refresh token works once.
actor Session {
    static let shared = Session()
    private static let url = URL(string: Bundle.main.object(forInfoDictionaryKey: "AuthURL") as! String)!
    private static let client = ["client_id": "blindern-app", "redirect_uri": "no.foreningenbs.app://login"]
    private var refreshing: Task<String, any Error>?

    static func page(challenge: String, state: String) -> URL {
        let query = client.merging([
            "response_type": "code", "scope": "openid offline_access", "state": state,
            "code_challenge": challenge, "code_challenge_method": "S256",
        ]) { $1 }
        return url.appending(path: "authorization").appending(queryItems: query.map(URLQueryItem.init))
    }

    static func logIn(code: String, verifier: String) async throws {
        tokens = try await request(
            ["grant_type": "authorization_code", "code": code, "code_verifier": verifier], login: UUID().uuidString)
    }

    /// Gives a new access token in place of one that was refused, for the same login.
    func refresh(_ refused: Tokens) async throws -> String {
        while let refreshing { _ = try? await refreshing.value }
        guard let tokens = Self.tokens, tokens.login == refused.login else { throw Self.loggedOut }
        if tokens.access != refused.access { return tokens.access }
        // Runs to the end even if the screen is closed, since the old refresh token is used up.
        let task = Task {
            defer { refreshing = nil }
            let new = try await Self.request(
                ["grant_type": "refresh_token", "refresh_token": tokens.refresh], login: tokens.login)
            // The user can log out while the request is on its way. Logging out runs on the main actor.
            await MainActor.run {
                if Self.tokens?.login == tokens.login { Self.tokens = new }
            }
            return new.access
        }
        refreshing = task
        return try await task.value
    }

    private static let loggedOut = APIError(code: "unauthorized", message: "Du må logge inn på nytt.")

    private static func request(_ form: [String: String], login: String) async throws -> Tokens {
        struct Reply: Decodable { let access_token: String, refresh_token: String }
        struct Refusal: Decodable { let error: String }
        var body = URLComponents()
        body.queryItems = client.merging(form) { $1 }.map(URLQueryItem.init)
        var request = URLRequest(url: url.appending(path: "token"), timeoutInterval: 15)
        request.httpMethod = "POST"
        request.httpBody = Data(body.percentEncodedQuery!.replacingOccurrences(of: "+", with: "%2B").utf8)
        let (data, _) = try await API.session.data(for: request)
        if let reply = try? JSONDecoder().decode(Reply.self, from: data) {
            return Tokens(login: login, access: reply.access_token, refresh: reply.refresh_token)
        }
        let refusal = try? JSONDecoder().decode(Refusal.self, from: data)
        throw refusal?.error == "invalid_grant" ? loggedOut : APIError(code: "error", message: "Noe gikk galt.")
    }
}

extension Session {
    private static var item: [String: Any] { [
        kSecClass as String: kSecClassGenericPassword,
        kSecAttrService as String: "no.foreningenbs.app",
        kSecAttrAccount as String: "tokens",
    ] }

    static var tokens: Tokens? {
        get {
            var result: CFTypeRef?
            let read = item.merging([kSecReturnData as String: true]) { $1 }
            guard SecItemCopyMatching(read as CFDictionary, &result) == errSecSuccess else { return nil }
            return (result as? Data).flatMap { try? JSONDecoder().decode(Tokens.self, from: $0) }
        }
        set {
            guard let newValue, let data = try? JSONEncoder().encode(newValue) else {
                SecItemDelete(item as CFDictionary)
                return
            }
            let content: [String: Any] = [
                kSecValueData as String: data,
                // Answering a reminder from the lock screen needs the tokens.
                kSecAttrAccessible as String: kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly,
            ]
            // Updated in place, so that another request never finds them missing.
            if SecItemUpdate(item as CFDictionary, content as CFDictionary) == errSecItemNotFound {
                SecItemAdd(item.merging(content) { $1 } as CFDictionary, nil)
            }
        }
    }
}
