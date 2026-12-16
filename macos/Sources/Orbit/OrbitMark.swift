import AppKit

@MainActor
enum OrbitMark {
    // 메뉴 막대의 밝기와 선택 상태에 맞춰 macOS가 아이콘 색을 정한다.
    static let icon: NSImage = {
        let image = NSImage(size: NSSize(width: 21, height: 18), flipped: false) { _ in
            let transform = NSAffineTransform()
            transform.translateX(by: 10, yBy: 9)
            transform.rotate(byDegrees: 34)
            transform.concat()
            NSColor.black.set()
            for width in [CGFloat(15), 7.5] {
                let path = NSBezierPath(ovalIn: NSRect(x: -width / 2, y: -7.5, width: width, height: 15))
                path.lineWidth = 1.4
                path.stroke()
            }
            NSBezierPath(ovalIn: NSRect(x: 4.7, y: 0.1, width: 3.9, height: 3.9)).fill()
            return true
        }
        image.isTemplate = true
        return image
    }()
}
