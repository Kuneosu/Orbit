import SwiftUI
import UniformTypeIdentifiers
import OrbitCore

struct ClaudeView: View {
    @ObservedObject var store: OrbitStore
    let done: () -> Void
    @State private var session = EntryFields()
    @State private var week = EntryFields()
    @State private var error: String?
    @State private var confirmRemoval = false
    @State private var reading: Task<Void, Never>?

    var body: some View {
        VStack(alignment: .leading, spacing: 12) {
            Text("상태줄 파일 연결").font(.headline)
            Text("Claude Code 상태줄에서 내보낸 한도 전용 JSON을 선택하세요. 새로고침할 때마다 다시 읽습니다.")
                .font(.callout).foregroundStyle(Color.mutedInk)
            Button("JSON 파일 선택…") { chooseFile() }
            Divider()
            HStack {
                Text("직접 입력").font(.headline)
                Spacer()
                Link("Claude 사용량 열기 ↗", destination: URL(string: "https://claude.ai/settings/usage")!)
            }
            Text("사용한 비율과 초기화까지 남은 시간을 입력하세요. 비워 둔 구간은 저장하지 않습니다.")
                .font(.callout).foregroundStyle(Color.mutedInk)
            fields("5시간", input: $session)
            fields("주간", input: $week)
            if let error {
                Text(error).font(.callout.bold()).fixedSize(horizontal: false, vertical: true)
            }
            if store.snapshot(.claude) != nil || store.hasFile {
                Text("새로 저장하면 기존 기록과 파일 연결이 대체됩니다.")
                    .font(.subheadline).foregroundStyle(Color.mutedInk)
            }
            HStack {
                if store.snapshot(.claude) != nil || store.hasFile {
                    Button("등록 해제") { confirmRemoval = true }
                        .alert("Claude Code 기록을 지울까요?", isPresented: $confirmRemoval) {
                            Button("취소", role: .cancel) {}
                            Button("등록 해제", role: .destructive) { store.setClaude(nil); done() }
                        } message: { Text("Orbit에 저장한 기록만 지웁니다. 원본 파일은 유지됩니다.") }
                }
                Spacer()
                Button("직접 입력 저장") {
                    do {
                        let record = try ClaudeRecord.manual(session: session.entry, week: week.entry,
                                                             now: Int64(Date.now.timeIntervalSince1970))
                        store.setClaude(record)
                        done()
                    } catch {
                        self.error = "0~100%와 남은 시간을 입력하세요. 5시간 구간은 최대 5시간, 주간은 168시간까지입니다."
                    }
                }.buttonStyle(.borderedProminent)
            }
        }
        .disabled(reading != nil)
        .onDisappear { reading?.cancel(); reading = nil }
    }

    private struct EntryFields {
        var used = ""
        var hours = ""
        var minutes = ""
        var entry: ClaudeRecord.Entry { .init(used: used, hours: hours, minutes: minutes) }
    }

    private func fields(_ label: String, input: Binding<EntryFields>) -> some View {
        HStack(spacing: 6) {
            Text(label).frame(width: 43, alignment: .leading)
            TextField("사용률", text: input.used).accessibilityLabel(label + " 사용률")
            Text("%")
            TextField("시간", text: input.hours).accessibilityLabel(label + " 남은 시간")
            Text("시간")
            TextField("분", text: input.minutes).accessibilityLabel(label + " 남은 분")
            Text("분")
        }.textFieldStyle(.roundedBorder)
    }

    private func chooseFile() {
        let picker = NSOpenPanel()
        picker.allowedContentTypes = [.json]
        picker.canChooseDirectories = false
        picker.allowsMultipleSelection = false
        picker.prompt = "연결"
        NSApp.activate(ignoringOtherApps: true)
        let result = picker.runModal()
        guard result == .OK, let file = picker.url else { return }
        reading = Task {
            defer { if !Task.isCancelled { reading = nil } }
            do {
                let record = try await OrbitStore.fetch(.claude, file: file)
                guard !Task.isCancelled else { return }
                store.setClaude(record, file: file)
                done()
            } catch {
                guard !Task.isCancelled else { return }
                self.error = "유효한 한도가 없습니다. 최신 orbit-claude.json 파일을 선택하세요."
            }
        }
    }
}
