import SwiftUI
import OrbitCore

struct ServiceRow: View {
    let provider: Provider
    @ObservedObject var store: OrbitStore

    var body: some View {
        let windows = store.active(provider)
        VStack(alignment: .leading, spacing: 9) {
            HStack(spacing: 7) {
                Text(provider.title).font(.system(size: 18, weight: .bold, design: .rounded))
                if let window = windows.first {
                    Text(window.label).font(.subheadline.bold())
                        .padding(.horizontal, 5).padding(.vertical, 1)
                        .overlay(RoundedRectangle(cornerRadius: 4).stroke(lineWidth: 1))
                }
                Spacer(minLength: 2)
                if let window = windows.first {
                    Text(window.countdown(at: store.now)).font(.callout.weight(.medium)).monospacedDigit()
                }
            }
            if let first = windows.first {
                HStack(spacing: 14) {
                    InkNumber(percent: first.percent).frame(width: first.percent.count > 3 ? 121 : 92, height: 40)
                    InkGauge(remaining: first.remaining, barcode: store.barcode).frame(height: 29)
                }
                .accessibilityElement(children: .ignore)
                .accessibilityLabel("\(first.percent) 남음")
                ForEach(windows.dropFirst(), id: \.label) { window in
                    HStack(spacing: 7) {
                        Text(window.label)
                        Text(window.percent).bold()
                        InkGauge(remaining: window.remaining, barcode: store.barcode).frame(height: 11)
                        Text(window.countdown(at: store.now)).foregroundStyle(Color.mutedInk)
                    }
                    .font(.callout).monospacedDigit()
                }
            }
            if provider == .claude {
                Text(claudeMessage).foregroundStyle(Color.mutedInk).font(.subheadline)
            } else if let error = store.errors[provider] {
                Text(message(error) + (windows.isEmpty ? "" : " · 저장값"))
                    .foregroundStyle(Color.mutedInk).font(.subheadline).textSelection(.enabled)
            } else if windows.isEmpty {
                Text(store.loading.contains(provider) ? "한도 확인 중…" : "새 한도를 기다리고 있습니다.")
                    .font(.callout).foregroundStyle(Color.mutedInk)
            } else if store.stale(provider) {
                Text("이전 기록").foregroundStyle(Color.mutedInk).font(.subheadline)
            }
        }
    }

    private var claudeMessage: String {
        if store.errors[.claude] == .invalidFile { return "상태줄 파일 확인 필요" }
        if store.errors[.claude] == .expired { return "초기화 이후 기록이 필요합니다." }
        if store.snapshot(.claude) == nil { return "아이콘 우클릭 → 설정에서 등록하세요." }
        if store.active(.claude).isEmpty { return "초기화 이후 기록이 필요합니다." }
        if store.hasFile { return store.stale(.claude) ? "상태줄 파일 · 이전 기록" : "상태줄 파일" }
        return "직접 입력한 기록"
    }

    private func message(_ error: OrbitError) -> String {
        switch error {
        case .missingTool: return provider == .codex ? "Codex CLI 설치가 필요합니다." : "Antigravity CLI 설치가 필요합니다."
        case .loginRequired: return provider == .codex ? "터미널에서 codex login을 실행하세요." : "터미널에서 agy login을 실행하세요."
        case .timeout: return "조회 시간 초과"
        case .expired: return "초기화 이후 새 한도를 기다리고 있습니다."
        case .invalidData, .invalidFile: return "한도 형식을 확인할 수 없습니다."
        case .unavailable: return "조회 실패 · 네트워크와 로그인을 확인하세요."
        }
    }
}
