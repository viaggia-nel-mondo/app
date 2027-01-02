// Un giro tra le pagine dentro il finto iPhone: fotografa, annota i testi e va avanti anche se qualcosa manca.
// Lo fa partire strumenti/finto-iphone.sh; foto e appunti finiscono nella cartella scritta in GIRO. I viaggi sono inventati.
import UIKit
import XCTest

final class Giro: XCTestCase {
    @MainActor
    func testGiro() {
        continueAfterFailure = true
        let guai = Guida().parti()
        XCTAssertTrue(guai.isEmpty, guai.joined(separator: " · "))
    }
}

@MainActor
final class Guida {
    private struct Voce {
        let testo: String
        let dove: CGRect
        let tipo: XCUIElement.ElementType
        var centro: CGPoint { CGPoint(x: dove.midX, y: dove.midY) }
    }

    private let app = XCUIApplication()
    private let casa = XCUIApplication(bundleIdentifier: "com.apple.springboard")
    private let cartella = ProcessInfo.processInfo.environment["GIRO"] ?? NSTemporaryDirectory()
    private let breve = ProcessInfo.processInfo.environment["GIRO_BREVE"] == "si"
    private let vetrinaOra = ProcessInfo.processInfo.environment["GIRO_VETRINA"] ?? "no"
    private let inizio = Date()
    private let limite = Date().addingTimeInterval(18 * 60)
    private var appunti: [String] = []
    private var testi: [String] = []
    private var guai: [String] = []
    private var schermo = CGRect.zero
    private var numero = 0
    private var tappaOra = ""
    private var muta = false
    /// L'ora che l'app deve credere: serve alle foto per l'App Store, che si fanno come se fosse mattina.
    private var ora: String?
    /// Quanto è lento questo Mac: 1 se l'app si apre nel tempo solito, al massimo 2. I Mac in prestito a volte vanno a metà velocità.
    private var passo = 1.0

    // MARK: - Il percorso

