// L'app è tutta in Kotlin, dentro Motore: qui c'è solo ciò che iPhone vuole trovare in Swift per farla partire.
import Motore
import SwiftUI
import UIKit

@main
struct ViaggiaApp: App {
    @UIApplicationDelegateAdaptor(Avvio.self) private var avvio

    var body: some Scene {
        WindowGroup {
            Pagina()
                .ignoresSafeArea()
                // Un biglietto o una copia aperti da Mail, da File, da una chat.
                .onOpenURL { IngressoKt.aperto(url: $0) }
        }
    }
}

/// Parte prima della pagina: così anche un avviso toccato ad app chiusa apre quella giusta.
final class Avvio: NSObject, UIApplicationDelegate {
    func application(
        _ application: UIApplication,
        didFinishLaunchingWithOptions launchOptions: [UIApplication.LaunchOptionsKey: Any]? = nil
    ) -> Bool {
        IngressoKt.avvio()
        return true
    }
}

/// La pagina disegnata da Kotlin, a tutto schermo. Tastiera e margini li gestisce lei.
struct Pagina: UIViewControllerRepresentable {
    func makeUIViewController(context: Context) -> UIViewController {
        IngressoKt.pagina()
    }

    func updateUIViewController(_ controller: UIViewController, context: Context) {}
}
