import Foundation

/// Centralized constants: the App Group identifier.
/// Mirrors taijobi-web/src/lib/config.ts for the shared concepts.
enum TaijobiConfig {
    /// App Group container — shared between the main app, share extension,
    /// and widget. The SQLite database lives inside this container so all
    /// three targets see the same data without IPC.
    static let appGroup = "group.com.taijobi.app"
}
