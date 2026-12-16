public enum Provider: String, Codable, CaseIterable, Sendable, Identifiable {
    case codex, gemini, claude
    public var id: Self { self }
    public var title: String {
        switch self {
        case .codex: "Codex"
        case .gemini: "Gemini"
        case .claude: "Claude Code"
        }
    }
}
