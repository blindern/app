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
        XCTAssert(app.staticTexts["18.00"].waitForExistence(timeout: 15))
        shot("4 Vaskeri")

        row("20.00, Fullt").tap()
        XCTAssert(app.staticTexts["Bestilt av"].waitForExistence(timeout: 5))
        XCTAssert(app.staticTexts.matching(NSPredicate(format: "label BEGINSWITH 'Tuva Tenkt'")).firstMatch.exists)
        XCTAssertFalse(app.buttons["1 maskin"].exists)
        shot("4b Bestilt av")
        app.swipeDown(velocity: .fast)

        row("22.00").tap()
        XCTAssert(app.buttons["Bestill 1 maskin"].waitForExistence(timeout: 5))
        shot("5 Bestill")
        app.buttons["Bestill 1 maskin"].tap()
        let mine = app.buttons.matching(NSPredicate(format: "label CONTAINS 'Din, tørk 23.00'")).firstMatch
        XCTAssert(mine.waitForExistence(timeout: 10))
        shot("6 Bestilt")

        app.tabBars.buttons["I dag"].tap()
        XCTAssert(app.staticTexts["Vasketid i dag 22.00"].waitForExistence(timeout: 5))
        shot("7 I dag med vasketid")

        try await setClock("2027-01-06T22:02")
        try await post("expire")
        app.swipeDown()
        app.terminate()
        app.launch()
        XCTAssert(app.buttons["Jeg er her"].waitForExistence(timeout: 15))
        shot("8 Vasketiden er nå")
        app.buttons["Jeg er her"].tap()
        XCTAssert(app.staticTexts["Vasker nå, til 23.00"].waitForExistence(timeout: 10))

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
        _ = position("20.00")
        app.buttons["fredag 8. januar"].tap()
        _ = position("20.00")

        app.scrollViews.firstMatch.swipeDown(velocity: 300)
        let noon = position("12.00")
        let friday = rows
        shot("L1 Fredag")
        app.buttons["lørdag 9. januar"].tap()
        XCTAssertEqual(position("12.00"), noon, accuracy: 3)
        XCTAssertNotEqual(rows, friday)
        let nordfloy = rows
        app.buttons["Vestfløy"].tap()
        XCTAssertEqual(position("12.00"), noon, accuracy: 3)
        XCTAssertNotEqual(rows, nordfloy)
        shot("L2 Lørdag i Vestfløy")
        app.buttons["onsdag 6. januar"].tap()
        XCTAssert(row("12.00").waitForNonExistence(timeout: 5))
        app.buttons["Nordfløy"].tap()
        app.buttons["fredag 8. januar"].tap()
        XCTAssertEqual(position("12.00"), noon, accuracy: 3)

        app.scrollViews.firstMatch.swipeUp(velocity: .fast)
        let evening = position("22.00")
        app.buttons["onsdag 13. januar"].tap()
        XCTAssert(row("22.00").waitForNonExistence(timeout: 5))
        shot("L3 Siste dag")
        app.buttons["fredag 8. januar"].tap()
        XCTAssertEqual(position("22.00"), evening, accuracy: 3)

        let before = rows
        app.scrollViews.firstMatch.swipeLeft()
        XCTAssert(app.buttons["lørdag 9. januar"].isSelected)
        XCTAssertEqual(position("22.00"), evening, accuracy: 3)
        XCTAssertNotEqual(rows, before)
        app.scrollViews.firstMatch.swipeRight()
        XCTAssert(app.buttons["fredag 8. januar"].isSelected)
        XCTAssertEqual(position("22.00"), evening, accuracy: 3)
        XCTAssertEqual(rows, before)
    }

    /// At 08.15, a wash from 07.00 is still listed, but not 08.00.
    func testLaundryKeepsHourAfterGap() async throws {
        app.tabBars.buttons["Vaskeri"].tap()
        logInIfNeeded()
        try await setClock("2027-01-07T07:02")
        app.terminate()
        app.launch()
        app.tabBars.buttons["Vaskeri"].tap()
        XCTAssert(row("07.00").waitForExistence(timeout: 15))
        row("07.00").tap()
        app.buttons.matching(NSPredicate(format: "label ENDSWITH ' 1 maskin'")).firstMatch.tap()
        XCTAssert(row("07.00, Din").waitForExistence(timeout: 10))
        try await setClock("2027-01-07T08:15")
        app.terminate()
        app.launch()
        app.tabBars.buttons["Vaskeri"].tap()
        XCTAssert(row("07.00, Din").waitForExistence(timeout: 15))
        XCTAssertFalse(row("08.00").exists)

        app.scrollViews.firstMatch.swipeUp(velocity: 300)
        let afternoon = position("15.00")
        app.buttons["fredag 8. januar"].tap()
        XCTAssertEqual(position("15.00"), afternoon, accuracy: 3)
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
        app.buttons.matching(NSPredicate(format: "label CONTAINS 'ledig' OR label CONTAINS 'Fullt'"))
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