    func parti() -> [String] {
        try? FileManager.default.createDirectory(atPath: cartella + "/foto", withIntermediateDirectories: true)
        app.launchEnvironment["VIAGGIO_PROVA"] = cartella
        app.launchArguments += ["-AppleLanguages", "(it)", "-AppleLocale", "it_IT"]
        if vetrinaOra == "si" { vetrina(); return fine() }
        if vetrinaOra == "ritocco" { ritocco(); return fine() }

        tappa("Oggi") {
            pausa(4); guarda("oggi")
            tocca("No, grazie")
            // Secondo l'ora la scheda in alto è più lunga, e questi pulsanti scendono sotto il bordo.
            tocca("Avvisami", scorri: 3); pausa(1); guarda("avvisami")
            if tocca("Taxi e altre corse", scorri: 3) { pausa(4); guarda("rientro"); if tocca("Mostra al tassista", scorri: 3) { guarda("tassista") } }
        }
        tappa("Programma") {
            tocca("Programma"); pausa(2); guarda("programma")
            if tocca("Mappa") { pausa(6); guarda("programma-mappa"); tocca("Elenco") }
            if tocca("Buckingham", scorri: 2) { pausa(4); guarda("luogo"); manda("Manda a un compagno", poi: "Messaggio con link") }
        }
        tappa("Esplora") {
            tocca("Esplora"); pausa(12); guarda("esplora")
            app.pinch(withScale: 2.5, velocity: 2); pausa(3); guarda("esplora-vicino")
            trascina(CGVector(dx: 0.3, dy: 0.45), CGVector(dx: 0.7, dy: 0.45)); pausa(3); guarda("esplora-spostata")
            if tocca("Elenco e filtri") { pausa(2); guarda("esplora-elenco"); trascina(); pausa(1); guarda("esplora-elenco-giu") }
        }
        tappa("Trasporti") {
            tocca("Trasporti"); pausa(1); guarda("trasporti")
            guard tocca("Scegli la destinazione") else { return }
            pausa(2); guarda("trasporti-dove")
            guard tocca("Strand Palace Hotel"), tocca("Cerca mezzi") else { return }
            pausa(12); guarda("trasporti-mezzi"); trascina(); pausa(1); guarda("trasporti-mezzi-giu")
        }
        tappa("Volo") {
            guard tocca("Biglietti"), tocca("VM215") else { return }
            pausa(1); guarda("volo")
            // Prima si salva e poi si rinuncia: in tutti e due i casi la pagina del calendario deve andarsene.
            for tasto in ["Fine", "Annulla"] {
                guard tocca("Aggiungi al calendario", scorri: 4) else { return }
                pausa(4); guarda("calendario")
                let chiuso = chiudiCalendario(con: tasto); guarda("dopo-calendario")
                if !chiuso { guai.append("con «\(tasto)» la pagina del calendario non si chiude, o non lo capisco: guardare la foto"); return }
            }
        }
        tappa("Invita") { invita() }

        tappa("Viaggio in due") { viaggioInDue() }
        if breve {
            tappa("Sdraiato") { sdraiato() }
            tappa("Impostazioni") { tocca("Impostazioni"); pausa(1); guarda("impostazioni") }
            return fine()
        }
        tappa("Giorno e ora") {
            guard tocca("Trasporti") else { return }
            if tocca("🕘") { pausa(1); guarda("scegli-ora"); tocca("OK") }
            if tocca("📅") { pausa(1); guarda("scegli-giorno"); tocca("OK"); guarda("giorno-e-ora") }
            XCUIDevice.shared.orientation = .landscapeLeft; pausa(3)
            if tocca("🕘") { pausa(1); guarda("scegli-ora-sdraiato"); tocca("Annulla") }
            if tocca("📅") { pausa(1); guarda("scegli-giorno-sdraiato"); tocca("Annulla") }
            XCUIDevice.shared.orientation = .portrait; pausa(3)
        }
        tappa("Cercami") {
            guard tocca("Cercami") else { return }
            pausa(2); guarda("cercami")
            scrivi("ramen"); pausa(2); guarda("cercami-scritto")
            if tocca("Cerca ") { pausa(12); guarda("cercami-trovati") }
        }
        tappa("Biglietti") {
            tocca("Biglietti"); pausa(1); guarda("biglietti")
            tocca("Conclusi"); pausa(1)
            if tocca("VM214") { pausa(1); guarda("biglietto"); chiudi() }
            guard tocca("Aggiungi una prenotazione") else { return }
            pausa(1); guarda("aggiungi")
            if tocca("Inquadra") { pausa(3); guarda("inquadra") }
        }
        tappa("Foto") {
            guard aggiungi(), tocca("Dagli screenshot") else { return }
            pausa(4); guarda("scegli-foto")
            scegliFoto(); pausa(8); guarda("foto-letta"); trascina(); pausa(1); guarda("foto-letta-giu")
        }
        tappa("File") {
            guard aggiungi(), tocca("PDF o file") else { return }
            pausa(4); guarda("scegli-file"); chiudiFinestra(); pausa(2); guarda("dopo-file")
            tocca("Incolla una mail"); pausa(2); guarda("incolla")
        }
        tappa("Impostazioni") {
            guard tocca("Impostazioni") else { return }
            pausa(1); guarda("impostazioni")
            if tocca("Manda una notifica di prova", scorri: 5) { pausa(1); guarda("notifica"); pausa(4) }
            if tocca("Salva una copia adesso", scorri: 5) { pausa(4); guarda("salva-copia"); chiudiFinestra(); pausa(2); guarda("dopo-copia") }
            if tocca("Privacy", scorri: 4) { pausa(1); guarda("privacy") }
        }
        tappa("Scrivici") {
            // Nel finto iPhone non c'è la posta: deve dirlo e copiare l'indirizzo.
            guard tocca("Impostazioni"), tocca("Scrivici", scorri: 8) else { return }
            guarda("scrivici")
        }
        tappa("Temi") {
            for tema in ["Minimal", "Nero"] {
                guard tocca("Impostazioni"), tocca(tema, scorri: 2) else { return }
                pausa(1); tocca("Fatto"); pausa(2); guarda("tema-\(tema)-oggi")
                tocca("Programma"); pausa(2); guarda("tema-\(tema)-programma"); tocca("Oggi")
            }
        }
        tappa("Sdraiato") { sdraiato() }
        tappa("Altre pagine") {
            // Appena aperta l'app, un avviso copre per qualche secondo i pulsanti più bassi.
            if tocca("💬 Frasi", attesa: 15) {
                pausa(1); guarda("frasi")
                trascina(CGVector(dx: 0.002, dy: 0.5), CGVector(dx: 0.8, dy: 0.5), lancia: true); pausa(2); guarda("dopo-indietro")
                if trova("Frasi da mostrare") != nil { guai.append("lo scorrimento dal bordo non torna indietro"); chiudi() }
            }
            if tocca("💱 Cambio") {
                pausa(4); guarda("cambio")
                if tocca("Quanto") { scrivi("25"); pausa(1); guarda("cambio-scritto"); viaLaTastiera("Scrivi quanto costa") }
                chiudi()
            }
            if tocca("🆘 Emergenze") { pausa(1); guarda("emergenze"); chiudi() }
            if tocca("Medaglie e posti visti") { pausa(1); guarda("medaglie") }
        }
        tappa("Spese") {
            guard tocca("💶 Spese", attesa: 15) else { return }
            pausa(1); guarda("spese")
            if tocca("Il tuo nome") { scrivi("Anna") }
            if tocca("Chi viaggia con te") { scrivi("Bruno"); pausa(1); guarda("spese-nomi") }
            guard tocca("Comincia", scorri: 2), tocca("Aggiungi una spesa") else { return }
            if tocca("Quanto (") { scrivi("24"); pausa(1); guarda("spesa-nuova"); viaLaTastiera("Nuova spesa") }
            if tocca("📅", scorri: 2) { pausa(1); guarda("spesa-giorno"); tocca("Annulla") }
            guard tocca("Salva") else { return }
            pausa(1); guarda("spese-segnate"); manda("Manda i conti")
        }
        tappa("Luogo ricevuto") {
            ricevi("luogo.viaggio"); guarda("luogo-ricevuto")
            if trova("Ti hanno mandato un luogo") == nil { guai.append("il luogo ricevuto non si apre") }
        }
        tappa("Guida") {
            guard tocca("Comincia") else { return }
            pausa(1); guarda("guida")
            // La pagina sotto ha un pulsante con lo stesso nome: qui quello davanti viene prima.
            guard tocca("Comincia", prima: true) else { return }
            pausa(1); guarda("guida-1")
            for i in 2...3 { if tocca("Avanti") { pausa(1); guarda("guida-\(i)") } }
        }
        tappa("Icona") {
            XCUIDevice.shared.press(.home); pausa(2); foto("schermata-iphone")
            casa.swipeLeft(); pausa(1); foto("schermata-iphone-2")
            app.activate(); pausa(2); guarda("ritorno")
        }
        // Per ultima: senza un account Apple dentro il finto iPhone deve comparire una spiegazione, non un errore.
        tappa("iCloud") {
            guard tocca("Impostazioni"), tocca("Attiva iCloud", scorri: 6) else { return }
            pausa(1); guarda("icloud"); pausa(7); guarda("icloud-dopo")
        }
        return fine()
    }

