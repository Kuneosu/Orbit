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
