import Foundation

public enum ClaudeRecord {
    public struct Entry: Sendable {
        public let used: String
        public let hours: String
        public let minutes: String

        public init(used: String, hours: String, minutes: String) {
            self.used = used
            self.hours = hours
            self.minutes = minutes
        }

        fileprivate func window(label: String, maxHours: Int, now: Int64) throws -> QuotaWindow? {
            if used.isEmpty && hours.isEmpty && minutes.isEmpty { return nil }
            guard let percent = Double(used.replacingOccurrences(of: ",", with: ".")),
                  (0...100).contains(percent),
                  let h = Int(hours.isEmpty ? "0" : hours), (0...maxHours).contains(h),
                  let m = Int(minutes.isEmpty ? "0" : minutes), (0..<60).contains(m),
                  (1...maxHours * 60).contains(h * 60 + m) else { throw OrbitError.invalidData }
            return QuotaWindow(label: label, used: percent, reset: now + Int64(h * 60 + m) * 60)
        }
    }

    public static func manual(session: Entry, week: Entry, now: Int64) throws -> Snapshot {
        let windows = try [session.window(label: "5시간", maxHours: 5, now: now),
                           week.window(label: "주간", maxHours: 168, now: now)].compactMap { $0 }
        guard !windows.isEmpty else { throw OrbitError.invalidData }
        return Snapshot(asOf: now, windows: windows)
    }

    // 상태줄 스크립트는 파일을 통째로 교체하므로 매번 같은 경로를 다시 연다.
    public static func load(_ url: URL, now: Int64) throws -> Snapshot {
        guard url.isFileURL, url.pathExtension.lowercased() == "json" else { throw OrbitError.invalidFile }
        let fd = open(url.path, O_RDONLY | O_CLOEXEC | O_NOFOLLOW | O_NONBLOCK)
        guard fd >= 0 else { throw OrbitError.invalidFile }
        defer { close(fd) }
        var info = stat()
        guard fstat(fd, &info) == 0, (info.st_mode & S_IFMT) == S_IFREG,
              (1...4096).contains(info.st_size) else { throw OrbitError.invalidFile }
        var bytes = [UInt8](repeating: 0, count: 4097)
        let size = read(fd, &bytes, bytes.count)
        guard size == info.st_size else { throw OrbitError.invalidFile }
        return try QuotaParser.parse(Data(bytes.prefix(size)), for: .claude, now: now)
    }
}