    private func sdraiato() {
        XCUIDevice.shared.orientation = .landscapeLeft; pausa(3); guarda("sdraiato-oggi")
        // Poco dopo l'apertura compare un avviso: con il telefono sdraiato deve stare in alto, lontano dai pulsanti.
        let via = Date()
        while trova("Sei qui") == nil && Date().timeIntervalSince(via) < 8 { pausa(0.4) }
        if let v = trova("Sei qui") {
            guarda("sdraiato-avviso")
            if schermo.height < 560 && v.centro.y > schermo.height * 0.4 { guai.append("con il telefono sdraiato l'avviso copre la pagina") }
        } else { annota("nessun avviso") }
        tocca("Programma"); pausa(2); guarda("sdraiato-programma")
        tocca("Esplora"); pausa(6); guarda("sdraiato-esplora")
        XCUIDevice.shared.orientation = .portrait; pausa(3); guarda("di-nuovo-dritto")
    }

    /// Le pagine per l'App Store: poche, con un viaggio inventato più ricco e l'orologio sulle 9:41, come nelle foto di Apple.
    private func vetrina() {
        ora = "09:41"
        tappa("Oggi") {
            piena(6); guarda("oggi")
            if tocca("💶 Spese") { pausa(2); guarda("spese") }
        }
        tappa("Programma") {
            tocca("Programma"); piena(3); guarda("programma")
            // Sugli schermi grandi la mappa è già accanto, e il pulsante non c'è.
            if voci().contains(where: { $0.testo == "Mappa" }), tocca("Mappa") { piena(8); guarda("mappa"); tocca("Elenco") }
            if tocca("Tutti i giorni") { piena(2); guarda("tutti-i-giorni") }
        }
        tappa("Trasporti") {
            guard tocca("Trasporti"), tocca("Scegli la destinazione"), tocca("Città, via, stazione") else { return }
            scrivi("tower"); piena(5); guarda("mezzi-dove")
            // Sull'iPhone la tastiera copre metà elenco: si prende il primo.
            guard tocca("Tower Bridge"), tocca("Cerca mezzi") else { return }
            piena(14); guarda("mezzi"); trascina(); pausa(2); guarda("mezzi-giu")
        }
        tappa("Cercami") {
            guard tocca("Cercami") else { return }
            // I locali non hanno la foto: così in questa immagine non c'è niente di altri autori da citare (nei viaggi inventati le foto sono tutte libere).
            pausa(2); scrivi("ramen"); pausa(1)
            if tocca("Cerca ") { piena(14); guarda("cercami") }
        }
        tappa("Esplora") { tocca("Esplora"); piena(14); guarda("esplora") }
        tappa("Biglietti") { tocca("Biglietti"); piena(6); guarda("biglietti") }
        tappa("Invita") { invita() }
        // Anche qui l'orologio resta sulle 9:41, perché sono foto per lo Store: si entra e si fotografa, senza cambiare niente.
        tappa("Viaggio in due") { viaggioInDue() }
        if schermo.width < 700 { tappa("Sdraiato") { sdraiato() } }
    }

