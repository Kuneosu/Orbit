import AppKit
import Combine
import SwiftUI
import OrbitCore

@MainActor
final class StatusController: NSObject {
    private let store: OrbitStore
    private(set) var item: NSStatusItem?
    private var displayed: StatusSummary?
    private var updates: AnyCancellable?
    private lazy var popup = OrbitPopup(store: store)
    private var settingsWindow: NSWindow?

    init(store: OrbitStore) {
        self.store = store
    }

    func install() {
        let statusItem = NSStatusBar.system.statusItem(withLength: NSStatusItem.variableLength)
        item = statusItem
        guard let button = statusItem.button else { return }
        button.target = self
        button.action = #selector(pressed(_:))
        button.sendAction(on: [.leftMouseUp, .rightMouseUp])
        button.setAccessibilityHelp("클릭하면 잔여량이 열립니다. 우클릭하면 새로고침과 설정을 사용할 수 있습니다.")
        updateStatus()
        updates = store.objectWillChange.receive(on: RunLoop.main).sink { [weak self] in
            self?.updateStatus()
        }
        installAppMenu()
    }

    private func updateStatus() {
        guard let button = item?.button else { return }
        let summary = StatusSummary(store: store)
        guard displayed != summary else { return }
        switch summary.display {
        case .icon:
            button.attributedTitle = NSAttributedString()
            button.image = summary.warning ? NSImage(systemSymbolName: "exclamationmark.circle.fill",
                                                      accessibilityDescription: "Orbit 잔여량 15% 이하") : OrbitMark.icon
            button.imagePosition = .imageOnly
        case .numbers:
            // imageOnly인 채 이미지를 지우면 AppKit이 빈 이미지를 삽입할 수 있다.
            button.imagePosition = .noImage
            button.image = nil
            button.attributedTitle = summary.title
        }
        let label = summary.warning ? "Orbit 잔여량 15% 이하인 구간 있음" : "Orbit 잔여량"
        button.setAccessibilityLabel(label + "\n" + summary.detail)
        button.toolTip = summary.detail + "\n우클릭으로 새로고침 및 설정"
        displayed = summary
    }

    static func usesMenu(event: NSEvent.EventType, modifiers: NSEvent.ModifierFlags) -> Bool {
        event == .rightMouseUp || (event == .leftMouseUp && modifiers.contains(.control))
    }

    @objc private func pressed(_ button: NSStatusBarButton) {
        let event = NSApp.currentEvent
        if Self.usesMenu(event: event?.type ?? .leftMouseUp, modifiers: event?.modifierFlags ?? []) {
            popup.dismiss()
            guard let window = button.window else { return }
            let anchor = window.convertToScreen(button.convert(button.bounds, to: nil))
            button.highlight(true)
            defer { button.highlight(false) }
            makeMenu().popUp(positioning: nil, at: NSPoint(x: anchor.minX, y: anchor.minY - 4), in: nil)
        } else if popup.isVisible {
            popup.dismiss()
        } else {
            store.refresh(after: 300)
            popup.show(below: button)
        }
    }

    private func command(_ title: String, symbol: String, key: String, action: Selector) -> NSMenuItem {
        let item = NSMenuItem(title: title, action: action, keyEquivalent: key)
        item.target = self
        item.image = NSImage(systemSymbolName: symbol, accessibilityDescription: nil)
        return item
    }

    func makeMenu() -> NSMenu {
        let menu = NSMenu(title: "Orbit")
        menu.autoenablesItems = false
        let refreshItem = command("새로고침", symbol: "arrow.clockwise", key: "r", action: #selector(refresh))
        refreshItem.isEnabled = store.canRefresh && store.loading.isEmpty
        menu.addItem(refreshItem)
        if let status = lastUpdate {
            let info = NSMenuItem(title: status, action: nil, keyEquivalent: "")
            info.isEnabled = false
            menu.addItem(info)
        }
        menu.addItem(.separator())
        menu.addItem(command("설정…", symbol: "gearshape", key: ",", action: #selector(settings)))
        menu.addItem(command("Orbit 종료", symbol: "power", key: "q", action: #selector(quit)))
        return menu
    }

    private var lastUpdate: String? {
        if !store.loading.isEmpty { return "조회 중…" }
        let recorded = store.visible.filter { !store.active($0).isEmpty }
        guard let oldest = recorded.compactMap({ store.snapshot($0)?.asOf }).min() else { return nil }
        let minutes = max(0, (Int64(Date.now.timeIntervalSince1970) - oldest) / 60)
        let age: String
        switch minutes {
        case 0: age = "방금"
        case 1..<60: age = "\(minutes)분 전"
        case 60..<1440: age = "\(minutes / 60)시간 전"
        default: age = "\(minutes / 1440)일 전"
        }
        return age + " 기준" + (recorded.contains(where: store.stale) ? " · 저장값 포함" : "")
    }

    @objc private func refresh() {
        guard store.canRefresh, store.loading.isEmpty else { return }
        store.refresh()
    }

    @objc private func quit() { NSApp.terminate(nil) }

    @objc private func settings() {
        popup.dismiss()
        if settingsWindow?.isVisible != true {
            let host = NSHostingController(rootView: SettingsPanel(store: store))
            let window = NSWindow(contentViewController: host)
            window.styleMask = [.titled, .closable, .miniaturizable]
            window.title = "Orbit 설정"
            window.isReleasedWhenClosed = false
            window.setContentSize(host.view.fittingSize)
            window.center()
            settingsWindow = window
        }
        NSApp.activate(ignoringOtherApps: true)
        settingsWindow?.makeKeyAndOrderFront(nil)
    }

    // 설정 창에서 단축키와 Claude 입력란의 기본 편집 기능을 사용할 수 있게 한다.
    private func installAppMenu() {
        let main = NSMenu()
        let appMenu = NSMenu(title: "Orbit")
        appMenu.addItem(command("새로고침", symbol: "arrow.clockwise", key: "r", action: #selector(refresh)))
        appMenu.addItem(command("설정…", symbol: "gearshape", key: ",", action: #selector(settings)))
        appMenu.addItem(.separator())
        appMenu.addItem(command("Orbit 종료", symbol: "power", key: "q", action: #selector(quit)))
        let edit = NSMenu(title: "편집")
        edit.addItem(withTitle: "오려두기", action: #selector(NSText.cut(_:)), keyEquivalent: "x")
        edit.addItem(withTitle: "복사하기", action: #selector(NSText.copy(_:)), keyEquivalent: "c")
        edit.addItem(withTitle: "붙여넣기", action: #selector(NSText.paste(_:)), keyEquivalent: "v")
        edit.addItem(withTitle: "모두 선택", action: #selector(NSText.selectAll(_:)), keyEquivalent: "a")
        let windowMenu = NSMenu(title: "윈도우")
        windowMenu.addItem(withTitle: "닫기", action: #selector(NSWindow.performClose(_:)), keyEquivalent: "w")
        for menu in [appMenu, edit, windowMenu] {
            let parent = NSMenuItem()
            parent.submenu = menu
            main.addItem(parent)
        }
        NSApp.mainMenu = main
    }
}
