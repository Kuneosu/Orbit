import SwiftUI

extension Color {
    static let ink = Color(white: 0.075)
    static let mutedInk = Color(white: 0.33)
}

struct InkPaper: View {
    // 고정된 입자 타일을 재사용해 갱신 중에도 무늬가 바뀌지 않게 한다.
    private static let tile: Image = {
        let width = 128
        var seed: UInt32 = 251
        let bytes: [UInt8] = (0..<(width * width)).map { _ in
            seed = 1664525 &* seed &+ 1013904223
            let shade = 242 + Int(seed >> 24) % 12
            return UInt8(shade - (seed % 31 == 0 ? Int(seed >> 16) % 45 : 0))
        }
        guard let provider = CGDataProvider(data: Data(bytes) as CFData),
              let image = CGImage(width: width, height: width, bitsPerComponent: 8, bitsPerPixel: 8,
                                  bytesPerRow: width, space: CGColorSpaceCreateDeviceGray(),
                                  bitmapInfo: [], provider: provider, decode: nil, shouldInterpolate: false,
                                  intent: .defaultIntent) else { return Image(systemName: "square.fill") }
        return Image(decorative: image, scale: 2)
    }()

    var body: some View {
        Rectangle().fill(ImagePaint(image: Self.tile)).accessibilityHidden(true)
    }
}
