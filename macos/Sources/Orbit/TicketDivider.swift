import SwiftUI

struct TicketDivider: View {
    struct Cutouts: PreferenceKey {
        static let defaultValue: [Anchor<CGRect>] = []

        static func reduce(value: inout [Anchor<CGRect>], nextValue: () -> [Anchor<CGRect>]) {
            value.append(contentsOf: nextValue())
        }
    }

    var body: some View {
        Canvas { context, size in
            var perforation = Path()
            perforation.move(to: CGPoint(x: 14, y: size.height / 2))
            perforation.addLine(to: CGPoint(x: size.width - 14, y: size.height / 2))
            context.stroke(perforation, with: .color(.ink.opacity(0.62)), style: StrokeStyle(lineWidth: 1, dash: [4, 4]))
        }
        .frame(height: 12)
        .anchorPreference(key: Cutouts.self, value: .bounds) { [$0] }
        .accessibilityHidden(true)
    }
}
