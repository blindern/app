import XCTest

/// Needs the test server: `cd server && pnpm start`.
@MainActor
final class WalkthroughTests: XCTestCase {
    private let app = XCUIApplication()
    private let springboard = XCUIApplication(bundleIdentifier: "com.apple.springboard")

    override func setUp() async throws {
        continueAfterFailure = false
        try await setClock("2027-01-06T17:06")
        app.launch()
    }

    func testWalkthrough() async throws {
        XCTAssert(app.staticTexts["Tartiflett"].waitForExistence(timeout: 15))
        shot("1 I dag")
        app.buttons["Vanlige åpningstider"].tap()
        XCTAssert(app.staticTexts["Mandag til torsdag"].waitForExistence(timeout: 5))
        XCTAssert(app.staticTexts["19.30–20.30"].exists)
        shot("1b Åpningstider")
        app.buttons["Ferdig"].tap()

        app.tabBars.buttons["Plan"].tap()
        XCTAssert(app.navigationBars["Plan"].waitForExistence(timeout: 5))
        XCTAssert(app.staticTexts["Tartiflett"].waitForExistence(timeout: 5))
        shot("2 Plan")

        app.tabBars.buttons["Vaskeri"].tap()
        logInIfNeeded()
        XCTAssert(row("18–19").waitForExistence(timeout: 15))
        shot("4 Vaskeri")

        app.buttons["20–21, maskin 1–5, Bjørn Prøve"].tap()
        XCTAssert(app.staticTexts["Bestilt av"].waitForExistence(timeout: 5))
        XCTAssert(app.staticTexts["Bjørn Prøve, Maskin 1–5"].exists)
        XCTAssertFalse(app.buttons["Maskin 1"].exists)
        shot("4b Bestilt av")
        app.swipeDown(velocity: .fast)

        row("22–23").tap()
        XCTAssert(app.buttons["Bestill 5 maskiner"].waitForExistence(timeout: 5))
        app.buttons["Maskin 4"].tap()
        XCTAssert(app.buttons["Bestill 4 maskiner"].waitForExistence(timeout: 5))
        shot("5 Bestill")
        app.buttons["Bestill 4 maskiner"].tap()
        XCTAssert(app.buttons["22–23, maskin 1–3, din"].waitForExistence(timeout: 10))
        XCTAssert(app.buttons["22–23, maskin 5, din"].exists)
        shot("6 Bestilt")

        app.buttons["22–23, maskin 5, din"].tap()
        XCTAssert(app.buttons["Gi fra meg tiden"].waitForExistence(timeout: 5))
        app.buttons["Maskin 5"].tap()
        XCTAssert(app.buttons["Endre til maskin 1–3"].waitForExistence(timeout: 5))
        shot("6b Endre")
        app.buttons["Endre til maskin 1–3"].tap()
        XCTAssert(app.buttons["22–23, maskin 5, ledig"].waitForExistence(timeout: 10))

        app.buttons["Vestfløy"].tap()
        XCTAssert(app.staticTexts["Vaskemaskin 3 er ute av drift: Lekker"].waitForExistence(timeout: 5))
        shot("6c Vestfløy")
        app.buttons["Nordfløy"].tap()

        app.tabBars.buttons["I dag"].tap()
        XCTAssert(app.staticTexts["Vasketid i dag 22.00"].waitForExistence(timeout: 5))
        XCTAssert(app.staticTexts["Nordfløy, maskin 1–3. Tørk fra 23.00"].exists)
        shot("7 I dag med vasketid")

        try await setClock("2027-01-06T22:12")
        try await post("expire")
        app.swipeDown()
        app.terminate()
        app.launch()
        XCTAssert(app.staticTexts["Vask nå, til 23.00"].waitForExistence(timeout: 15))
        XCTAssert(app.buttons["Gi fra meg tiden"].waitForNonExistence(timeout: 5))
        shot("8 Vasketiden er nå")

        app.tabBars.buttons["Beboere"].tap()
        let search = app.searchFields.firstMatch
        XCTAssert(search.waitForExistence(timeout: 10))
        XCTAssert(app.staticTexts["Bjørn Prøve"].waitForExistence(timeout: 10))
        shot("9 Beboere")
        search.tap()
        search.typeText("uka")
        XCTAssert(app.staticTexts["Bjørn Prøve"].waitForNonExistence(timeout: 5))
        app.staticTexts["Camilla Testesen"].tap()
        XCTAssert(app.buttons["Lagre som kontakt"].waitForExistence(timeout: 5))
        shot("10 Beboer")
        app.buttons["Lagre som kontakt"].tap()
        XCTAssert(app.textFields.firstMatch.waitForExistence(timeout: 10))
        let values = app.textFields.allElementsBoundByIndex.compactMap { $0.value as? String }
        XCTAssert(values.contains("Camilla") && values.contains("Testesen"), "\(values)")
        XCTAssert(values.contains { $0.filter(\.isNumber) == "4700001003" }, "\(values)")
        shot("11 Ny kontakt")
    }

