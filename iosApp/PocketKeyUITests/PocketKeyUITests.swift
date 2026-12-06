import XCTest

/// Bedient die echte App im Simulator: Tresor anlegen, Eintrag anlegen, sperren, entsperren.
final class PocketKeyUITests: XCTestCase {
    let pw = "korrekt-pferd-batterie-42"

    private func el(_ app: XCUIApplication, _ label: String) -> XCUIElement {
        app.descendants(matching: .any).matching(NSPredicate(format: "label == %@ OR value == %@ OR placeholderValue == %@", label, label, label)).firstMatch
    }

    private func shot(_ name: String) {
        let png = XCUIScreen.main.screenshot().pngRepresentation
        if let home = ProcessInfo.processInfo.environment["SIMULATOR_HOST_HOME"] {
            try? png.write(to: URL(fileURLWithPath: home + "/ios-ui-\(name).png"))
        }
        let a = XCTAttachment(data: png, uniformTypeIdentifier: "public.png"); a.name = name; a.lifetime = .keepAlways; add(a)
    }

    private func tap(_ app: XCUIApplication, _ label: String, timeout: TimeInterval = 30) {
        let e = el(app, label)
        var tries = 0
        while !e.waitForExistence(timeout: tries == 0 ? timeout : 3) || !e.isHittable {
            tries += 1; if tries > 4 { break }; app.swipeUp()
        }
        XCTAssertTrue(e.exists, "nicht gefunden: \(label)")
        e.tap()
    }

    func testVaultLifecycle() {
        let app = XCUIApplication()
        app.launch()
        shot("1-start")
        tap(app, "Neuen Tresor anlegen")
        tap(app, "Master-Passwort"); app.typeText(pw)
        tap(app, "Wiederholen"); app.typeText(pw)
        shot("2-anlegen")
        tap(app, "Tresor anlegen")
        XCTAssertTrue(el(app, "Alle Einträge").waitForExistence(timeout: 90), "Tresor nicht angelegt")
        tap(app, "Neuer Eintrag")
        tap(app, "Login")
        tap(app, "Titel"); app.typeText("iOS-Bank")
        tap(app, "Speichern")
        XCTAssertTrue(el(app, "iOS-Bank").waitForExistence(timeout: 20), "Eintrag fehlt")
        shot("3-liste")
        if el(app, "Zurück").exists { el(app, "Zurück").tap() }   // Detailansicht -> Liste
        // Sperren über das Schloss-Symbol, danach ist der Eintrag nicht mehr sichtbar
        tap(app, "Sperren")
        XCTAssertTrue(el(app, "Entsperren").waitForExistence(timeout: 20))
        XCTAssertFalse(el(app, "iOS-Bank").exists, "Eintrag trotz Sperre sichtbar")
        tap(app, "Master-Passwort"); app.typeText(pw + "\n")
        XCTAssertTrue(el(app, "iOS-Bank").waitForExistence(timeout: 90), "Entsperren fehlgeschlagen")
        shot("4-entsperrt")
    }
}
