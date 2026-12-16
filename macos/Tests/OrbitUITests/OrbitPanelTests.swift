import AppKit
import SwiftUI
import XCTest
@testable import Orbit
@testable import OrbitCore

@MainActor
final class OrbitPanelTests: XCTestCase {
    private func makeStore() -> OrbitStore {
        let now: Int64 = 1_704_067_200
        let session = QuotaWindow(label: "5시간", used: 0, reset: now + 7_200)
        let week = QuotaWindow(label: "주간", used: 12, reset: now + 499_000)
        let store = OrbitStore(defaults: nil, loader: { provider, _ in
            Snapshot(asOf: now, windows: provider == .codex ? [week] : [session, week])
        }, clock: { now })
        store.setClaude(Snapshot(asOf: now, windows: [session]))
        return store
    }

    func testPanelHeightMatchesOnlyVisibleRowsAndDividers() async {
        let store = makeStore()
        store.refresh()
        await store.waitForRefresh()
        store.setVisible(.claude, true)
        XCTAssertEqual(store.active(.codex).count, 1)
        XCTAssertEqual(store.active(.gemini).count, 2)

        // 글꼴이나 화면 배율에 따라 바뀔 수 있는 행 높이는 실제 뷰에서 측정한다.
        let divider = NSHostingView(rootView: TicketDivider().frame(width: 360)).fittingSize
        for count in [3, 2, 1] {
            if count == 2 { store.setVisible(.claude, false) }
            if count == 1 { store.setVisible(.gemini, false) }
            XCTAssertEqual(store.visible.count, count)
            for barcode in [true, false] {
                store.barcode = barcode
                let panel = NSHostingView(rootView: OrbitPanel(store: store)).fittingSize
                var expectedHeight = CGFloat(count - 1) * divider.height
                for provider in store.visible {
                    let row = ServiceRow(provider: provider, store: store)
                        .frame(width: 360 - 2 * 19)
                        .fixedSize(horizontal: false, vertical: true)
                        .environment(\.colorScheme, .light)
                    let height = NSHostingView(rootView: row).fittingSize.height
                    XCTAssertGreaterThan(height, 0)
                    expectedHeight += height + 2 * 13
                }
                XCTAssertEqual(panel.width, 360)
                XCTAssertEqual(panel.height, expectedHeight, accuracy: 1.5,
                               "서비스 \(count)개에서 행과 절취선 외의 여백이 생겼습니다.")
            }
        }
    }

    func testBothSidesOfEveryDividerAreTransparent() async throws {
        _ = NSApplication.shared
        let store = makeStore()
        store.refresh()
        await store.waitForRefresh()
        store.setVisible(.claude, true)

        for count in [3, 2, 1] {
            if count == 2 { store.setVisible(.claude, false) }
            if count == 1 { store.setVisible(.gemini, false) }
            let renderer = ImageRenderer(content: OrbitPanel(store: store))
            renderer.scale = 2
            let image = NSBitmapImageRep(cgImage: try XCTUnwrap(renderer.cgImage))
            // 모서리를 제외하고 양쪽에서 완전히 투명해지는 구간의 수와 위치를 비교한다.
            func transparentRows(_ x: Int) -> [Int] {
                (30..<(image.pixelsHigh - 30)).filter {
                    image.colorAt(x: x, y: $0)?.alphaComponent == 0
                }
            }
            let left = transparentRows(3)
            XCTAssertEqual(left, transparentRows(image.pixelsWide - 4))
            let starts = left.filter { !left.contains($0 - 1) }
            XCTAssertEqual(starts.count, count - 1)
            XCTAssertGreaterThanOrEqual(left.count, 18 * (count - 1))
            XCTAssertTrue(transparentRows(16).isEmpty)
            XCTAssertTrue(transparentRows(image.pixelsWide - 17).isEmpty)
            XCTAssertTrue(transparentRows(image.pixelsWide / 2).isEmpty)
        }
    }

    func testPopupKeepsTopEdgeAndRoundsOnlyContentHeight() {
        let screen = CGRect(x: 0, y: 40, width: 1440, height: 830)
        let button = CGRect(x: 900, y: 870, width: 24, height: 24)
        for height: CGFloat in [99.2, 227, 362.6] {
            let size = CGSize(width: 360, height: height)
            let frame = OrbitPopup.frame(for: size, anchor: button, visibleFrame: screen)
            XCTAssertEqual(frame.size, CGSize(width: 360, height: ceil(height)))
            XCTAssertEqual(frame.midX, button.midX)
            XCTAssertEqual(frame.maxY, button.minY - 5)
        }
    }

    func testPopupClampsToTheButtonsDisplay() {
        let screen = CGRect(x: -1920, y: -180, width: 1920, height: 1080)
        let size = CGSize(width: 360, height: 216)
        for x in [screen.minX, screen.maxX - 24] {
            let button = CGRect(x: x, y: screen.maxY, width: 24, height: 24)
            let frame = OrbitPopup.frame(for: size, anchor: button, visibleFrame: screen)
            XCTAssertEqual(frame.size, size)
            XCTAssertTrue(screen.insetBy(dx: 6, dy: 0).contains(frame))
            XCTAssertEqual(frame.maxY, button.minY - 5)
        }
    }

    func testOnlySecondaryClickAndControlClickOpenTheMenu() {
        XCTAssertFalse(StatusController.usesMenu(event: .leftMouseUp, modifiers: []))
        XCTAssertFalse(StatusController.usesMenu(event: .leftMouseUp, modifiers: [.command]))
        XCTAssertTrue(StatusController.usesMenu(event: .rightMouseUp, modifiers: []))
        XCTAssertTrue(StatusController.usesMenu(event: .leftMouseUp, modifiers: [.control]))
    }

    func testMenuRefreshLoadsOnlySelectedProvider() async throws {
        _ = NSApplication.shared
        let store = makeStore()
        store.setVisible(.gemini, false)
        let controller = StatusController(store: store)
        let menu = controller.makeMenu()
        let refresh = try XCTUnwrap(menu.item(withTitle: "새로고침"))
        menu.performActionForItem(at: menu.index(of: refresh))
        XCTAssertEqual(store.loading, [.codex])
        XCTAssertFalse(try XCTUnwrap(controller.makeMenu().item(withTitle: "새로고침")).isEnabled)
        await store.waitForRefresh()
        XCTAssertEqual(store.active(.codex).first?.percent, "88%")
        XCTAssertNil(store.snapshot(.gemini))
        XCTAssertTrue(try XCTUnwrap(controller.makeMenu().item(withTitle: "새로고침")).isEnabled)
    }

    func testContextMenuActionsAndManualOnlyRefresh() throws {
        let store = makeStore()
        let controller = StatusController(store: store)
        let menu = controller.makeMenu()
        XCTAssertEqual(menu.items.first?.title, "새로고침")
        for title in ["새로고침", "설정…", "Orbit 종료"] {
            let item = try XCTUnwrap(menu.item(withTitle: title))
            XCTAssertTrue(item.isEnabled)
            XCTAssertNotNil(item.action)
        }
        store.setVisible(.claude, true)
        store.setVisible(.codex, false)
        store.setVisible(.gemini, false)
        let manual = controller.makeMenu()
        let refresh = try XCTUnwrap(manual.item(withTitle: "새로고침"))
        XCTAssertFalse(refresh.isEnabled)
    }
}
