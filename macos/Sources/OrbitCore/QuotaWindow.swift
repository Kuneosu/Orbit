import Foundation

public struct QuotaWindow: Codable, Equatable, Sendable {
    public let label: String
    public let used: Double
    public let reset: Int64

    public init(label: String, used: Double, reset: Int64) {
        self.label = label
        self.used = used
        self.reset = reset
    }

    public var remaining: Double {
        let value = max(0, 100 - used)
        return used > 0 ? min(Double(100).nextDown, value) : 100
    }

    public var percent: String {
        if remaining > 0 && remaining < 1 { return "<1%" }
        if remaining > 99 && remaining < 100 { return ">99%" }
        return "\(Int(remaining.rounded()))%"
    }

    public func countdown(at now: Int64) -> String {
        guard reset > 0 else { return "초기화 시간 미제공" }
        guard reset > now else { return "초기화됨" }
        let minutes = (reset - now) / 60
        if minutes == 0 { return "곧 초기화" }
        let hours = minutes / 60
        let days = hours / 24
        var units = [String]()
        if days > 0 { units.append("\(days)일") }
        if hours % 24 > 0 { units.append("\(hours % 24)시간") }
        if days == 0 && minutes % 60 > 0 { units.append("\(minutes % 60)분") }
        return units.joined(separator: " ") + " 뒤 초기화"
    }
}
