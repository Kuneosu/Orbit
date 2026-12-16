import AppKit

// macOS 아이콘 바깥 여백과 모서리의 곡률을 1024pt 좌표계에서 정한다.
func paperPath() -> CGPath {
    let path = CGMutablePath()
    path.move(to: CGPoint(x: 412, y: 100))
    for turn in 0..<4 {
        let rotation = CGAffineTransform(translationX: 512, y: 512)
            .rotated(by: CGFloat(turn) * .pi / 2)
            .translatedBy(x: -512, y: -512)
        func point(_ x: CGFloat, _ y: CGFloat) -> CGPoint {
            CGPoint(x: x, y: y).applying(rotation)
        }
        path.addLine(to: point(612, 100))
        path.addCurve(to: point(864, 160), control1: point(757, 100), control2: point(819, 115))
        path.addCurve(to: point(924, 412), control1: point(909, 205), control2: point(924, 267))
    }
    path.closeSubpath()
    return path
}

func icon(pixels: Int) throws -> Data {
    let space = CGColorSpaceCreateDeviceRGB()
    guard let context = CGContext(
        data: nil, width: pixels, height: pixels, bitsPerComponent: 8, bytesPerRow: 0,
        space: space, bitmapInfo: CGImageAlphaInfo.premultipliedLast.rawValue
    ), let paper = CGGradient(
        colorsSpace: space, colors: [CGColor(gray: 1, alpha: 1), CGColor(gray: 0.94, alpha: 1)] as CFArray,
        locations: [0, 1]
    ) else { throw CocoaError(.fileWriteUnknown) }

    let scale = CGFloat(pixels) / 1024
    context.scaleBy(x: scale, y: scale)
    let outline = paperPath()
    context.saveGState()
    context.setShadow(offset: CGSize(width: 0, height: -10 * scale), blur: 20 * scale,
                      color: CGColor(gray: 0, alpha: 0.22))
    context.setFillColor(CGColor(gray: 0.96, alpha: 1))
    context.addPath(outline)
    context.fillPath()
    context.restoreGState()

    context.addPath(outline)
    context.clip()
    context.drawLinearGradient(paper, start: CGPoint(x: 512, y: 924), end: CGPoint(x: 512, y: 100), options: [])
    context.addPath(outline)
    context.setLineWidth(4)
    context.setStrokeColor(CGColor(gray: 0, alpha: 0.10))
    context.strokePath()

    // Android mark.xml의 중심을 원점으로 옮기고 위로 증가하는 y축에 맞춰 회전한다.
    context.translateBy(x: 512, y: 512)
    context.rotate(by: 34 * .pi / 180)
    let markScale: CGFloat = pixels <= 32 ? 10 : 9.4
    context.scaleBy(x: markScale, y: markScale)
    let ink = CGColor(gray: 16.0 / 255, alpha: 1)
    context.setStrokeColor(ink)
    context.setFillColor(ink)
    context.setLineWidth(pixels <= 32 ? 5 : 4.3)
    context.strokeEllipse(in: CGRect(x: -28, y: -28, width: 56, height: 56))
    context.strokeEllipse(in: CGRect(x: -14, y: -26, width: 28, height: 52))
    context.fillEllipse(in: CGRect(x: 19.4, y: 0.8, width: 11.2, height: 11.2))

    guard let image = context.makeImage(),
          let data = NSBitmapImageRep(cgImage: image).representation(using: .png, properties: [:])
    else { throw CocoaError(.fileWriteUnknown) }
    return data
}

guard CommandLine.arguments.count == 2 else {
    fputs("사용법: swift MakeIcon.swift Orbit.iconset\n", stderr)
    exit(1)
}
let directory = URL(fileURLWithPath: CommandLine.arguments[1], isDirectory: true)
try FileManager.default.createDirectory(at: directory, withIntermediateDirectories: true)
for size in [16, 32, 128, 256, 512] {
    for scale in [1, 2] {
        let name = "icon_\(size)x\(size)\(scale == 2 ? "@2x" : "").png"
        try icon(pixels: size * scale).write(to: directory.appendingPathComponent(name), options: .atomic)
    }
}
