import AppKit
import XCTest
@testable import Orbit
@testable import OrbitCore

@MainActor
final class StatusItemTests: XCTestCase {
    func testNativeButtonFollowsStoreWithoutOpeningPopup() async throws {
        let app = NSApplication.shared
        let originalMenu = app.mainMenu
        let feed = Feed()
        let store = OrbitStore(defaults: nil, loader: { provider, _ in
            try await feed.read(provider)
        }, clock: { 1000 })
        let controller = StatusController(store: store)
        controller.install()
        let item = try XCTUnwrap(controller.item)
        defer {
            NSStatusBar.system.removeStatusItem(item)
            app.mainMenu = originalMenu
        }
        let button = try XCTUnwrap(item.button)
        XCTAssertTrue(button.target === controller)
        XCTAssertNotNil(button.action)
        XCTAssertNil(button.image)
        XCTAssertEqual(button.imagePosition, .noImage)
        XCTAssertEqual(button.title, "C —\u{2002}G —")

        store.refresh()
        try await expect("C …\u{2002}G …", on: button)
        await store.waitForRefresh()
        try await expect("C 0%\u{2002}G 100%", on: button)
        XCTAssertTrue(button.toolTip?.contains("Codex · 주간 0% 남음") == true)
        XCTAssertTrue(button.accessibilityLabel()?.contains("Gemini · 5시간 100% 남음") == true)
        XCTAssertTrue(store.low)

        store.refresh(only: .codex)
        await store.waitForRefresh()
        try await expect("C 오류\u{2002}G 100%", on: button)
        XCTAssertFalse(store.low)
        XCTAssertFalse(button.toolTip?.contains("주간 0%") == true)
        XCTAssertTrue(button.toolTip?.contains("조회 실패") == true)
        store.refresh(only: .codex)
        await store.waitForRefresh()
        try await expect("C 72%\u{2002}G 100%", on: button)
        XCTAssertNil(button.image)
        store.setVisible(.gemini, false)
        try await expect("C 72%", on: button)
        XCTAssertFalse(button.accessibilityLabel()?.contains("Gemini") == true)
        XCTAssertTrue(app.windows.filter { $0 is OrbitPopup }.allSatisfy { !$0.isVisible })
    }

    func testSwitchIsExclusiveThroughWarningsAndRefresh() async throws {
        let app = NSApplication.shared
        let originalMenu = app.mainMenu
        let feed = Feed()
        let store = OrbitStore(defaults: nil, loader: { provider, _ in
            try await feed.read(provider)
        }, clock: { 1000 })
        store.statusDisplay = .icon
        let controller = StatusController(store: store)
        controller.install()
        let item = try XCTUnwrap(controller.item)
        defer {
            NSStatusBar.system.removeStatusItem(item)
            app.mainMenu = originalMenu
        }
        let button = try XCTUnwrap(item.button)
        let action = button.action
        XCTAssertEqual(button.imagePosition, .imageOnly)
        XCTAssertEqual(button.title, "")
        XCTAssertTrue(button.image === OrbitMark.icon)

        store.refresh()
        store.statusDisplay = .numbers
        try await expect("C …\u{2002}G …", on: button)
        XCTAssertNil(button.image)
        await store.waitForRefresh()
        try await expect("C 0%\u{2002}G 100%", on: button)
        XCTAssertEqual(button.imagePosition, .noImage)
        XCTAssertNil(button.image)
        let tooltip = button.toolTip
        let name = button.accessibilityLabel()

        store.statusDisplay = .icon
        try await expect("", on: button)
        XCTAssertEqual(button.imagePosition, .imageOnly)
        XCTAssertNotNil(button.image)
        XCTAssertFalse(button.image === OrbitMark.icon)
        XCTAssertEqual(button.toolTip, tooltip)
        XCTAssertEqual(button.accessibilityLabel(), name)
        let menu = controller.makeMenu()
        XCTAssertNotNil(menu.item(withTitle: "설정…")?.action)
        menu.performActionForItem(at: menu.index(of: try XCTUnwrap(menu.item(withTitle: "새로고침"))))
        await store.waitForRefresh()
        for _ in 0..<100 {
            if button.toolTip?.contains("조회 실패") == true { break }
            try await Task.sleep(for: .milliseconds(10))
        }
        XCTAssertTrue(button.image === OrbitMark.icon)
        XCTAssertTrue(button.toolTip?.contains("조회 실패") == true)
        XCTAssertEqual(button.title, "")
        store.statusDisplay = .numbers
        try await expect("C 오류\u{2002}G 100%", on: button)
        XCTAssertNil(button.image)
        XCTAssertEqual(button.imagePosition, .noImage)
        XCTAssertTrue(item === controller.item)
        XCTAssertTrue(button.target === controller)
        XCTAssertEqual(button.action, action)
        XCTAssertTrue(store.loading.isEmpty)
    }

    private func expect(_ value: String, on button: NSStatusBarButton) async throws {
        for _ in 0..<100 {
            if button.title == value { return }
            try await Task.sleep(for: .milliseconds(10))
        }
        XCTAssertEqual(button.title, value)
    }

    private actor Feed {
        var count = 0
        func read(_ provider: Provider) async throws -> Snapshot {
            if provider == .codex { count += 1 }
            if count <= 1 { try await Task.sleep(for: .milliseconds(120)) }
            if provider == .codex && count == 2 { throw OrbitError.timeout }
            let used: Double = provider == .codex ? (count == 1 ? 100 : 28) : 0
            return Snapshot(asOf: 1000, windows: [
                QuotaWindow(label: provider == .codex ? "주간" : "5시간", used: used, reset: 5000)
            ])
        }
    }
}
