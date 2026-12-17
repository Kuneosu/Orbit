import AppKit
import XCTest
@testable import Orbit
@testable import OrbitCore

@MainActor
final class StatusSummaryTests: XCTestCase {
    private final class Clock { var now: Int64 = 1000 }

    func testInitialColorsFollowServiceAndAppearanceAfterFiltering() throws {
        func title(for providers: Set<Provider>) -> NSAttributedString {
            let store = OrbitStore(defaults: nil, loader: { _, _ in throw OrbitError.unavailable })
            store.setVisible(.claude, true)
            for provider in Provider.allCases where !providers.contains(provider) {
                store.setVisible(provider, false)
            }
            return StatusSummary(store: store).title
        }

        let all = title(for: [.codex, .gemini, .claude])
        let codex = title(for: [.codex])
        let claude = title(for: [.claude])
        guard all.string == "C —\u{2002}G —\u{2002}C —", codex.string == "C —", claude.string == "C —" else {
            return XCTFail("서비스 순서 또는 필터링 결과가 예상과 다릅니다.")
        }

        func colors(_ name: NSAppearance.Name) throws -> [NSColor] {
            let appearance = try XCTUnwrap(NSAppearance(named: name))
            func color(_ title: NSAttributedString, at offset: Int) throws -> NSColor {
                let value = try XCTUnwrap(title.attribute(.foregroundColor, at: offset, effectiveRange: nil) as? NSColor)
                var rgb: NSColor?
                appearance.performAsCurrentDrawingAppearance { rgb = value.usingColorSpace(.sRGB) }
                return try XCTUnwrap(rgb)
            }
            // 두 C가 같은 문자열이라도 각각의 위치에서 실제 색을 읽는다.
            let blue = try color(all, at: 0)
            let purple = try color(all, at: 4)
            let orange = try color(all, at: 8)
            XCTAssertTrue(blue.blueComponent > blue.greenComponent && blue.greenComponent > blue.redComponent)
            XCTAssertTrue(purple.blueComponent > purple.redComponent && purple.redComponent > purple.greenComponent)
            XCTAssertTrue(orange.redComponent > orange.greenComponent && orange.greenComponent > orange.blueComponent)
            XCTAssertEqual(try color(codex, at: 0), blue)
            XCTAssertEqual(try color(claude, at: 0), orange)
            return [blue, purple, orange]
        }
        let light = try colors(.aqua)
        let dark = try colors(.darkAqua)
        for (day, night) in zip(light, dark) {
            XCTAssertGreaterThan(night.brightnessComponent, day.brightnessComponent)
        }
    }

    func testFirstActiveWindowAndVisibleProviderOrder() async {
        let clock = Clock()
        let store = OrbitStore(defaults: nil, loader: { provider, _ in
            let week = QuotaWindow(label: "주간", used: provider == .codex ? 27 : 95, reset: 5000)
            let session = QuotaWindow(label: "5시간", used: 12, reset: 1100)
            return Snapshot(asOf: 1000, windows: provider == .codex ? [week] : [session, week])
        }, clock: { clock.now })
        store.setVisible(.claude, true)
        store.setClaude(Snapshot(asOf: 1000, windows: [.init(label: "주간", used: 60, reset: 1500)]))
        store.refresh()
        await store.waitForRefresh()

        let summary = StatusSummary(store: store)
        XCTAssertEqual(summary.title.string, "C 73%\u{2002}G 88%\u{2002}C 40%*")
        for text in ["Codex", "Gemini", "Claude Code", "5시간", "주간", "73%", "88%", "5%", "40%", "직접 입력"] {
            XCTAssertTrue(summary.detail.contains(text), text)
        }

        store.setVisible(.codex, false)
        clock.now = 1100
        store.refresh()
        await store.waitForRefresh()
        let afterReset = StatusSummary(store: store)
        XCTAssertEqual(afterReset.title.string, "G 5%\u{2002}C 40%*")
        XCTAssertFalse(afterReset.detail.contains("Codex"))
        XCTAssertFalse(afterReset.detail.contains("5시간"))
    }

