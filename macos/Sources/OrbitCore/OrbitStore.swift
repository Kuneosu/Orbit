import Combine
import Foundation

@MainActor
public final class OrbitStore: ObservableObject {
    public typealias Loader = @Sendable (Provider, URL?) async throws -> Snapshot

    public enum StatusDisplay: String, Sendable {
        case icon, numbers
    }

    // 이전 버전의 서비스 설정과 한도 기록은 그대로 두고 표시 방식만 저장한다.
    private static let displayKey = "orbit.statusDisplay.v1"
    @Published public var statusDisplay: StatusDisplay {
        didSet {
            guard statusDisplay != oldValue else { return }
            defaults?.set(statusDisplay.rawValue, forKey: Self.displayKey)
        }
    }

    private struct Settings: Codable {
        var visible: Set<Provider> = [.codex, .gemini]
        var barcode = true
        var snapshots: [Provider: Snapshot] = [:]
        var claudeFile: URL?
    }

    @Published private var settings: Settings
    @Published public private(set) var errors = [Provider: OrbitError]()
    @Published public private(set) var now: Int64
    @Published public private(set) var loading: Set<Provider> = []
    private let defaults: UserDefaults?
    private let loader: Loader
    private let clock: () -> Int64
    private let key = "orbit.settings.v1"
    private var tasks = [Provider: Task<Void, Never>]()
    private var attempts = [Provider: Int64]()

    public init(defaults: UserDefaults? = .standard, loader: @escaping Loader = OrbitStore.fetch,
                clock: @escaping () -> Int64 = { Int64(Date.now.timeIntervalSince1970) }) {
        self.defaults = defaults
        self.statusDisplay = defaults?.string(forKey: Self.displayKey)
            .flatMap(StatusDisplay.init(rawValue:)) ?? .numbers
        self.clock = clock
        self.loader = loader
        self.now = clock()
        var saved = defaults?.data(forKey: key).flatMap { try? JSONDecoder().decode(Settings.self, from: $0) } ?? Settings()
        if saved.visible.isEmpty { saved.visible = [.codex, .gemini] }
        self.settings = saved
    }

    private func save() {
        if let data = try? JSONEncoder().encode(settings) { defaults?.set(data, forKey: key) }
    }

    public var visible: [Provider] { Provider.allCases.filter(settings.visible.contains) }
    public var hasFile: Bool { settings.claudeFile != nil }
    public var barcode: Bool {
        get { settings.barcode }
        set { settings.barcode = newValue; save() }
    }
    public var low: Bool {
        visible.contains { provider in
            !loading.contains(provider) && errors[provider] == nil
                && active(provider).contains { $0.remaining <= 15 }
        }
    }
    public var canRefresh: Bool { visible.contains { $0 != .claude || hasFile } }

    public func snapshot(_ provider: Provider) -> Snapshot? { settings.snapshots[provider] }
    public func active(_ provider: Provider) -> [QuotaWindow] { snapshot(provider)?.active(at: now) ?? [] }
    public func stale(_ provider: Provider) -> Bool {
        guard let snapshot = snapshot(provider) else { return false }
        return errors[provider] != nil || now - snapshot.asOf >= 1800
            || (provider == .claude && !hasFile) || (provider != .claude && attempts[provider] == nil)
    }

    public func setVisible(_ provider: Provider, _ enabled: Bool) {
        guard settings.visible.contains(provider) != enabled else { return }
        if enabled {
            settings.visible.insert(provider)
            refresh(only: provider)
        } else {
            guard settings.visible.count > 1 else { return }
            settings.visible.remove(provider)
            cancel(provider)
        }
        save()
    }

    private func cancel(_ provider: Provider) {
        tasks.removeValue(forKey: provider)?.cancel()
        loading.remove(provider)
        attempts[provider] = nil
        errors[provider] = nil
    }

    public func setClaude(_ snapshot: Snapshot?, file: URL? = nil) {
        cancel(.claude)
        now = clock()
        settings.claudeFile = file
        settings.snapshots[.claude] = snapshot
        attempts[.claude] = now
        save()
    }

    public nonisolated static func fetch(_ provider: Provider, file: URL?) async throws -> Snapshot {
        if provider == .claude {
            guard let file else { throw OrbitError.invalidFile }
            return try ClaudeRecord.load(file, now: Int64(Date.now.timeIntervalSince1970))
        }
        let data = try await CommandClient.read(provider)
        return try QuotaParser.parse(data, for: provider, now: Int64(Date.now.timeIntervalSince1970))
    }

    // 시간 표시만 갱신하는 동안에는 CLI를 호출하지 않는다.
    public func refresh(after interval: Int64 = 0, only: Provider? = nil) {
        now = clock()
        for provider in visible where only == nil || provider == only {
            guard !loading.contains(provider), provider != .claude || hasFile else { continue }
            let previous = attempts[provider] ?? 0
            let reset = snapshot(provider)?.windows.contains { $0.reset > previous && $0.reset <= now } == true
            if !reset, let attempt = attempts[provider], now >= attempt, now - attempt < interval { continue }
            attempts[provider] = now
            loading.insert(provider)
            let file = provider == .claude ? settings.claudeFile : nil
            tasks[provider] = Task { [weak self, loader] in
                let result: Result<Snapshot, OrbitError>
                do { result = .success(try await loader(provider, file)) }
                catch { result = .failure(error as? OrbitError ?? .unavailable) }
                guard !Task.isCancelled, let self else { return }
                switch result {
                case .success(let snapshot):
                    self.settings.snapshots[provider] = snapshot
                    self.errors[provider] = nil
                    self.save()
                case .failure(let error):
                    if error == .loginRequired || error == .expired {
                        // 로그아웃하거나 유효 구간이 모두 만료된 뒤에는 과거 한도를 노출하지 않는다.
                        self.settings.snapshots[provider] = nil
                        self.save()
                    }
                    self.errors[provider] = error
                }
                self.loading.remove(provider)
                self.tasks[provider] = nil
            }
        }
    }

    public func stop() async {
        let pending = tasks.values
        for provider in visible { cancel(provider) }
        for task in pending { await task.value }
    }

    func waitForRefresh() async {
        for task in tasks.values { await task.value }
    }
}
