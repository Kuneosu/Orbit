import SwiftUI
import OrbitCore

struct SettingsPanel: View {
    @ObservedObject var store: OrbitStore
    @State private var editingClaude = false

    var body: some View {
        VStack(alignment: .leading, spacing: 12) {
            if editingClaude {
                HStack {
                    IconButton(name: "설정으로 돌아가기", symbol: "chevron.left") {
                        editingClaude = false
                    }
                    Text("Claude Code 등록").font(.title3.bold())
                }
                ClaudeView(store: store) { editingClaude = false }
            } else {
                PreferencesView(store: store) { editingClaude = true }
            }
        }
        .padding(20)
        .frame(width: 378, alignment: .leading)
        .fixedSize()
        .foregroundStyle(Color.ink)
        .background(InkPaper())
        .tint(Color.ink)
        .environment(\.colorScheme, .light)
    }
}