    /// Poche foto da rifare, con una sola apertura dell'app: serve quando i minuti gratis sono quasi finiti.
    private func ritocco() {
        ora = "09:41"
        tappa("Ritocco") {
            piena(6); guarda("oggi")
            tocca("Programma"); piena(3); guarda("programma")
            if tocca("Trasporti"), tocca("Scegli la destinazione"), tocca("Città, via, stazione") {
                scrivi("tower"); pausa(4)
                if tocca("Tower Bridge"), tocca("Cerca mezzi") { piena(12); guarda("mezzi") }
            }
            tocca("Programma"); pausa(1)
            if tocca("Tutti i giorni") { piena(2); guarda("tutti-i-giorni"); tocca("Chiudi") }
            invita()
        }
    }

    private func invita() {
        tocca("Programma"); pausa(1)
        if (ProcessInfo.processInfo.environment["GIRO_STANZA"] ?? "").isEmpty { annota("nessuno spazio online per i viaggi condivisi: l'invito non si prova"); return }
        guard tocca("Tutti i giorni"), tocca("Invita chi viene con te", scorri: 2) else { return }
        pausa(1); guarda("invita")
        guard tocca("Crea l'invito") else { return }
        guard aspetta(["Aspetto chi hai invitato"], 45) else { guai.append("l'invito non si crea"); guarda("invito-non-creato"); return }
        pausa(2); guarda("invito")
        if !voci().contains(where: { $0.testo == "Codice dell'invito" }) { guai.append("il codice dell'invito non si vede") }
        if vetrinaOra != "ritocco", tocca("Manda l'invito") { pausa(3); guarda("invito-manda"); chiudiFinestra(); pausa(1) }
        // Il viaggio della prova non deve restare nello spazio comune: si smette subito, e gli si lascia il tempo di toglierlo.
        guard tocca("Smetti di condividere", scorri: 4), tocca("Smetti") else { return }
        if !aspetta(["Crea l'invito"], 20) { guai.append("non si smette di condividere") }
        pausa(5); guarda("invito-chiuso")
    }

    /// L'invito lo prepara poco prima un Android vero, con un viaggio inventato (strumenti/invito): qui si entra e, se l'ora è quella vera, si aggiunge una spesa che là deve arrivare.
    private func viaggioInDue() {
        guard FileManager.default.fileExists(atPath: cartella + "/invito.viaggio") else { annota("nessun invito da provare"); return }
        ricevi("invito.viaggio", attesa: "Ti hanno invitato")
        guard aspetta(["C'è già il telefono", "Ci sono già"], 45) else { guai.append("l'invito dell'Android non si apre"); guarda("invito-ricevuto-no"); return }
        guarda("invito-ricevuto")
        guard tocca("Entra nel viaggio") else { return }
        guard aspetta(["Siete collegati"], 45) else { guai.append("non si entra nel viaggio dell'Android"); guarda("in-due-no"); return }
        guarda("in-due"); pausa(5); guarda("in-due-giorni")
        guard tocca("Chiudi"), tocca("💶 Spese", attesa: 15) else { return }
        pausa(1); guarda("in-due-spese")
        if ora != nil { return }
        guard tocca("Aggiungi una spesa"), tocca("Quanto (") else { return }
        scrivi(schermo.width > 700 ? "52" : "37"); pausa(1); viaLaTastiera("Nuova spesa")
        guard tocca("Salva") else { return }
        // Le modifiche partono da sole quando ci si ferma qualche secondo.
        pausa(1); guarda("in-due-spesa-nuova"); pausa(18)
    }

