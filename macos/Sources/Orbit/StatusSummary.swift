import AppKit
import OrbitCore

/// 한 줄에는 팝업의 대표 잔여율을, 도움말에는 모든 유효 구간을 표시한다.
struct StatusSummary: Equatable {
    let display: OrbitStore.StatusDisplay
    let title: NSAttributedString
    let detail: String
    let warning: Bool

    @MainActor
    init(store: OrbitStore) {
        display = store.statusDisplay
        let content = NSMutableAttributedString()
        let font = NSFont.monospacedDigitSystemFont(ofSize: 12, weight: .medium)
        var lines: [String] = []
        for provider in store.visible {
            let value: String
            let description: String
            let windows = store.active(provider)
            if store.loading.contains(provider) {
                value = "…"
                description = "조회 중"
            } else if let error = store.errors[provider] {
                value = error == .expired ? "—" : "오류"
                description = Self.message(error)
            } else if let primary = windows.first {
                let manual = provider == .claude && !store.hasFile
                let stale = store.stale(provider)
                value = primary.percent + (stale || manual ? "*" : "")
                let note = manual ? " · 직접 입력" : (stale ? " · 이전 기록" : "")
                description = windows.map { "\($0.label) \($0.percent) 남음" }.joined(separator: " · ") + note
            } else {
                value = "—"
                if provider == .claude && !store.hasFile && store.snapshot(provider) == nil {
                    description = "미등록"
                } else {
                    description = store.snapshot(provider) == nil ? "데이터 없음" : "유효한 한도 없음"
                }
            }
            if display == .numbers {
                if content.length > 0 { content.append(NSAttributedString(string: "\u{2002}", attributes: [.font: font])) }
                content.append(NSAttributedString(string: provider.initial, attributes: [
                    .font: NSFont.systemFont(ofSize: 13, weight: .bold),
                    .foregroundColor: provider.statusColor
                ]))
                content.append(NSAttributedString(string: " " + value, attributes: [
                    .font: font, .foregroundColor: NSColor.labelColor
                ]))
            }
            lines.append("\(provider.title) · \(description)")
        }
        title = content
        detail = lines.joined(separator: "\n")
        warning = store.low
    }

    private static func message(_ error: OrbitError) -> String {
        let reason: String
        switch error {
        case .missingTool: reason = "CLI 설치 필요"
        case .loginRequired: reason = "로그인 필요"
        case .unavailable: reason = "서비스 연결 확인 필요"
        case .timeout: reason = "시간 초과"
        case .invalidData: reason = "한도 형식 확인 필요"
        case .invalidFile: reason = "상태줄 파일 확인 필요"
        case .expired: return "만료 · 새 한도 없음"
        }
        return "조회 실패 · " + reason
    }
}

private extension Provider {
    var initial: String { self == .gemini ? "G" : "C" }

    // 같은 C라도 서비스별 색을 부여한다. 메뉴 막대의 실제 외관을 따라 명도를 바꾼다.
    var statusColor: NSColor {
        NSColor(name: "Orbit." + rawValue) { appearance in
            let dark = appearance.bestMatch(from: [.darkAqua, .aqua]) == .darkAqua
            switch self {
            case .codex:
                return dark ? NSColor(srgbRed: 0.38, green: 0.74, blue: 1, alpha: 1)
                            : NSColor(srgbRed: 0, green: 0.33, blue: 0.78, alpha: 1)
            case .gemini:
                return dark ? NSColor(srgbRed: 0.83, green: 0.62, blue: 1, alpha: 1)
                            : NSColor(srgbRed: 0.45, green: 0.14, blue: 0.72, alpha: 1)
            case .claude:
                return dark ? NSColor(srgbRed: 1, green: 0.67, blue: 0.32, alpha: 1)
                            : NSColor(srgbRed: 0.69, green: 0.27, blue: 0, alpha: 1)
            }
        }
    }
}
