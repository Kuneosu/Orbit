import Foundation

public enum QuotaParser {
    private typealias Object = [String: Any]

    public static func parse(_ data: Data, for provider: Provider, now: Int64) throws -> Snapshot {
        let malformed: OrbitError = provider == .claude ? .invalidFile : .invalidData
        guard now >= 0, provider != .claude || data.count <= 4096,
              let root = try? JSONSerialization.jsonObject(with: data) as? Object else {
            throw malformed
        }
        let snapshot: Snapshot
        switch provider {
        case .codex:
            snapshot = Snapshot(asOf: now, windows: try codex(root))
        case .gemini:
            snapshot = Snapshot(asOf: now, windows: try gemini(root))
        case .claude:
            snapshot = try claude(root, now: now)
        }
        guard !snapshot.windows.isEmpty else { throw malformed }
        let current = snapshot.active(at: now)
        guard !current.isEmpty else { throw OrbitError.expired }
        return Snapshot(asOf: snapshot.asOf, windows: current)
    }

    // JSONSerialization은 true와 false도 NSNumber로 반환한다.
    private static func number(_ value: Any?) -> NSNumber? {
        guard let number = value as? NSNumber, CFGetTypeID(number) != CFBooleanGetTypeID(),
              number.doubleValue.isFinite else { return nil }
        return number
    }

    private static func integer(_ value: Any?) -> Int64? {
        guard let number = number(value) else { return nil }
        return Int64(number.stringValue)
    }

    private static func percentage(_ value: Any?) -> Double? {
        guard let used = number(value)?.doubleValue, (0...100).contains(used) else { return nil }
        return used
    }

    private static func codex(_ result: Object) throws -> [QuotaWindow] {
        let byID = result["rateLimitsByLimitId"] as? Object
        // 개별 한도가 명시되면 다른 모델의 기본값으로 대체하지 않는다.
        guard let limits = (byID?["codex"] ?? result["rateLimits"]) as? Object else {
            throw OrbitError.invalidData
        }
        if let id = limits["limitId"], !(id is NSNull), id as? String != "codex" {
            throw OrbitError.invalidData
        }
        return ["primary", "secondary"].compactMap { key in
            guard let item = limits[key] as? Object,
                  let used = percentage(item["usedPercent"]) else { return nil }
            var reset: Int64 = 0
            if let raw = item["resetsAt"], !(raw is NSNull) {
                // 밀리초 단위의 값이 수만 년 뒤의 시각으로 표시되는 것을 막는다.
                guard let epoch = integer(raw), (0...253_402_300_799).contains(epoch) else { return nil }
                reset = epoch
            }
            let minutes = integer(item["windowDurationMins"]) ?? 0
            let label: String
            if minutes <= 0 { label = key == "primary" ? "기본" : "추가" }
            else if minutes == 10_080 { label = "주간" }
            else if minutes % 1440 == 0 { label = "\(minutes / 1440)일" }
            else if minutes % 60 == 0 { label = "\(minutes / 60)시간" }
            else { label = "\(minutes)분" }
            return QuotaWindow(label: label, used: used, reset: reset)
        }
    }

    private static func gemini(_ root: Object) throws -> [QuotaWindow] {
        guard let status = root["status"] as? String else { throw OrbitError.invalidData }
        guard status == "SUCCESS" else { throw OrbitError.unavailable }
        guard let command = root["command"] as? Object, let data = command["data"] as? Object,
              let groups = data["groups"] as? [Any] else { throw OrbitError.invalidData }
        let matches = groups.compactMap { $0 as? Object }.filter { group in
            let name = (group["name"] as? String)?.trimmingCharacters(in: .whitespacesAndNewlines)
            return ["gemini", "gemini models"].contains(name?.lowercased() ?? "")
        }
        guard matches.count == 1, let buckets = matches[0]["buckets"] as? [Any] else {
            throw OrbitError.invalidData
        }
        let items = buckets.compactMap { $0 as? Object }
        return [("5h", "5시간"), ("weekly", "주간")].compactMap { key, label in
            let entries = items.filter { $0["window"] as? String == key }
            guard entries.count == 1, let raw = number(entries[0]["remaining_fraction"]),
                  let fraction = Decimal(string: raw.stringValue, locale: Locale(identifier: "en_US_POSIX")),
                  (0...1).contains(fraction) else { return nil }
            // Android와 동일하게 십진수로 변환한 뒤 표시 단계에서만 반올림한다.
            var used = NSDecimalNumber(decimal: (1 - fraction) * 100).doubleValue
            if fraction > 0 && used == 100 { used = 100.0.nextDown }
            return QuotaWindow(label: label, used: used, reset: resetTime(entries[0]["reset_time"]))
        }
    }

    private static func resetTime(_ value: Any?) -> Int64 {
        guard let text = value as? String else { return 0 }
        let formatter = ISO8601DateFormatter()
        if text.contains(".") { formatter.formatOptions.insert(.withFractionalSeconds) }
        guard let date = formatter.date(from: text) else { return 0 }
        return max(0, Int64(date.timeIntervalSince1970))
    }

    private static func claude(_ root: Object, now: Int64) throws -> Snapshot {
        guard let stamp = integer(root["as_of"]), stamp > 0, stamp - now <= 300,
              let limits = root["rate_limits"] as? Object else { throw OrbitError.invalidFile }
        let periods: [(String, String, Int64)] = [
            ("five_hour", "5시간", 5 * 3600), ("seven_day", "주간", 7 * 86400)
        ]
        var windows: [QuotaWindow] = []
        for (key, label, duration) in periods {
            guard let value = limits[key], !(value is NSNull) else { continue }
            guard let item = value as? Object, let used = percentage(item["used_percentage"]),
                  let reset = integer(item["resets_at"]), reset > stamp, reset - stamp <= duration + 300
            else { throw OrbitError.invalidFile }
            windows.append(QuotaWindow(label: label, used: used, reset: reset))
        }
        // 파일을 다시 읽어도 기록 시각은 유지한다.
        return Snapshot(asOf: stamp, windows: windows)
    }
}