    private func aggiungi() -> Bool { tocca("Biglietti") && tocca("Aggiungi una prenotazione") }

    /// Il foglio con cui iPhone manda qualcosa alle altre app. Su iPad è una finestrella: se non sa da dove spuntare, l'app si chiude.
    private func manda(_ pulsante: String, poi: String? = nil) {
        guard tocca(pulsante, scorri: 5) else { return }
        if let poi { guarda("manda"); guard tocca(poi) else { return } }
        pausa(3); guarda("condividi"); chiudiFinestra(); pausa(1); guarda("dopo-condividi")
    }

    /// Un file aperto con l'app, come quando lo si tocca in una chat.
    private func ricevi(_ nome: String, attesa: String = "Ti hanno mandato") {
        guard #available(iOS 16.4, *) else { return }
        let file = URL(fileURLWithPath: cartella + "/" + nome)
        XCUIDevice.shared.system.open(file)
        if !aspetta([attesa], 15) { annota("il telefono non lo passa all'app: glielo do io"); app.open(file); pausa(4) }
        pausa(2)
    }

    /// Un tocco fuori dalle caselle, su [testo]: la tastiera dei numeri deve sparire.
    private func viaLaTastiera(_ testo: String) {
        guard tocca(testo) else { return }
        if voci().contains(where: { $0.tipo == .key }) { annota("la tastiera resta aperta"); guai.append("la tastiera non si chiude in \(tappaOra)"); guarda("tastiera-aperta") }
    }

    private func fine() -> [String] {
        annota("FINE: \(numero) foto, \(guai.count) guai")
        try? guai.joined(separator: "\n").write(toFile: cartella + "/guai.txt", atomically: false, encoding: .utf8)
        return guai
    }

    // MARK: - Gli attrezzi

    /// Ogni tappa riparte dall'app appena aperta: se una va storta le altre non ne risentono.
    private func tappa(_ nome: String, _ lavoro: () -> Void) {
        guard Date() < limite else { annota("SALTATA per il tempo: \(nome)"); guai.append("saltata: \(nome)"); return }
        tappaOra = nome; muta = false; annota("--- \(nome)")
        app.launchEnvironment["VIAGGIO_ORA"] = ora
        let via = Date(); app.launch()
        // La prima apertura in assoluto può durare mezzo minuto anche su un Mac normale. Se invece l'app si è chiusa, non si aspetta.
        while trova("Oggi") == nil && app.state != .notRunning && Date().timeIntervalSince(via) < 60 { pausa(0.3); permessi() }
        let durata = Date().timeIntervalSince(via)
        passo = min(2, max(1, durata / 6))
        annota(String(format: "aperta in %.1f s", durata))
        lavoro(); viva()
    }

    private func viva() {
        if app.state == .runningForeground { return }
        // Se è solo in secondo piano è uscita apposta, per esempio verso un'altra app.
        if app.state == .runningBackground || app.state == .runningBackgroundSuspended { annota("in secondo piano"); foto("altra-app"); return }
        annota("CHIUSA durante \(tappaOra)"); guai.append("l'app si è chiusa durante \(tappaOra)"); foto("chiusa")
    }

    private func annota(_ riga: String) {
        appunti.append(String(format: "%7.1f  ", Date().timeIntervalSince(inizio)) + riga)
        try? appunti.joined(separator: "\n").write(toFile: cartella + "/giro.txt", atomically: false, encoding: .utf8)
    }

    private func pausa(_ secondi: TimeInterval) { Thread.sleep(forTimeInterval: secondi) }

