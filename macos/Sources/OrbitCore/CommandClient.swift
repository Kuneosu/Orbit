import Darwin
import Foundation

public enum CommandClient {
    // Finder로 실행한 앱은 터미널의 PATH를 물려받지 않을 수 있다.
    private static var directories: [String] {
        let home = FileManager.default.homeDirectoryForCurrentUser.path
        let path = ProcessInfo.processInfo.environment["PATH"] ?? ""
        return ["\(home)/.local/bin", "/opt/homebrew/bin", "/usr/local/bin"]
            + path.split(separator: ":").filter { $0.hasPrefix("/") }.map(String.init)
    }

    public static func executable(for provider: Provider) -> URL? {
        let candidates: [String]
        switch provider {
        case .codex:
            candidates = [
                "/Applications/Codex.app/Contents/Resources/codex",
                "/Applications/ChatGPT.app/Contents/Resources/codex-cli/CodexCLI.app/Contents/MacOS/codex"
            ] + directories.map { "\($0)/codex" }
        case .gemini:
            candidates = directories.map { "\($0)/agy" }
        case .claude:
            return nil
        }
        let manager = FileManager.default
        for path in candidates where manager.isExecutableFile(atPath: path) {
            var directory: ObjCBool = false
            if manager.fileExists(atPath: path, isDirectory: &directory), !directory.boolValue {
                return URL(fileURLWithPath: path)
            }
        }
        return nil
    }

    public static func read(_ provider: Provider) async throws -> Data {
        guard let tool = executable(for: provider) else { throw OrbitError.missingTool }
        return try await read(provider, executable: tool)
    }

    // 동기 파이프 작업을 UI와 Swift 협력 스레드 풀에서 분리한다.
    static func read(_ provider: Provider, executable: URL, timeout: TimeInterval = 30) async throws -> Data {
        let cancellation = CancellationFlag()
        return try await withTaskCancellationHandler {
            try await withCheckedThrowingContinuation { continuation in
                DispatchQueue.global(qos: .utility).async {
                    do {
                        let deadline = DispatchTime.now() + timeout
                        func run(_ arguments: [String], seconds: Int, limit: Int) throws -> Data {
                            let request = Request(deadline: min(deadline, .now() + .seconds(seconds)),
                                                  cancellation: cancellation)
                            return try request.run(executable, arguments, limit: limit)
                        }
                        let data: Data
                        switch provider {
                        case .codex:
                            data = try run(["app-server", "--listen", "stdio://"], seconds: 20, limit: 2_000_000)
                        case .gemini:
                            _ = try run(["login", "--status"], seconds: 8, limit: 0)
                            data = try run(["usage", "--json"], seconds: 22, limit: 256 * 1024)
                        case .claude:
                            throw OrbitError.missingTool
                        }
                        try cancellation.check()
                        continuation.resume(returning: data)
                    } catch let error as OrbitError {
                        continuation.resume(throwing: error)
                    } catch is CancellationError {
                        continuation.resume(throwing: CancellationError())
                    } catch {
                        // 시스템 오류에 들어 있는 CLI 경로나 원본 응답을 전달하지 않는다.
                        continuation.resume(throwing: OrbitError.unavailable)
                    }
                }
            }
        } onCancel: {
            cancellation.cancel()
        }
    }

    private final class CancellationFlag: @unchecked Sendable {
        private let lock = NSLock()
        private var cancelled = false

        func cancel() { lock.withLock { cancelled = true } }
        func check() throws {
            if lock.withLock({ cancelled }) { throw CancellationError() }
        }
    }

    private struct Request {
        let deadline: DispatchTime
        let cancellation: CancellationFlag

        func check() throws {
            try cancellation.check()
            if DispatchTime.now() >= deadline { throw OrbitError.timeout }
        }

