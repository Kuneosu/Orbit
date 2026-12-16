import AppKit
import SwiftUI
import OrbitCore

@MainActor
final class OrbitPopup: NSPanel {
    private weak var anchorButton: NSStatusBarButton?

    init(store: OrbitStore) {
        super.init(contentRect: .zero, styleMask: [.borderless, .nonactivatingPanel],
                   backing: .buffered, defer: false)
        title = "Orbit 잔여량"
        isReleasedWhenClosed = false
        isOpaque = false
        backgroundColor = .clear
        hasShadow = true
        isMovable = false
        level = .popUpMenu
        hidesOnDeactivate = false
        collectionBehavior = [.transient, .canJoinAllSpaces, .fullScreenAuxiliary]

        // 최초 표시 후 조회가 완료되거나 구간이 만료돼도 상단을 고정한 채 높이만 바꾼다.
        let host = NSHostingView(rootView: OrbitPanel(store: store)
            .onGeometryChange(for: CGSize.self) { $0.size } action: { [weak self] size in
                guard let self, self.isVisible else { return }
                self.place(size)
            })
        host.sizingOptions = [.intrinsicContentSize]
        contentView = host
    }

    override var canBecomeKey: Bool { true }

    func show(below button: NSStatusBarButton) {
        guard let view = contentView, button.window != nil else { return }
        anchorButton = button
        view.layoutSubtreeIfNeeded()
        place(view.fittingSize)
        makeKeyAndOrderFront(nil)
        button.highlight(true)
    }

    static func frame(for size: CGSize, anchor: CGRect, visibleFrame: CGRect) -> CGRect {
        let width = ceil(size.width)
        let height = ceil(size.height)
        let left = max(visibleFrame.minX + 6,
                       min(round(anchor.midX - width / 2), visibleFrame.maxX - width - 6))
        let top = min(anchor.minY, visibleFrame.maxY) - 5
        return CGRect(x: left, y: max(visibleFrame.minY + 6, top - height), width: width, height: height)
    }

    private func place(_ size: CGSize) {
        guard size.width > 0, size.height > 0, let button = anchorButton,
              let window = button.window, let screen = window.screen else { return }
        let anchor = window.convertToScreen(button.convert(button.bounds, to: nil))
        let target = Self.frame(for: size, anchor: anchor, visibleFrame: screen.visibleFrame)
        guard target != frame else { return }
        setFrame(target, display: true, animate: false)
        invalidateShadow()
    }

    func dismiss() {
        anchorButton?.highlight(false)
        anchorButton = nil
        orderOut(nil)
    }

    override func cancelOperation(_ sender: Any?) { dismiss() }

    override func resignKey() {
        super.resignKey()
        // 같은 아이콘을 다시 눌렀을 때는 버튼의 클릭 처리에서 한 번만 닫는다.
        if let button = anchorButton, let window = button.window,
           window.convertToScreen(button.convert(button.bounds, to: nil)).contains(NSEvent.mouseLocation) { return }
        if anchorButton != nil && isVisible { dismiss() }
    }
}