    /// Per le foto dello Store: il tempo solito, un po' di più se il Mac è lento, e poi finché la pagina non ha smesso di cercare.
    private func piena(_ secondi: TimeInterval) {
        pausa(secondi * passo)
        let scadenza = Date().addingTimeInterval(45)
        var tardi = false
        while voci().contains(where: { $0.testo.contains("Cerco ") || $0.testo.contains("Calcolo i tragitti") }) && Date() < scadenza { tardi = true; pausa(1) }
        if tardi { annota("la pagina ci ha messo più del solito"); pausa(5) }
    }

    private func foto(_ nome: String) {
        numero += 1
        let file = String(format: "%02d-", numero) + nome + ".jpg"
        let intera = XCUIScreen.main.screenshot().image
        let formato = UIGraphicsImageRendererFormat(); formato.scale = intera.scale; formato.opaque = true
        let dati = UIGraphicsImageRenderer(size: intera.size, format: formato).jpegData(withCompressionQuality: 0.85) { _ in intera.draw(in: CGRect(origin: .zero, size: intera.size)) }
        do { try dati.write(to: URL(fileURLWithPath: cartella + "/foto/" + file)) } catch { annota("foto non salvata: \(error.localizedDescription)") }
        annota("foto \(file)")
    }

    /// Una foto e l'elenco di ciò che si legge nella pagina, con la posizione di ogni scritta.
    private func guarda(_ nome: String) {
        foto(nome)
        testi.append("== \(numero) \(nome)")
        for v in voci() { testi.append(String(format: "  %4.0f,%4.0f %4.0fx%-4.0f ", v.dove.minX, v.dove.minY, v.dove.width, v.dove.height) + "[\(v.tipo.rawValue)] " + v.testo) }
        try? testi.joined(separator: "\n").write(toFile: cartella + "/testi.txt", atomically: false, encoding: .utf8)
    }

    private func voci() -> [Voce] {
        let radice: any XCUIElementSnapshot
        do { radice = try app.snapshot() } catch {
            if !muta { muta = true; annota("non leggo le scritte: \(error.localizedDescription)") }
            return []
        }
        schermo = radice.frame
        var tutte: [Voce] = []
        raccogli(radice, in: &tutte)
        return tutte
    }

    private func raccogli(_ s: any XCUIElementSnapshot, in tutte: inout [Voce]) {
        let nome = s.label.isEmpty ? s.identifier : s.label
        if !nome.isEmpty && s.elementType != .application { tutte.append(Voce(testo: nome.replacingOccurrences(of: "\n", with: " | "), dove: s.frame, tipo: s.elementType)) }
        for figlio in s.children { raccogli(figlio, in: &tutte) }
    }

    /// La scritta uguale, poi quella che comincia così, poi la più corta che la contiene. Tra più uguali vale l'ultima, che di solito è quella davanti; con [prima] la prima.
    private func trova(_ testo: String, bottone: Bool = false, prima: Bool = false) -> Voce? {
        let visibili = voci().filter { v in v.dove.width > 1 && v.dove.height > 1 && schermo.contains(v.centro) && (!bottone || v.tipo == .button) }
        if prima, let v = visibili.first(where: { $0.testo == testo }) { return v }
        if let v = visibili.last(where: { $0.testo == testo }) { return v }
        if let v = visibili.last(where: { $0.testo.hasPrefix(testo) }) { return v }
        return visibili.filter { $0.testo.range(of: testo, options: .caseInsensitive) != nil }.min { $0.testo.count < $1.testo.count }
    }

    /// Cerca la scritta e la tocca. Se non c'è ancora aspetta [attesa] secondi, contati da quando ha finito di scorrere; se c'è già non si perde tempo.
    @discardableResult
    private func tocca(_ testo: String, attesa: TimeInterval = 15, scorri: Int = 0, prima: Bool = false) -> Bool {
        var scadenza = Date().addingTimeInterval(attesa)
        var giri = 0
        while true {
            if let v = trova(testo, prima: prima) {
                // In fondo alla pagina può esserci sopra il pulsante per chiudere: si porta più su.
                if giri < scorri && v.centro.y > schermo.height * 0.78 { giri += 1; trascina(CGVector(dx: 0.5, dy: 0.6), CGVector(dx: 0.5, dy: 0.42)); pausa(0.6); continue }
                premi(v.centro); annota("tocco «\(testo)»"); pausa(1); permessi(); return true
            }
            if giri < scorri { giri += 1; trascina(); pausa(0.6); scadenza = Date().addingTimeInterval(attesa) } else if Date() < scadenza && app.state != .notRunning { pausa(0.5); permessi() } else { break }
        }
        annota("MANCA «\(testo)»"); guai.append("manca «\(testo)» in \(tappaOra)"); guarda("manca"); return false
    }

