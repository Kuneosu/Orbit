import ServiceManagement
import SwiftUI
import OrbitCore

struct PreferencesView: View {
    @ObservedObject var store: OrbitStore
    let editClaude: () -> Void
    @State private var login = SMAppService.mainApp.status
    @State private var loginError = false
    @State private var busy = false

    var body: some View {
        VStack(alignment: .leading, spacing: 12) {
            HStack {
                Text("상태바 표시").font(.headline)
                Spacer()
                Picker("상태바 표시", selection: $store.statusDisplay) {
                    Text("아이콘").tag(OrbitStore.StatusDisplay.icon)
                    Text("수치").tag(OrbitStore.StatusDisplay.numbers)
                }
                .labelsHidden()
                .pickerStyle(.segmented)
                .frame(width: 174)
            }
            Text(store.statusDisplay == .numbers
                 ? "서비스별 잔여율을 표시합니다. 마우스를 올리면 전체 이름과 구간별 잔여율을 볼 수 있습니다."
                 : "궤도 아이콘만 표시합니다. 잔여율이 15% 이하인 구간이 있으면 느낌표로 바뀝니다.")
                .font(.subheadline).foregroundStyle(Color.mutedInk)
            Divider()
            Text("표시 항목").font(.headline)
            ForEach(Provider.allCases) { provider in
                HStack {
                    Toggle(isOn: Binding(
                        get: { store.visible.contains(provider) },
                        set: { store.setVisible(provider, $0) }
                    )) {
                        Text(provider == .gemini ? "Gemini · Antigravity" : provider.title)
                    }
                    .disabled(store.visible == [provider])
                    if provider == .claude && store.visible.contains(.claude) {
                        Spacer()
                        Button(store.snapshot(.claude) == nil && !store.hasFile ? "등록" : "수정", action: editClaude)
                    }
                }
            }
            Text("선택한 서비스만 조회합니다. 하나 이상 선택하세요.")
                .font(.subheadline).foregroundStyle(Color.mutedInk)
            Divider()
            Text("잔여량 게이지").font(.headline)
            HStack(spacing: 14) {
                ForEach([false, true], id: \.self) { barcode in
                    Button {
                        store.barcode = barcode
                    } label: {
                        VStack(spacing: 7) {
                            InkGauge(remaining: 68, barcode: barcode).frame(height: 16)
                            Text(barcode ? "바코드" : "일반 막대").font(.callout.weight(.medium))
                        }
                        .padding(10)
                        .contentShape(Rectangle())
                        .background(.black.opacity(store.barcode == barcode ? 0.045 : 0))
                        .overlay(RoundedRectangle(cornerRadius: 8)
                            .stroke(store.barcode == barcode ? Color.ink : Color.ink.opacity(0.3),
                                    lineWidth: store.barcode == barcode ? 1.8 : 0.8))
                    }
                    .buttonStyle(.plain)
                    .accessibilityAddTraits(store.barcode == barcode ? .isSelected : [])
                }
            }
            Divider()
            Toggle("Mac 로그인 시 자동 실행", isOn: Binding(
                get: { login == .enabled || login == .requiresApproval },
                set: updateLogin
            )).disabled(busy)
            if login == .requiresApproval || loginError {
                Text(loginError ? "자동 실행 설정을 바꾸지 못했습니다." : "시스템 설정에서 Orbit을 허용해 주세요.")
                Button("로그인 항목 열기") { SMAppService.openSystemSettingsLoginItems() }
            }
        }
        .onAppear { login = SMAppService.mainApp.status }
    }

    private func updateLogin(_ enabled: Bool) {
        busy = true
        loginError = false
        Task {
            defer {
                login = SMAppService.mainApp.status
                busy = false
            }
            do {
                if enabled { try SMAppService.mainApp.register() }
                else { try await SMAppService.mainApp.unregister() }
            } catch { loginError = true }
        }
    }
}