    /// At 17.06, today starts at 17.00 and the last day ends there.
    func testLaundryKeepsHour() {
        app.tabBars.buttons["Vaskeri"].tap()
        logInIfNeeded()
        app.buttons["Nordfløy"].tap()
        _ = position("20–21")
        app.buttons["fredag 8. januar"].tap()
        _ = position("20–21")

        app.scrollViews.firstMatch.swipeDown(velocity: 300)
        let noon = position("12–13")
        let friday = rows
        shot("L1 Fredag")
        app.buttons["lørdag 9. januar"].tap()
        XCTAssertEqual(position("12–13"), noon, accuracy: 3)
        XCTAssertNotEqual(rows, friday)
        let nordfloy = rows
        app.buttons["Vestfløy"].tap()
        XCTAssertEqual(position("12–13"), noon, accuracy: 3)
        XCTAssertNotEqual(rows, nordfloy)
        shot("L2 Lørdag i Vestfløy")
        app.buttons["onsdag 6. januar"].tap()
        XCTAssert(row("12–13").waitForNonExistence(timeout: 5))
        app.buttons["Nordfløy"].tap()
        app.buttons["fredag 8. januar"].tap()
        XCTAssertEqual(position("12–13"), noon, accuracy: 3)

        app.scrollViews.firstMatch.swipeUp(velocity: .fast)
        let evening = position("22–23")
        app.buttons["onsdag 13. januar"].tap()
        XCTAssert(row("22–23").waitForNonExistence(timeout: 5))
        shot("L3 Siste dag")
        app.buttons["fredag 8. januar"].tap()
        XCTAssertEqual(position("22–23"), evening, accuracy: 3)

        let before = rows
        app.scrollViews.firstMatch.swipeLeft()
        XCTAssert(app.buttons["lørdag 9. januar"].isSelected)
        XCTAssertEqual(position("22–23"), evening, accuracy: 3)
        XCTAssertNotEqual(rows, before)
        app.scrollViews.firstMatch.swipeRight()
        XCTAssert(app.buttons["fredag 8. januar"].isSelected)
        XCTAssertEqual(position("22–23"), evening, accuracy: 3)
        XCTAssertEqual(rows, before)
    }

    /// At 05.50, the last day has no hours yet.
    func testLaundryInTheNight() async throws {
        app.tabBars.buttons["Vaskeri"].tap()
        logInIfNeeded()
        try await setClock("2027-01-07T05:50")
        app.terminate()
        app.launch()
        app.tabBars.buttons["Vaskeri"].tap()
        XCTAssert(row("06–07").waitForExistence(timeout: 15))
        app.buttons["torsdag 14. januar"].tap()
        XCTAssert(app.staticTexts["Ingen tider å bestille."].waitForExistence(timeout: 5))
    }

    func testReminders() async throws {
        allowNotifications()
        app.buttons["Innstillinger"].tap()
        let toggle = app.switches.matching(NSPredicate(format: "label BEGINSWITH 'Middagen slutter snart'")).firstMatch
        XCTAssert(toggle.waitForExistence(timeout: 5))
        if toggle.value as? String == "0" { toggle.switches.firstMatch.tap() }
        allowNotifications()
        shot("12 Innstillinger")
        app.buttons["Ferdig"].tap()

        try await setClock("2027-01-06T16:59:30")
        app.terminate()
        app.launch()
        let banner = springboard.descendants(matching: .any)
            .matching(NSPredicate(format: "label CONTAINS 'Middagen slutter vanligvis 17.30'")).firstMatch
        XCTAssert(banner.waitForExistence(timeout: 50))
        shot("13 Påminnelse")
    }

    private var rows: [String] {
        app.buttons.matching(NSPredicate(format: "label CONTAINS ', maskin '"))
            .allElementsBoundByIndex.map(\.label)
    }

    private func row(_ time: String) -> XCUIElement {
        app.buttons.matching(NSPredicate(format: "label BEGINSWITH %@", time)).firstMatch
    }

    private func position(_ time: String) -> CGFloat {
        XCTAssert(row(time).waitForExistence(timeout: 15))
        Thread.sleep(forTimeInterval: 1)
        XCTAssert(row(time).isHittable, "\(time) is not on the screen")
        return row(time).frame.minY
    }

    private func allowNotifications() {
        let allow = springboard.alerts.buttons.element(boundBy: 1)
        if allow.waitForExistence(timeout: 3) { allow.tap() }
    }

    private func logInIfNeeded() {
        guard app.buttons["Logg inn"].waitForExistence(timeout: 3) else { return }
        shot("3 Logg inn")
        app.buttons["Logg inn"].tap()
        let allow = springboard.alerts.buttons.element(boundBy: 1)
        if allow.waitForExistence(timeout: 5) { allow.tap() }
        let anna = app.webViews.buttons["Anna Eksempel"]
        XCTAssert(anna.waitForExistence(timeout: 20))
        shot("3b Testinnlogging")
        anna.tap()
    }

    private func setClock(_ time: String) async throws {
        try await post("clock", #"{"time":"\#(time)","reset":\#(time.hasSuffix("17:06"))}"#)
    }

    private func post(_ path: String, _ body: String = "") async throws {
        var request = URLRequest(url: URL(string: "http://localhost:8787/test/\(path)")!)
        request.httpMethod = "POST"
        request.httpBody = Data(body.utf8)
        let (_, response) = try await URLSession.shared.data(for: request)
        XCTAssert(200..<300 ~= (response as! HTTPURLResponse).statusCode)
    }

    private func shot(_ name: String) {
        let attachment = XCTAttachment(screenshot: XCUIScreen.main.screenshot())
        attachment.name = name
        attachment.lifetime = .keepAlways
        add(attachment)
    }
}
