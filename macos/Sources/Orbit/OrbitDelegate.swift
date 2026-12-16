import AppKit
import OrbitCore

@MainActor
final class OrbitDelegate: NSObject, NSApplicationDelegate {
    static let store = OrbitStore()
    private let status = StatusController(store: OrbitDelegate.store)
    private var timer: Timer?

    func applicationDidFinishLaunching(_ notification: Notification) {
        if let id = Bundle.main.bundleIdentifier,
           NSRunningApplication.runningApplications(withBundleIdentifier: id).contains(where: {
               $0.processIdentifier != ProcessInfo.processInfo.processIdentifier && !$0.isTerminated
           }) {
            NSApp.terminate(nil)
            return
        }
        status.install()
        Self.store.refresh()
        NSWorkspace.shared.notificationCenter.addObserver(
            self, selector: #selector(wake), name: NSWorkspace.didWakeNotification, object: nil)
        let heartbeat = Timer(timeInterval: 60, repeats: true) { _ in
            Task { @MainActor in Self.store.refresh(after: 900) }
        }
        heartbeat.tolerance = 4
        RunLoop.main.add(heartbeat, forMode: .common)
        timer = heartbeat
    }

    @objc private func wake() {
        Self.store.refresh(after: 300)
    }

    func applicationShouldTerminate(_ sender: NSApplication) -> NSApplication.TerminateReply {
        timer?.invalidate()
        NSWorkspace.shared.notificationCenter.removeObserver(self)
        guard !Self.store.loading.isEmpty else { return .terminateNow }
        Task {
            await Self.store.stop()
            sender.reply(toApplicationShouldTerminate: true)
        }
        return .terminateLater
    }
}
