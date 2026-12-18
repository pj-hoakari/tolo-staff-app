import SwiftUI

struct ContentView: View {
    var body: some View {
        if ProcessInfo.processInfo.arguments.contains("--uitesting") {
            UITestAppShellView()
        } else {
            SessionRootView()
        }
    }
}

#Preview {
    ContentView()
}
