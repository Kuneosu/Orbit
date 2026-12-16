import Foundation
import XCTest
@testable import OrbitCore

final class QuotaParserTests: XCTestCase {
    private let now: Int64 = 1_704_067_200

    private func fixture(_ provider: Provider) throws -> Data {
        var root = URL(fileURLWithPath: #filePath)
        for _ in 0..<4 { root.deleteLastPathComponent() }
        return try Data(contentsOf: root.appending(path: "shared/fixtures/\(provider.rawValue).json"))
    }

    private func parse(_ provider: Provider, _ text: String) throws -> Snapshot {
        try QuotaParser.parse(Data(text.utf8), for: provider, now: now)
    }

    private func expectError(_ expected: OrbitError, _ provider: Provider, _ text: String,
                             file: StaticString = #filePath, line: UInt = #line) {
        XCTAssertThrowsError(try parse(provider, text), file: file, line: line) {
            XCTAssertEqual($0 as? OrbitError, expected, file: file, line: line)
        }
    }

    func testSharedFixtures() throws {
        let expected: [(Provider, Int64, [String], [String])] = [
            (.codex, now, ["73%", "98%"], ["4시간 8분 뒤 초기화", "6일 18시간 뒤 초기화"]),
            (.gemini, now, ["88%", "15%"], ["1시간 뒤 초기화", "1일 뒤 초기화"]),
            (.claude, now - 900, ["<1%", ">99%"], ["곧 초기화", "2일 뒤 초기화"])
        ]
        for (provider, asOf, percent, countdown) in expected {
            let data = try QuotaParser.parse(fixture(provider), for: provider, now: now)
            XCTAssertEqual(data.asOf, asOf)
            XCTAssertEqual(data.windows.map(\.label), ["5시간", "주간"])
            XCTAssertEqual(data.windows.map(\.percent), percent)
            XCTAssertEqual(data.windows.map { $0.countdown(at: now) }, countdown)
        }
    }

    func testExpirationAtExactSecondAndPartialResults() throws {
        for provider in Provider.allCases {
            let input = try fixture(provider)
            let windows = try QuotaParser.parse(input, for: provider, now: now).windows
            let first = try XCTUnwrap(windows.first)
            let last = try XCTUnwrap(windows.last)
            let partial = try QuotaParser.parse(input, for: provider, now: first.reset)
            XCTAssertEqual(partial.windows, [last])
            XCTAssertThrowsError(try QuotaParser.parse(input, for: provider, now: last.reset)) {
                XCTAssertEqual($0 as? OrbitError, .expired)
            }
        }
    }

    func testCodexFallbackAndDurationLabels() throws {
        let durations = [("null", "추가"), ("45", "45분"), ("120", "2시간"), ("2880", "2일")]
        for (duration, label) in durations {
            let source = #"{"rateLimits":{"primary":null,"secondary":{"usedPercent":0,"windowDurationMins":\#(duration)}}}"#
            let result = try parse(.codex, source)
            XCTAssertEqual(result.windows, [QuotaWindow(label: label, used: 0, reset: 0)])
        }
        let partial = #"{"rateLimits":{"primary":{"usedPercent":100},"secondary":{"usedPercent":101}}}"#
        XCTAssertEqual(try parse(.codex, partial).windows, [QuotaWindow(label: "기본", used: 100, reset: 0)])
    }

    func testCodexRejectsOtherLimitsAndMalformedValues() {
        expectError(.invalidData, .codex, #"{"rateLimits":{"limitId":"other","primary":{"usedPercent":0}}}"#)
        expectError(.invalidData, .codex, #"{"rateLimitsByLimitId":{"codex":null},"rateLimits":{"primary":{"usedPercent":0}}}"#)
        expectError(.invalidData, .codex, #"{"rateLimits":{"primary":{"usedPercent":0,"resetsAt":1704070800000}}}"#)
        for bad in ["-1", "100.1", "true", #""80""#, "null"] {
            expectError(.invalidData, .codex, #"{"rateLimits":{"primary":{"usedPercent":\#(bad)}}}"#)
        }
    }

    private func gemini(_ buckets: String) -> String {
        #"{"status":"SUCCESS","command":{"data":{"groups":[{"name":" gEMINI ","buckets":[\#(buckets)]}]}}}"#
    }

    func testGeminiDecimalBoundariesAndUnknownReset() throws {
        let samples = [("0", "0%"), ("1e-20", "<1%"), ("0.01", "1%"), ("0.575", "58%"),
                       ("0.99", "99%"), ("0.995", ">99%"), ("1", "100%")]
        for (fraction, expected) in samples {
            let source = gemini(#"{"window":"5h","remaining_fraction":\#(fraction),"reset_time":"?"}"#)
            let window = try XCTUnwrap(parse(.gemini, source).windows.first)
            XCTAssertEqual(window.percent, expected)
            XCTAssertEqual(window.reset, 0)
        }
    }

    func testGeminiSkipsAmbiguousPeriodsAndRejectsAmbiguousGroups() throws {
        let repeated = #"{"window":"5h","remaining_fraction":0.5}"#
        let source = gemini(#"\#(repeated),\#(repeated),{"window":"weekly","remaining_fraction":1}"#)
        XCTAssertEqual(try parse(.gemini, source).windows.map(\.label), ["주간"])
        let groups = #"{"name":"Gemini","buckets":[\#(repeated)]},{"name":"Gemini Models","buckets":[]}"#
        expectError(.invalidData, .gemini, #"{"status":"SUCCESS","command":{"data":{"groups":[\#(groups)]}}}"#)
        expectError(.unavailable, .gemini, #"{"status":"ERROR"}"#)
        for bad in ["-0.01", "1.01", "false", #""0.5""#, "null"] {
            expectError(.invalidData, .gemini, gemini(#"{"window":"5h","remaining_fraction":\#(bad)}"#))
        }
    }

    func testClaudeValidatesFileAndRetainsOnlyQuota() throws {
        func source(_ stamp: Int64, _ used: String, _ reset: String) -> String {
            #"""
            {"as_of":\#(stamp),"rate_limits":{"five_hour":{"used_percentage":\#(used),"resets_at":\#(reset)}},
             "session_id":"ignore-this","workspace":{"name":"ignore-this"}}
            """#
        }
        let valid = source(now + 300, "12.5", "\(now + 300 + 18_300)")
        let snapshot = try parse(.claude, valid)
        XCTAssertEqual(snapshot.asOf, now + 300)
        XCTAssertFalse(String(decoding: try JSONEncoder().encode(snapshot), as: UTF8.self).contains("ignore-this"))
        expectError(.invalidFile, .claude, valid + String(repeating: " ", count: 4096))
        expectError(.invalidFile, .claude, source(now + 301, "0", "\(now + 3600)"))
        for bad in ["0", "\(now)", "\(now + 18_301)", "\(now + 1).25", "\(Int64.max)", "true", "null"] {
            expectError(.invalidFile, .claude, source(now, "0", bad))
        }
        for bad in ["-1", "100.1", "false", #""80""#, "null"] {
            expectError(.invalidFile, .claude, source(now, bad, "\(now + 100)"))
        }
    }

    func testMalformedInputsReturnOnlyOrbitErrors() {
        for provider in Provider.allCases {
            for source in ["", "{", "[]", "{}", "null"] {
                expectError(provider == .claude ? .invalidFile : .invalidData, provider, source)
            }
        }
    }
}
