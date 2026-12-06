import SwiftUI
import Shared

@main
struct PocketKeyApp: App {
    @Environment(\.scenePhase) private var phase

    var body: some Scene {
        WindowGroup {
            ZStack {
                ComposeView().ignoresSafeArea(.all)
                // Datenschutzschirm: im App-Umschalter keine Passwörter sichtbar
                if phase != .active { PrivacyShield() }
            }
        }
    }
}

struct ComposeView: UIViewControllerRepresentable {
    func makeUIViewController(context: Context) -> UIViewController { MainViewControllerKt.MainViewController() }
    func updateUIViewController(_ vc: UIViewController, context: Context) {}
}

struct PrivacyShield: View {
    var body: some View {
        ZStack {
            Color(red: 0.055, green: 0.067, blue: 0.086).ignoresSafeArea()
            VStack(spacing: 12) {
                Image(systemName: "lock.shield.fill").font(.system(size: 64)).foregroundColor(.white)
                Text("PocketKey").font(.title2.bold()).foregroundColor(.white)
            }
        }
    }
}
