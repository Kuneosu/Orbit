import SwiftUI

struct InkNumber: View {
    let percent: String

    var body: some View {
        Canvas { context, size in
            let limited = percent.first == "<" || percent.first == ">"
            let digits = percent.compactMap(\.wholeNumberValue)
            let width = CGFloat((limited ? 50 : 0) + digits.count * 80 + 64)
            let scale = min(size.width / width, size.height / 100)
            context.translateBy(x: 0, y: (size.height - scale * 100) / 2)
            context.scaleBy(x: scale, y: scale)
            func draw(_ path: Path, into canvas: inout GraphicsContext) {
                canvas.fill(path, with: .color(.ink), style: FillStyle(eoFill: true))
            }
            if limited {
                var sign = context
                if percent.first == ">" {
                    sign.translateBy(x: 40, y: 0)
                    sign.scaleBy(x: -1, y: 1)
                }
                draw(Self.less, into: &sign)
                context.translateBy(x: 50, y: 0)
            }
            for digit in digits where Self.digits.indices.contains(digit) {
                draw(Self.digits[digit], into: &context)
                context.translateBy(x: 80, y: 0)
            }
            context.translateBy(x: 0, y: 17)
            context.scaleBy(x: 0.83, y: 0.83)
            draw(Self.symbol, into: &context)
        }.accessibilityLabel(percent)
    }

    // Android의 Ink.java와 같은 68 × 100 격자에 그린다.
    private static func glyph(_ commands: String) -> Path {
        var path = Path()
        var point = CGPoint.zero
        for token in commands.split(separator: " ") {
            let values = token.dropFirst().split(separator: ",").compactMap { Int($0) }
            switch token.first {
            case "Z": path.closeSubpath(); continue
            case "V": point.y = CGFloat(values[0])
            case "H": point.x = CGFloat(values[0])
            default: point = CGPoint(x: values[0], y: values[1])
            }
            if token.first == "M" { path.move(to: point) }
            else { path.addLine(to: point) }
        }
        return path
    }

    private static let digits = [
        glyph("M14,0 H54 L68,14 V86 L54,100 H14 L0,86 V14 Z M24,18 H44 L49,23 V77 L44,82 H24 L19,77 V23 Z"),
        glyph("M6,19 L29,0 H46 V82 H65 V100 H3 V82 H26 V24 L6,40 Z"),
        glyph("M0,14 L14,0 H54 L68,14 V43 L20,80 V82 H68 V100 H0 V72 L49,34 V23 L44,18 H24 L19,23 V33 H0 Z"),
        glyph("M0,14 L14,0 H54 L68,14 V40 L58,49 L68,58 V86 L54,100 H14 L0,86 V68 H19 V77 L24,82 H44 L49,77 V63 L44,58 H21 V41 H44 L49,36 V23 L44,18 H24 L19,23 V31 H0 Z"),
        glyph("M0,57 L36,0 H59 V57 H68 V75 H59 V100 H40 V75 H0 Z M18,57 H40 V23 Z"),
        glyph("M2,0 H66 V18 H20 V38 L27,34 H54 L68,48 V86 L54,100 H14 L0,86 V69 H19 V77 L24,82 H44 L49,77 V57 L44,52 H26 L20,58 H2 Z"),
        glyph("M0,14 L14,0 H54 L68,14 V28 H49 V23 L44,18 H24 L19,23 V41 L27,36 H54 L68,50 V86 L54,100 H14 L0,86 Z M19,59 L24,54 H44 L49,59 V77 L44,82 H24 L19,77 Z"),
        glyph("M0,0 H68 V19 L31,100 H9 L46,19 H18 V33 H0 Z"),
        glyph("M0,14 L14,0 H54 L68,14 V40 L58,49 L68,58 V86 L54,100 H14 L0,86 V58 L10,49 L0,40 Z M19,22 L24,17 H44 L49,22 V36 L44,41 H24 L19,36 Z M19,63 L24,58 H44 L49,63 V78 L44,83 H24 L19,78 Z"),
        glyph("M0,14 L14,0 H54 L68,14 V86 L54,100 H14 L0,86 V72 H19 V77 L24,82 H44 L49,77 V59 L41,64 H14 L0,50 Z M19,23 L24,18 H44 L49,23 V41 L44,46 H24 L19,41 Z")
    ]
    private static let symbol = glyph("M8,0 H27 L35,8 V35 L27,43 H8 L0,35 V8 Z M13,12 H22 V31 H13 Z M57,0 H72 L20,100 H5 Z M50,57 H69 L77,65 V92 L69,100 H50 L42,92 V65 Z M55,69 H64 V88 H55 Z")
    private static let less = glyph("M40,12 V33 L16,50 L40,67 V88 L0,59 V41 Z")
}