    /// Vero appena nella pagina compare una di queste scritte.
    private func aspetta(_ scritte: [String], _ secondi: TimeInterval) -> Bool {
        let scadenza = Date().addingTimeInterval(secondi)
        repeat {
            for s in scritte where trova(s) != nil { return true }
            pausa(0.5); permessi()
        } while Date() < scadenza && app.state != .notRunning
        annota("NON COMPARE " + scritte.joined(separator: " / ")); return false
    }

    private func premi(_ p: CGPoint) { app.coordinate(withNormalizedOffset: .zero).withOffset(CGVector(dx: p.x, dy: p.y)).tap() }

    /// Alla fine il dito resta fermo un istante, così la pagina non continua a scorrere e il tocco dopo va a segno. Con [lancia] si stacca subito: serve per tornare indietro dal bordo e per chiudere le finestre.
    private func trascina(_ da: CGVector = CGVector(dx: 0.5, dy: 0.72), _ a: CGVector = CGVector(dx: 0.5, dy: 0.34), lancia: Bool = false) {
        let via = app.coordinate(withNormalizedOffset: da), arrivo = app.coordinate(withNormalizedOffset: a)
        if lancia { via.press(forDuration: 0.05, thenDragTo: arrivo) } else { via.press(forDuration: 0.05, thenDragTo: arrivo, withVelocity: .default, thenHoldForDuration: 0.3) }
    }

    /// Scrive con la tastiera di iPhone, un tasto alla volta. La prima volta iPhone ci mette sopra un suggerimento da chiudere.
    private func scrivi(_ parola: String) {
        let scadenza = Date().addingTimeInterval(15)
        var tasti: [Voce] = []
        while tasti.isEmpty && Date() < scadenza {
            let tutte = voci()
            if let v = tutte.last(where: { $0.tipo == .button && ["Continue", "Continua"].contains($0.testo) }) { annota("chiudo il suggerimento della tastiera"); premi(v.centro); pausa(1); continue }
            tasti = tutte.filter { $0.tipo == .key }
            if tasti.isEmpty { pausa(0.5) }
        }
        guard !tasti.isEmpty else { annota("MANCA la tastiera"); guai.append("la tastiera non è comparsa in \(tappaOra)"); return }
        for lettera in parola {
            if let t = tasti.last(where: { $0.testo.caseInsensitiveCompare(String(lettera)) == .orderedSame }) { premi(t.centro); pausa(0.2) } else { annota("MANCA il tasto \(lettera)") }
        }
    }

    /// Le domande di iPhone (posizione, avvisi, fotocamera): si fotografano e si risponde di sì.
    private func permessi() {
        let domanda = casa.alerts.firstMatch
        guard domanda.exists else { return }
        foto("domanda-di-iphone")
        for risposta in ["Consenti mentre usi l’app", "Consenti quando l’app è in uso", "Consenti", "Allow While Using App", "Allow", "OK"] {
            let b = domanda.buttons[risposta]
            if b.exists { annota("rispondo «\(risposta)»"); b.tap(); pausa(1); return }
        }
        let tutti = domanda.buttons
        if tutti.count > 0 { tutti.element(boundBy: tutti.count - 1).tap(); pausa(1) }
    }

    /// Esce da una pagina dell'app.
    private func chiudi() {
        for nome in ["Chiudi", "Fatto", "Annulla", "Esci"] { if let v = trova(nome) { premi(v.centro); pausa(1); return } }
        trascina(CGVector(dx: 0.002, dy: 0.5), CGVector(dx: 0.8, dy: 0.5), lancia: true); pausa(1)
    }

    /// Chiude una finestra di iPhone: file, foto, condivisione.
    private func chiudiFinestra() {
        for nome in ["Annulla", "Cancel", "Chiudi", "Close"] { if let v = trova(nome, bottone: true) { premi(v.centro); annota("chiudo con «\(nome)»"); pausa(1); return } }
        annota("chiudo trascinando giù"); trascina(CGVector(dx: 0.5, dy: 0.12), CGVector(dx: 0.5, dy: 0.95), lancia: true); pausa(1)
    }

