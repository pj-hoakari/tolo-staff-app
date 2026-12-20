import SwiftUI

struct ContentView: View {
    var body: some View {
        #if DEBUG
        if ProcessInfo.processInfo.arguments.contains("--uitesting") {
            UITestAppShellView()
        } else {
            SessionRootView()
        }
        #else
        SessionRootView()
        #endif
    }
}

#if DEBUG
#Preview {
    UITestAppShellView()
}
#endif