        func run(_ executable: URL, _ arguments: [String], limit: Int) throws -> Data {
            try check()
            let input = arguments.first == "app-server" ? Pipe() : nil
            let output = limit > 0 ? Pipe() : nil
            let process = Process()
            process.executableURL = executable
            process.arguments = arguments
            process.currentDirectoryURL = FileManager.default.homeDirectoryForCurrentUser
            var environment = ProcessInfo.processInfo.environment
            environment["PATH"] = directories.joined(separator: ":")
            process.environment = environment
            process.standardError = FileHandle.nullDevice
            process.standardInput = input ?? FileHandle.nullDevice
            // 로그인 상태 출력에는 계정 정보가 들어 있어 종료 코드만 사용한다.
            process.standardOutput = output ?? FileHandle.nullDevice
            try process.run()
            defer {
                try? input?.fileHandleForWriting.close()
                try? output?.fileHandleForReading.close()
                if process.isRunning {
                    process.terminate()
                    for _ in 0..<10 where process.isRunning {
                        Thread.sleep(forTimeInterval: 0.01)
                    }
                    if process.isRunning { Darwin.kill(process.processIdentifier, SIGKILL) }
                }
            }

            if let input {
                try send(#"{"id":1,"method":"initialize","params":{"clientInfo":{"name":"orbit_usage","title":"Orbit","version":"1.2.0"}}}"#, to: input)
            }
            var data = Data()
            if let output {
                var expectedID = 1
                var received = 0
                var bytes = [UInt8](repeating: 0, count: 8192)
                var fd = pollfd(fd: output.fileHandleForReading.fileDescriptor, events: Int16(POLLIN), revents: 0)
                while true {
                    try check()
                    let ready = poll(&fd, 1, 50)
                    if ready == 0 || (ready < 0 && errno == EINTR) { continue }
                    guard ready > 0 else { throw OrbitError.unavailable }
                    let length = Darwin.read(fd.fd, &bytes, bytes.count)
                    if length == 0 { break }
                    if length < 0 && errno == EINTR { continue }
                    guard length > 0 else { throw OrbitError.unavailable }
                    received += length
                    guard received <= limit else { throw OrbitError.invalidData }
                    data.append(contentsOf: bytes.prefix(length))
                    guard let input else { continue }

                    while let newline = data.firstIndex(of: 10) {
                        try check()
                        let line = data[..<newline]
                        data.removeSubrange(...newline)
                        guard !line.isEmpty, let result = try response(line, id: expectedID) else { continue }
                        if expectedID == 2 { return result }
                        try send(#"{"method":"initialized","params":{}}"#, to: input)
                        try send(#"{"id":2,"method":"account/rateLimits/read"}"#, to: input)
                        expectedID = 2
                    }
                }
            }
            while process.isRunning {
                try check()
                Thread.sleep(forTimeInterval: 0.05)
            }
            guard process.terminationStatus == 0 else {
                throw limit == 0 ? OrbitError.loginRequired : OrbitError.unavailable
            }
            guard input == nil else { throw OrbitError.invalidData }
            return data
        }

        private func send(_ message: String, to pipe: Pipe) throws {
            let fd = pipe.fileHandleForWriting.fileDescriptor
            // CLI가 먼저 종료되어도 앱에 SIGPIPE가 전달되지 않게 한다.
            guard fcntl(fd, F_SETNOSIGPIPE, 1) == 0 else { throw OrbitError.unavailable }
            let bytes = Array((message + "\n").utf8)
            guard Darwin.write(fd, bytes, bytes.count) == bytes.count else { throw OrbitError.unavailable }
        }

        private func response(_ line: Data, id: Int) throws -> Data? {
            guard let object = try? JSONSerialization.jsonObject(with: line) as? [String: Any] else {
                throw OrbitError.invalidData
            }
            guard object["method"] == nil, object["id"] as? Int == id else { return nil }
            if let error = object["error"] as? [String: Any] {
                let message = (error["message"] as? String ?? "").lowercased()
                let login = ["not logged in", "login required", "requires chatgpt", "unauthorized", "not authenticated"]
                if error["code"] as? Int == 401 || login.contains(where: message.contains) {
                    throw OrbitError.loginRequired
                }
                throw OrbitError.unavailable
            }
            guard let result = object["result"] as? [String: Any] else { throw OrbitError.invalidData }
            return try JSONSerialization.data(withJSONObject: result)
        }
    }
}
