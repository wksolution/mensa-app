import SwiftUI
import ComposeApp

@main
struct iOSApp: App {
    init() {
        // Before launch ends: registers the background refresh and the notification delegate.
        IosNotificationsKt.startIosNotifications()
    }

    var body: some Scene {
        WindowGroup {
            ContentView()
        }
    }
}
