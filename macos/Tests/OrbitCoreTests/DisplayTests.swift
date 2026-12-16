import Foundation
import XCTest
@testable import OrbitCore

final class DisplayTests: XCTestCase {
    func testKoreanRelativeTimes() {
        for (seconds, expected) in [(0, "초기화됨"), (59, "곧 초기화"), (60, "1분 뒤 초기화"),
                                    (3600, "1시간 뒤 초기화"), (4879, "1시간 21분 뒤 초기화"),
                                    (86399, "23시간 59분 뒤 초기화"), (86400, "1일 뒤 초기화"),
                                    (183601, "2일 3시간 뒤 초기화")] {
            let window = QuotaWindow(label: "주간", used: 0, reset: Int64(seconds) + 10)
            XCTAssertEqual(window.countdown(at: 10), expected)
        }
        XCTAssertEqual(QuotaWindow(label: "기본", used: 0, reset: 0).countdown(at: 10), "초기화 시간 미제공")
    }

    func testPercentRanges() {
        for (used, expected) in [(0.0,"100%"), (0.0000000000000001,">99%"), (1,"99%"),
                                 (85.5,"15%"), (99,"1%"), (99.8,"<1%"), (100,"0%")] {
            XCTAssertEqual(QuotaWindow(label: "기본", used: used, reset: 0).percent, expected)
        }
    }

    func testManualInput() throws {
        typealias Entry = ClaudeRecord.Entry
        let empty = Entry(used: "", hours: "", minutes: "")
        let session = Entry(used: "23.5", hours: "1", minutes: "5")
        let week = Entry(used: "100", hours: "168", minutes: "")
        let both = try ClaudeRecord.manual(session: session, week: week, now: 100)
        XCTAssertEqual(both.windows.map(\.percent), ["77%", "0%"])
        XCTAssertEqual(both.windows.map(\.reset), [4000,604900])
        XCTAssertEqual(try ClaudeRecord.manual(session: empty, week: week, now: 100).windows.count, 1)
        for bad in [empty, week, Entry(used: "nan", hours: "1", minutes: ""),
                    Entry(used: "30", hours: "5", minutes: "1"),
                    Entry(used: "30", hours: "0", minutes: "0"),
                    Entry(used: "101", hours: "", minutes: "59")] {
            XCTAssertThrowsError(try ClaudeRecord.manual(session: bad, week: empty, now: 100))
        }
    }

    func testClaudeLocalFileAndInvalidReplacements() throws {
        let url = FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString + ".json")
        defer { try? FileManager.default.removeItem(at: url) }
        let json = #"{"as_of":100,"rate_limits":{"five_hour":{"used_percentage":12,"resets_at":300}}}"#
        try Data(json.utf8).write(to: url)
        XCTAssertEqual(try ClaudeRecord.load(url, now: 200).windows.first?.percent, "88%")
        try Data(json.replacingOccurrences(of: ":12,", with: ":56,").utf8).write(to: url, options: .atomic)
        XCTAssertEqual(try ClaudeRecord.load(url, now: 200).windows.first?.percent, "44%")
        XCTAssertThrowsError(try ClaudeRecord.load(url, now: 300))
        try Data(repeating: 0, count: 4097).write(to: url)
        XCTAssertThrowsError(try ClaudeRecord.load(url, now: 200))
    }
}
