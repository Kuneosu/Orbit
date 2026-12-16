import Foundation
import XCTest
@testable import OrbitCore

final class CommandClientTests: XCTestCase {
    private func mock(_ body: String) throws -> URL {
        let url = FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString)
        try ("#!/bin/sh\nset -eu\n" + body + "\n").write(to: url, atomically: true, encoding: .utf8)
        try FileManager.default.setAttributes([.posixPermissions: 0o700], ofItemAtPath: url.path)
        addTeardownBlock { try FileManager.default.removeItem(at: url) }
        return url
    }

    func testCodexInitializesThenReadsOnlyMatchingResult() async throws {
        let cli = try mock(#"""
            test "$*" = 'app-server --listen stdio://'
            read -r line
            case "$line" in *'"method":"initialize"'*) ;; *) exit 1 ;; esac
            echo '{"id":1,"result":{}}'
            read -r line
            case "$line" in *'"method":"initialized"'*) ;; *) exit 1 ;; esac
            read -r line
            case "$line" in *'"method":"account/rateLimits/read"'*) ;; *) exit 1 ;; esac
            echo '{"id":2,"method":"serverRequest"}'
            echo '{"id":3,"result":{"other":true}}'
            echo '{"method":"notification"}'
            echo '{"id":2,"result":{"rateLimits":{}}}'
            read -r line || exit 0
            """#)
        let data = try await CommandClient.read(.codex, executable: cli, timeout: 3)
        XCTAssertEqual(String(decoding: data, as: UTF8.self), #"{"rateLimits":{}}"#)
    }

    func testGeminiDiscardsLoginDetailsAndDiagnostics() async throws {
        let cli = try mock(#"""
            echo 'diagnostic' >&2
            case "$*" in
                'login --status') echo 'details' ;;
                'usage --json') printf '{"status":"SUCCESS"}' ;;
                *) exit 1 ;;
            esac
            """#)
        let data = try await CommandClient.read(.gemini, executable: cli, timeout: 3)
        XCTAssertEqual(String(decoding: data, as: UTF8.self), #"{"status":"SUCCESS"}"#)
    }

    func testGeminiStopsOnFailedLoginStatus() async throws {
        let cli = try mock(#"""
            if test "$*" = 'login --status'; then exit 1; fi
            echo 'unexpected'
            """#)
        do {
            _ = try await CommandClient.read(.gemini, executable: cli, timeout: 3)
            XCTFail("로그인 상태 확인 실패 후 조회가 계속됐습니다.")
        } catch OrbitError.loginRequired {}
    }

    func testCodexRejectsMalformedResponse() async throws {
        let cli = try mock("read -r line\necho 'broken'")
        do {
            _ = try await CommandClient.read(.codex, executable: cli, timeout: 3)
            XCTFail("올바르지 않은 응답이 전달됐습니다.")
        } catch OrbitError.invalidData {}
    }

    func testCodexSanitizesLoginError() async throws {
        let cli = try mock(#"""
            read -r line
            echo '{"id":1,"error":{"code":401,"message":"details"}}'
            """#)
        do {
            _ = try await CommandClient.read(.codex, executable: cli, timeout: 3)
            XCTFail("인증 오류가 전달되지 않았습니다.")
        } catch OrbitError.loginRequired {}
    }

    func testGeminiRejectsOversizedOutput() async throws {
        let cli = try mock(#"""
            if test "$*" = 'login --status'; then exit 0; fi
            exec /usr/bin/head -c 262145 /dev/zero
            """#)
        do {
            _ = try await CommandClient.read(.gemini, executable: cli, timeout: 3)
            XCTFail("응답 크기 제한을 초과했습니다.")
        } catch OrbitError.invalidData {}
    }

    func testTimeoutWhileWaitingForResponse() async throws {
        let cli = try mock("exec /bin/sleep 5")
        do {
            _ = try await CommandClient.read(.codex, executable: cli, timeout: 0.15)
            XCTFail("대기 시간이 만료되지 않았습니다.")
        } catch OrbitError.timeout {}
    }

    func testCancellationDuringStatusCheck() async throws {
        let cli = try mock("exec /bin/sleep 5")
        let task = Task { try await CommandClient.read(.gemini, executable: cli, timeout: 3) }
        try await Task.sleep(nanoseconds: 100_000_000)
        task.cancel()
        do {
            _ = try await task.value
            XCTFail("조회가 취소되지 않았습니다.")
        } catch is CancellationError {}
    }
}
