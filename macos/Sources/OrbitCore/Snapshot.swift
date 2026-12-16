public struct Snapshot: Codable, Equatable, Sendable {
    public let asOf: Int64
    public let windows: [QuotaWindow]

    public init(asOf: Int64, windows: [QuotaWindow]) {
        self.asOf = asOf
        self.windows = windows
    }

    public func active(at now: Int64) -> [QuotaWindow] {
        windows.filter { $0.reset == 0 || $0.reset > now }
    }
}
