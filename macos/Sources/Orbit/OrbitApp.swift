import AppKit

@main
enum OrbitApp {
    @MainActor static func main() {
        let application = NSApplication.shared
        let delegate = OrbitDelegate()
        application.setActivationPolicy(.accessory)
        application.delegate = delegate
        withExtendedLifetime(delegate) { application.run() }
    }
}
