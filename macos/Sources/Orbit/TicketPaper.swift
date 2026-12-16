import SwiftUI

struct TicketPaper: View {
    let dividers: [Anchor<CGRect>]

    var body: some View {
        GeometryReader { proxy in
            let edge = outline(in: proxy)
            InkPaper()
                .overlay(edge.stroke(Color.ink.opacity(0.22), lineWidth: 1.5))
                .clipShape(edge)
        }
        .allowsHitTesting(false)
        .accessibilityHidden(true)
    }

    // 각 절취선의 실제 위치에서 원을 빼 종이와 테두리 모두 같은 곡선을 따른다.
    private func outline(in proxy: GeometryProxy) -> Path {
        let bounds = CGRect(origin: .zero, size: proxy.size)
        let path = RoundedRectangle(cornerRadius: 14, style: .continuous).path(in: bounds)
        guard !dividers.isEmpty else { return path }
        let holes = CGMutablePath()
        for divider in dividers {
            let line = proxy[divider]
            for x in [bounds.minX, bounds.maxX] {
                let circle = CGRect(x: x - line.height / 2, y: line.minY, width: line.height, height: line.height)
                holes.addEllipse(in: circle)
            }
        }
        return Path(path.cgPath.subtracting(holes))
    }
}