    /// Risponde alla pagina del calendario, che è di un altro programma, e guarda se si torna a quella del volo.
    /// Su un Mac lento un tocco può arrivare prima della pagina, o prima della domanda: allora si rifà da capo, al massimo tre volte. Nella pagina del volo, in quei punti, non c'è niente da toccare.
    private func chiudiCalendario(con tasto: String) -> Bool {
        let via = Date()
        var bordo = CGPoint.zero
        var punto: CGPoint?
        for giro in 1...3 {
            let bordoOra = bordoDelCalendario()
            if let v = voci().last(where: { $0.tipo == .button && $0.testo == tasto && $0.dove.minY < schermo.height * 0.3 }) {
                bordo = bordoOra
                punto = CGPoint(x: v.centro.x + bordo.x, y: v.centro.y + bordo.y)
            } else if schermo.width > 700 {
                // Sull'iPad sta in una finestra al centro e non dà nessuna scritta: si tocca dove sono i due pulsanti.
                punto = CGPoint(x: schermo.midX + (tasto == "Fine" ? 155 : -155), y: schermo.midY - 312)
            }
            guard let p = punto else { annota("non vedo ancora «\(tasto)» nel calendario"); pausa(4); continue }
            premi(p); annota(String(format: "tocco nel calendario a %.0f,%.0f: ", p.x, p.y) + tasto)
            for attimo in 1...9 {
                pausa(1)
                if trova("Aggiungi al calendario") != nil { annota(String(format: "di nuovo sul volo in %.1f s", Date().timeIntervalSince(via))); return true }
                // Chi rinuncia deve confermare: ci si prova subito, e poi ogni tre secondi.
                if tasto == "Fine" || attimo % 3 != 1 { continue }
                if giro == 1 && attimo == 1 { guarda("calendario-conferma") }
                // Mentre lo chiede, iPhone può non dare più l'elenco delle scritte: allora si tocca dove compare il pulsante.
                if let c = trova("Non salvare", bottone: true) {
                    premi(CGPoint(x: c.centro.x + bordo.x, y: c.centro.y + bordo.y)); annota("confermo con «\(c.testo)»")
                } else { premi(CGPoint(x: p.x + 85, y: p.y + 97)); annota("confermo dove compare il pulsante") }
            }
        }
        return false
    }

    /// Quella pagina conta le posizioni dal proprio bordo, non da quello dello schermo: il bordo è il primo strato che contiene qualcosa che sta più in alto di lui.
    private func bordoDelCalendario() -> CGPoint {
        guard let radice = try? app.snapshot(), let livelli = strati(fino: "Tutto il giorno", in: radice) else { return .zero }
        annota("strati: " + livelli.map { String(format: "%.0f,%.0f %.0fx%.0f", $0.minX, $0.minY, $0.width, $0.height) }.joined(separator: " > "))
        for (fuori, dentro) in zip(livelli, livelli.dropFirst()) where dentro.minY < fuori.minY - 1 && schermo.contains(fuori.origin) { return fuori.origin }
        return .zero
    }

    private func strati(fino testo: String, in s: any XCUIElementSnapshot) -> [CGRect]? {
        if s.label == testo { return [s.frame] }
        for figlio in s.children { if let sotto = strati(fino: testo, in: figlio) { return [s.frame] + sotto } }
        return nil
    }

    /// Sceglie la prima foto del rullino, dove lo script ha messo un biglietto inventato.
    private func scegliFoto() {
        let prima = voci().first { v in
            guard v.tipo == .image || v.tipo == .cell else { return false }
            guard v.dove.width > 50, v.dove.height > 50, v.dove.minY > schermo.height * 0.15 else { return false }
            return schermo.contains(v.centro)
        }
        if let v = prima { annota("scelgo «\(v.testo)»"); premi(v.centro) } else { annota("scelgo la prima casella"); premi(CGPoint(x: schermo.width * 0.17, y: schermo.height * 0.4)) }
        pausa(1.5); foto("foto-scelta")
        for nome in ["Aggiungi", "Add", "Fine", "Done"] { if let v = voci().first(where: { $0.tipo == .button && $0.testo == nome && $0.dove.minY < schermo.height * 0.3 }) { premi(v.centro); annota("confermo con «\(nome)»"); return } }
        annota("MANCA la conferma della foto"); guai.append("non trovo la conferma della foto"); chiudiFinestra()
    }
}
