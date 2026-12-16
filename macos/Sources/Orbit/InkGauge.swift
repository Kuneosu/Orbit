import SwiftUI

struct InkGauge: View {
    let remaining: Double
    let barcode: Bool
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    private static let lines = [3,2,1,2,4,2,2,1,1,2,2,2,4,2,1,2,3,1,2,2,2,3,1,2,4,1,1,2,2,2,3,2,1,2,2,1]

    var body: some View {
        GeometryReader { proxy in
            let size = proxy.size
            ZStack(alignment: .leading) {
                Color(white: 0.78)
                Color.ink.frame(width: size.width * remaining / 100)
                    .animation(reduceMotion ? nil : .easeOut(duration: 0.35), value: remaining)
            }
            .mask {
                if barcode {
                    Canvas { context, size in
                        let widths = Self.lines
                        let repeats = max(1, Int((size.width / 104).rounded()))
                        let unit = size.width / CGFloat(widths.reduce(0,+) * repeats - widths.last!)
                        var x: CGFloat = 0
                        var path = Path()
                        for index in 0..<(widths.count * repeats) {
                            let width = unit * CGFloat(widths[index % widths.count])
                            if index.isMultiple(of: 2) {
                                path.addRect(CGRect(x: x, y: 0, width: width, height: size.height))
                            }
                            x += width
                        }
                        context.fill(path, with: .color(.black))
                    }
                } else {
                    RoundedRectangle(cornerRadius: size.height * 0.15)
                        .frame(height: size.height * 0.58)
                }
            }
        }
        .accessibilityHidden(true)
    }
}
