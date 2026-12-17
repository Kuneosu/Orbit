import Foundation
import XCTest
@testable import OrbitCore

private actor TestFeed {
    private var calls: [Provider: Int] = [:]
    private var error: OrbitError?

    func fail(_ value: OrbitError) { error = value }
    func count(_ service: Provider) -> Int { calls[service, default: 0] }

    func read(_ service: Provider, _ file: URL?) throws -> Snapshot {
        calls[service, default: 0] += 1
        if let error { throw error }
        let slice = QuotaWindow(label: "주간", used: service == .codex ? 85 : 0, reset: 1200)
        return Snapshot(asOf: 1000, windows: [slice])
    }
}

@MainActor
final class OrbitStoreTests: XCTestCase {
    private final class Clock { var now: Int64 = 1000 }

    func testStatusDisplayPersistsWithoutRewritingExistingSettings() throws {
        let domain = "OrbitTests." + UUID().uuidString
        let prefs = try XCTUnwrap(UserDefaults(suiteName: domain))
        defer { prefs.removePersistentDomain(forName: domain) }
        // 표시 방식 키가 없던 버전의 서비스 선택, 게이지, 한도 기록과 파일 연결이다.
        let original = Data("""
        {"visible":["codex","claude"],"barcode":false,"claudeFile":"file:///tmp/mock.json",
         "snapshots":["codex",{"asOf":1000,"windows":[{"label":"주간","used":27,"reset":5000}]}]}
        """.utf8)
        prefs.set(original, forKey: "orbit.settings.v1")
        func reopen() -> OrbitStore {
            OrbitStore(defaults: prefs, loader: { _, _ in
                XCTFail("표시 방식 변경만으로 조회가 실행됐습니다.")
                throw OrbitError.unavailable
            }, clock: { 1001 })
        }

        let store = reopen()
        XCTAssertEqual(store.statusDisplay, .numbers)
        store.statusDisplay = .icon
        XCTAssertEqual(store.statusDisplay, .icon)
        let restarted = reopen()
        XCTAssertEqual(restarted.statusDisplay, .icon)
        restarted.statusDisplay = .numbers
        XCTAssertEqual(reopen().statusDisplay, .numbers)

        restarted.statusDisplay = .icon
        prefs.set("unknown", forKey: "orbit.statusDisplay.v1")
        let recovered = reopen()
        XCTAssertEqual(recovered.statusDisplay, .numbers)
        XCTAssertEqual(recovered.visible, [.codex, .claude])
        XCTAssertFalse(recovered.barcode)
        XCTAssertTrue(recovered.hasFile)
        XCTAssertEqual(recovered.active(.codex).first?.percent, "73%")
        XCTAssertEqual(prefs.data(forKey: "orbit.settings.v1"), original)
    }

    func testVisibilityThresholdAndPersistence() async throws {
        let domain = "OrbitTests." + UUID().uuidString
        let prefs = try XCTUnwrap(UserDefaults(suiteName: domain))
        defer { prefs.removePersistentDomain(forName: domain) }
        let feed = TestFeed()
        let store = OrbitStore(defaults: prefs, loader: { try await feed.read($0, $1) }, clock: { 1000 })
        XCTAssertEqual(store.visible, [.codex, .gemini])
        XCTAssertTrue(store.barcode)
        store.refresh()
        await store.waitForRefresh()
        XCTAssertTrue(store.low)
        store.setVisible(.codex, false)
        store.setVisible(.gemini, false)
        store.barcode = false
        XCTAssertEqual(store.visible, [.gemini])
        XCTAssertFalse(store.low)
        store.refresh()
        await store.waitForRefresh()
        let count = await feed.count(.codex)
        XCTAssertEqual(count, 1)
        let reopened = OrbitStore(defaults: prefs, loader: { try await feed.read($0, $1) }, clock: { 1001 })
        XCTAssertEqual(reopened.visible, [.gemini])
        XCTAssertFalse(reopened.barcode)
        XCTAssertEqual(reopened.active(.gemini).first?.percent, "100%")
        XCTAssertTrue(reopened.stale(.gemini))
    }

    func testExpirationSurvivesChangesInOtherProviders() async {
        let clock = Clock()
        let feed = TestFeed()
        let store = OrbitStore(defaults: nil, loader: { try await feed.read($0, $1) }, clock: { clock.now })
        store.refresh()
        await store.waitForRefresh()
        clock.now = 1199
        store.refresh(after: 900)
        XCTAssertTrue(store.loading.isEmpty)
        clock.now = 1200
        store.setClaude(nil)
        store.refresh(after: 900)
        XCTAssertEqual(store.loading, [.codex, .gemini])
        XCTAssertFalse(store.low)
        await store.waitForRefresh()
        clock.now += 60
        store.refresh(after: 900)
        XCTAssertTrue(store.loading.isEmpty)
        clock.now = 2100
        store.refresh(after: 900)
        await store.waitForRefresh()
        let count = await feed.count(.gemini)
        XCTAssertEqual(count, 3)
    }

    func testOfflineKeepsLastGoodButLoginFailureClearsIt() async {
        let feed = TestFeed()
        let store = OrbitStore(defaults: nil, loader: { try await feed.read($0, $1) }, clock: { 1000 })
        store.refresh()
        store.refresh()
        await store.waitForRefresh()
        let count = await feed.count(.codex)
        XCTAssertEqual(count, 1)
        await feed.fail(.timeout)
        store.refresh()
        await store.waitForRefresh()
        XCTAssertEqual(store.errors[.codex], .timeout)
        XCTAssertTrue(store.stale(.codex))
        XCTAssertEqual(store.active(.codex).first?.percent, "15%")
        await feed.fail(.loginRequired)
        store.refresh()
        await store.waitForRefresh()
        XCTAssertNil(store.snapshot(.codex))
        XCTAssertFalse(store.low)
    }

    func testHideInFlightAndCancelOnShutdown() async {
        let store = OrbitStore(defaults: nil, loader: { _,_ in
            try await Task.sleep(for: .seconds(2))
            throw OrbitError.invalidData
        })
        store.refresh()
        store.setVisible(.gemini, false)
        XCTAssertEqual(store.loading, [.codex])
        await store.stop()
        XCTAssertTrue(store.loading.isEmpty)
        XCTAssertTrue(store.errors.isEmpty)
    }

    func testManualOnlyDoesNotRunCLIAndExpiresAtReset() async {
        let feed = TestFeed()
        let clock = Clock()
        let store = OrbitStore(defaults: nil, loader: { try await feed.read($0, $1) }, clock: { clock.now })
        store.setVisible(.claude, true)
        store.setVisible(.codex, false)
        store.setVisible(.gemini, false)
        store.setClaude(.init(asOf: 1000, windows: [.init(label: "주간", used: 91, reset: 1200)]))
        XCTAssertFalse(store.canRefresh)
        XCTAssertTrue(store.low)
        XCTAssertTrue(store.stale(.claude))
        clock.now = 1200
        store.refresh()
        XCTAssertTrue(store.loading.isEmpty)
        XCTAssertTrue(store.active(.claude).isEmpty)
        XCTAssertFalse(store.low)
        store.setClaude(nil)
        XCTAssertNil(store.snapshot(.claude))
    }
}