    func testManualEntryAndMissingDataNeverImplyZero() {
        let clock = Clock()
        let store = OrbitStore(defaults: nil, loader: { _, _ in throw OrbitError.unavailable },
                               clock: { clock.now })
        XCTAssertEqual(StatusSummary(store: store).title.string, "C —\u{2002}G —")
        store.setVisible(.claude, true)
        store.setVisible(.codex, false)
        store.setVisible(.gemini, false)
        XCTAssertEqual(StatusSummary(store: store).title.string, "C —")
        XCTAssertTrue(StatusSummary(store: store).detail.contains("미등록"))
        for (used, expected) in [(100.0, "0%"), (99.5, "<1%"), (0.5, ">99%"), (0, "100%")] {
            store.setClaude(Snapshot(asOf: 1000, windows: [.init(label: "주간", used: used, reset: 1100)]))
            XCTAssertEqual(StatusSummary(store: store).title.string, "C \(expected)*")
        }
        clock.now = 1100
        store.refresh()
        XCTAssertEqual(StatusSummary(store: store).title.string, "C —")
    }

    func testLoadingFailureAndRecoveryDoNotReplaceAnotherServicesValue() async {
        let feed = RecoveryFeed()
        let store = OrbitStore(defaults: nil, loader: { provider, _ in
            try await feed.read(provider)
        }, clock: { 1000 })
        store.refresh()
        XCTAssertEqual(StatusSummary(store: store).title.string, "C …\u{2002}G …")
        XCTAssertTrue(StatusSummary(store: store).detail.contains("조회 중"))
        await store.waitForRefresh()
        XCTAssertEqual(StatusSummary(store: store).title.string, "C 80%\u{2002}G 60%")

        store.refresh(only: .codex)
        XCTAssertEqual(StatusSummary(store: store).title.string, "C …\u{2002}G 60%")
        await store.waitForRefresh()
        XCTAssertEqual(store.active(.codex).first?.percent, "80%")
        XCTAssertEqual(StatusSummary(store: store).title.string, "C 오류\u{2002}G 60%")
        XCTAssertTrue(StatusSummary(store: store).detail.contains("실패"))

        store.refresh(only: .codex)
        await store.waitForRefresh()
        XCTAssertEqual(StatusSummary(store: store).title.string, "C 70%\u{2002}G 60%")
        XCTAssertFalse(StatusSummary(store: store).detail.contains("실패"))
    }

    func testSavedAndAgedValuesAreMarkedUntilRefreshed() async throws {
        let domain = "StatusSummaryTests." + UUID().uuidString
        let prefs = try XCTUnwrap(UserDefaults(suiteName: domain))
        defer { prefs.removePersistentDomain(forName: domain) }
        let clock = Clock()
        let loader: OrbitStore.Loader = { _, _ in
            Snapshot(asOf: 1000, windows: [.init(label: "주간", used: 20, reset: 5000)])
        }
        let store = OrbitStore(defaults: prefs, loader: loader, clock: { clock.now })
        store.setVisible(.gemini, false)
        store.refresh()
        await store.waitForRefresh()
        let reopened = OrbitStore(defaults: prefs, loader: loader, clock: { clock.now })
        XCTAssertEqual(StatusSummary(store: reopened).title.string, "C 80%*")
        reopened.refresh()
        await reopened.waitForRefresh()
        XCTAssertEqual(StatusSummary(store: reopened).title.string, "C 80%")
        clock.now = 2800
        reopened.refresh(after: 3600)
        XCTAssertEqual(StatusSummary(store: reopened).title.string, "C 80%*")
        XCTAssertTrue(StatusSummary(store: reopened).detail.contains("이전 기록"))
    }
}

private actor RecoveryFeed {
    private var attempts = 0

    func read(_ provider: Provider) throws -> Snapshot {
        var used = 40.0
        if provider == .codex {
            attempts += 1
            if attempts == 2 { throw OrbitError.timeout }
            used = attempts == 1 ? 20 : 30
        }
        return Snapshot(asOf: 1000, windows: [.init(label: "주간", used: used, reset: 5000)])
    }
}
