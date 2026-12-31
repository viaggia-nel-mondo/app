package it.viaggio.giappone.core

import java.net.URLEncoder
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/** Il personaggio che organizza il viaggio facendo una domanda alla volta. Qui c'è cosa chiede e cosa dice, non come si disegna. */
object Pilot {
    const val KEY = "pilot"

    /** Chi parla: Capitan Nuvola sull'aereo o Sbuffo sul treno. */
    enum class Who(val label: String) { NUVOLA("Capitan Nuvola"), SBUFFO("Sbuffo") }
    enum class Ask { META, DATE, CHI, MEZZO, LETTO, GUSTI }
    enum class Ride(val label: String, val emoji: String, val who: Who) { AEREO("In aereo", "✈️", Who.NUVOLA), TRENO("In treno", "🚄", Who.SBUFFO), ALTRO("In auto o in altro modo", "🚗", Who.SBUFFO) }

    /** Quello che non sta già nel viaggio: il mezzo, le domande rimandate, i gusti finché mancano le date e se il promemoria è stato nascosto. */
    data class Memo(val ride: Ride? = null, val later: Set<Ask> = emptySet(), val taste: Taste = Taste(), val quiet: Boolean = false) {
        /** C'è una risposta vera, non solo domande rimandate. */
        val told get() = ride != null || taste != Taste()
        fun text(): String? = if (this == Memo()) null else JSONObject().putOpt("m", ride?.name).put("d", JSONArray(later.sorted().map { it.name })).put("g", taste.text()).put("z", quiet).toString()
        companion object {
            fun of(s: String?): Memo = try {
                s?.let { JSONObject(it) }?.let { o -> val l = o.optJSONArray("d"); Memo(Ride.entries.firstOrNull { it.name == o.optString("m") }, Ask.entries.filter { a -> l != null && (0 until l.length()).any { l.optString(it) == a.name } }.toSet(), Taste.of(o.str("g")), o.optBoolean("z")) }
            } catch (_: JSONException) { null } ?: Memo()
        }
    }

    /** Il viaggio visto dal pilota. */
    class Facts(val box: Box, val trip: Trip?, val beds: List<Lodging>, val tickets: List<Ticket>, val memo: Memo) {
        val taste get() = trip?.taste ?: memo.taste
        /** I biglietti che portano a destinazione, non quelli degli spostamenti durante il viaggio. */
        val rides get() = tickets.filter { it.kind == TicketKind.VOLO && (it.way == Way.ANDATA || trip == null && it.way != Way.RITORNO) || it.kind == TicketKind.TRENO && (trip == null || it.date == null || it.date <= trip.start) }
        /** Senza le date del viaggio, il giorno in cui si arriva secondo il volo di andata. */
        val lands get() = if (trip != null) null else tickets.filter { it.kind == TicketKind.VOLO && it.way == Way.ANDATA }.mapNotNull { it.arrDate ?: it.date }.maxOrNull()
        /** Le notti senza un alloggio. */
        val nights get() = trip?.missing(beds).orEmpty()
        fun knows(a: Ask) = when (a) {
            Ask.META -> box.dest.isNotBlank() || box.town != null || beds.isNotEmpty()
            Ask.DATE -> trip != null
            Ask.CHI -> taste.party != null
            Ask.MEZZO -> rides.isNotEmpty() || memo.ride == Ride.ALTRO
            Ask.LETTO -> beds.isNotEmpty() && nights.isEmpty()
            Ask.GUSTI -> taste.likes.isNotEmpty() || taste.niche
        }
        /** C'è già qualche risposta: il pilota riprende da lì. */
        val started get() = Ask.entries.any(::knows) || memo.ride != null
        val missing get() = Ask.entries.filterNot(::knows)
    }

    /** La prossima domanda dopo [after]; nullo quando il pilota ha finito. */
    fun next(f: Facts, after: Ask? = null): Ask? = Ask.entries.filter { after == null || it > after }.firstOrNull { !f.knows(it) && it !in f.memo.later }
        ?: if (after == null) null else Ask.entries.firstOrNull { it != after && !f.knows(it) && it !in f.memo.later }

    // --- Quello che dice
    private val hello = mapOf(
        Who.NUVOLA to listOf(
            "Qui Capitan Nuvola! Motori accesi e finestrini puliti. Manca solo una cosa: dove si va?",
            "Ho il pieno, ho il cappello, ho perfino le noccioline. Mi manca la destinazione!",
            "Continuo a girare in tondo sopra casa tua… Organizziamo il prossimo viaggio?",
            "Allacciate le cinture! Ah no, un attimo: prima serve una meta.",
            "Dall'alto ho visto un sacco di posti belli. Ti porto in uno?",
            "Torre di controllo a passeggeri: la pista è libera. Dove vuoi andare?",
        ),
        Who.SBUFFO to listOf(
            "Ciuf ciuf! Qui Sbuffo. La prossima fermata la scegli tu: dove si va?",
            "In carrozza! Il binario c'è, il treno anche. Manca la destinazione.",
            "Ho la caldaia piena di idee. E di vapore. Dove ti porto?",
            "Un treno fermo mette tristezza… Organizziamo il prossimo viaggio?",
            "Biglietti, prego! Ah, non sai ancora dove andare? Ci penso io.",
            "Ho lucidato tutti i vagoni. Mancano solo i passeggeri: partiamo?",
        ),
    )
    /** Un saluto diverso a ogni apertura. */
    fun greeting(who: Who, n: Int): String = hello.getValue(who).let { it[Math.floorMod(n, it.size)] }
    fun resume(f: Facts, title: String): String = f.missing.let { l -> (if (l.size > 3) "Avevamo appena iniziato \"$title\". " else "Eravamo a buon punto con \"$title\". ") + (if (l.isEmpty()) "C'è tutto" else (if (l.size == 1 && l[0] != Ask.DATE && l[0] != Ask.GUSTI) "Manca ancora " else "Mancano ancora ") + words(l)) + ": finiamo?" }
    private fun words(l: List<Ask>): String = l.map { when (it) { Ask.META -> "la meta"; Ask.DATE -> "le date"; Ask.CHI -> "chi parte"; Ask.MEZZO -> "il viaggio di andata"; Ask.LETTO -> "dove dormire"; Ask.GUSTI -> "i vostri gusti" } }.let { if (it.size < 2) it.joinToString() else it.dropLast(1).joinToString(", ") + " e " + it.last() }

    private val month = DateTimeFormatter.ofPattern("d MMMM", Locale.ITALIAN)
    /** "dal 7", "dall'8": davanti a 8 e 11 l'articolo cambia. */
    private fun day(d: LocalDate, plain: String, short: String, f: DateTimeFormatter = month) = (if (d.dayOfMonth == 8 || d.dayOfMonth == 11) short else "$plain ") + d.format(f).let { if (d.dayOfMonth == 1) "1°" + it.drop(1) else it }
    private fun span(t: Trip) = day(t.start, "dal", "dall'", if (t.start.month == t.end.month && t.start.year == t.end.year) DateTimeFormatter.ofPattern("d") else month) + " " + day(t.end, "al", "all'")

    /** Che cosa ha capito dalle prenotazioni appena lette. */
    fun heard(f: Facts, title: String): String {
        fun some(n: Int, one: String, more: String) = if (n == 0) null else if (n == 1) one else more
        val l = listOfNotNull(some(f.tickets.count { it.kind == TicketKind.VOLO }, "volo", "voli"), some(f.tickets.count { it.kind == TicketKind.TRENO }, "treno", "treni"), some(f.beds.size, "hotel", "${f.beds.size} alloggi"))
        return "Letto! $title" + (f.trip?.let { ", ${span(it)}" } ?: "") + (if (l.isEmpty()) "" else ", con " + if (l.size < 2) l[0] else l.dropLast(1).joinToString(", ") + " e " + l.last()) + "."
    }

    /** [plain]: solo la domanda, quando prima ha già detto altro. */
    fun question(a: Ask, f: Facts, who: Who, plain: Boolean = false): String = when (a) {
        Ask.META -> if (who == Who.NUVOLA) "Dove si va? Scrivi una città o un paese, oppure fatti sorprendere." else "Qual è la prossima fermata? Una città, un paese, o decido io."
        Ask.DATE -> f.trip?.let { if (plain) "Va bene così?" else span(it).replaceFirstChar { c -> c.uppercase() } + ". Va bene così?" } ?: f.lands?.let { "Si arriva ${day(it, "il", "l'")}: quanto restate?" } ?: ((if (plain) "" else f.box.town?.name?.let { "$it, bella idea! " } ?: f.box.dest.takeIf { it.isNotBlank() }?.let { "${Land.name(it)}, bella idea! " }.orEmpty()) + "Quando si parte?")
        Ask.CHI -> (f.trip?.takeIf { !plain }?.let { (if (it.days == 1) "1 giorno" else "${it.days} giorni") + ", segnato. " }.orEmpty()) + "Quanti siete a bordo?"
        Ask.MEZZO -> if (f.rides.isNotEmpty()) "Il biglietto c'è: un pensiero in meno." else when (f.memo.ride) { null -> "E come ci arriviamo?"; Ride.AEREO -> "Si vola! Hai già prenotato?"; Ride.TRENO -> "In carrozza! Hai già i biglietti?"; Ride.ALTRO -> "Va bene, al volante ci pensi tu." }
        Ask.LETTO -> if (f.beds.isEmpty()) "Hai già prenotato dove dormire?" else if (f.trip == null) "Segnato! Ne hai altri?" else if (f.nights.isEmpty()) "Un letto per ogni notte: così si viaggia bene!" else "Per qualche notte manca ancora un letto. Lo sai già?"
        Ask.GUSTI -> "Ultima domanda: che cosa vi piace vedere?"
    }
    fun done(f: Facts, who: Who): String = if (f.missing.isEmpty()) (if (who == Who.NUVOLA) "Rotta tracciata! Vuoi che prepari le giornate?" else "Tutti a bordo! Vuoi che prepari le giornate?")
        else if (f.trip == null) "Per ora ho segnato questo. Appena sai le date, torna qui e finiamo." else "Ci siamo quasi. Il resto lo aggiungi quando vuoi."

    /** Il volo o gli hotel si cercano sul sito di Google: qui si prepara solo l'indirizzo della pagina. */
    fun flights(to: String, t: Trip?): String = "https://www.google.com/travel/flights?hl=it&q=" + enc("Voli per $to" + (t?.let { " dal ${it.start} al ${it.end}" } ?: ""))
    fun trains(to: String): String = "https://www.google.com/search?hl=it&q=" + enc("treni per $to orari e biglietti")
    fun hotels(to: String): String = "https://www.google.com/travel/search?hl=it&q=" + enc("hotel a $to")
    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")

    /** Una meta per chi non sa dove andare, con una ragione vera in una riga. */
    class Idea(val city: City, val cc: String, val why: String)
    private fun idea(name: String, lat: Double, lon: Double, cc: String, why: String) = Idea(City(name, LatLon(lat, lon)), cc, why)
    val ideas = listOf(
        idea("Lisbona", 38.7139, -9.1394, "PT", "Tram gialli, azulejos e tramonti sul Tago."),
        idea("Porto", 41.1455, -8.6108, "PT", "Cantine lungo il fiume e un ponte di ferro a due piani."),
        idea("Siviglia", 37.3886, -5.9953, "ES", "Patii fioriti, l'Alcázar e tapas fino a tardi."),
        idea("Edimburgo", 55.9533, -3.1883, "GB", "Un castello sulla roccia di un antico vulcano, in piena città."),
        idea("Copenaghen", 55.6761, 12.5683, "DK", "Case colorate sul canale e biciclette ovunque."),
        idea("Reykjavík", 64.1466, -21.9426, "IS", "Piscine di acqua calda e, d'inverno, l'aurora boreale."),
        idea("Vienna", 48.2084, 16.3731, "AT", "Caffè eleganti, valzer e torta al cioccolato."),
        idea("Praga", 50.0875, 14.4213, "CZ", "Un orologio del 1410 che segna ancora l'ora."),
        idea("Cracovia", 50.0617, 19.9373, "PL", "Una piazza medievale enorme e i pierogi da provare."),
        idea("Lubiana", 46.0511, 14.5061, "SI", "Un ponte con i draghi e un centro da girare a piedi."),
        idea("Lucerna", 47.0517, 8.3075, "CH", "Un ponte coperto di legno, il lago e le Alpi dietro."),
        idea("Atene", 37.9755, 23.7348, "GR", "L'Acropoli che spunta in fondo alle strade."),
        idea("Istanbul", 41.0086, 28.9802, "TR", "Una città su due continenti, e in mezzo si va in traghetto."),
        idea("Marrakech", 31.6258, -7.9891, "MA", "Vicoli color ocra, spezie e tè alla menta."),
        idea("Palermo", 38.1157, 13.3613, "IT", "Mosaici d'oro, mercati e arancine."),
        idea("Matera", 40.6664, 16.6106, "IT", "Case scavate nella roccia, una sopra l'altra."),
        idea("Kyoto", 34.9858, 135.7588, "JP", "Migliaia di portali rossi che salgono sulla collina."),
        idea("Seul", 37.5663, 126.9779, "KR", "Palazzi reali di giorno e mercati di notte."),
        idea("Bangkok", 13.7563, 100.5018, "TH", "Templi dorati, barche sul fiume e cucina di strada."),
        idea("Hanoi", 21.0285, 105.8542, "VN", "Un lago in mezzo al traffico e zuppa a colazione."),
        idea("Singapore", 1.2897, 103.8501, "SG", "Alberi d'acciaio alti come palazzi che si accendono la sera."),
        idea("New York", 40.7580, -73.9855, "US", "Il ponte di Brooklyn a piedi, al tramonto."),
        idea("Città del Messico", 19.4326, -99.1332, "MX", "Murales, musei e tacos a ogni angolo."),
        idea("Buenos Aires", -34.6037, -58.3816, "AR", "Tango e una libreria dentro un vecchio teatro."),
        idea("Città del Capo", -33.9249, 18.4241, "ZA", "Una montagna piatta sopra la città e i pinguini poco lontano."),
        idea("Sydney", -33.8688, 151.2093, "AU", "In spiaggia ci si va in traghetto."),
    )
    /** Le città che l'app conosce già: si trovano anche senza internet. */
    private val towns by lazy { (Curated.world + Curated.italy + Curated.cities).map { City(it.first, it.second) }.let { l -> l + ideas.map { it.city }.filter { i -> l.none { it.name == i.name } } }.distinctBy { it.name } }
    /** La città a cui portano le prenotazioni: quella del primo alloggio, altrimenti quella in cui atterra il volo di andata. Nullo se non è sicura. */
    fun town(beds: List<Lodging>, tickets: List<Ticket>): City? {
        val bed = beds.filter { it.dated }.minByOrNull { it.checkIn!! } ?: beds.firstOrNull()
        if (bed != null) return Towns.of(bed.pos)?.let { n -> towns.firstOrNull { it.name == n } ?: City(n, LatLon(Math.round(bed.pos.lat * 100) / 100.0, Math.round(bed.pos.lon * 100) / 100.0)) }
        val end = tickets.filter { it.kind == TicketKind.VOLO && it.way == Way.ANDATA }.maxByOrNull { it.arrDate ?: it.date ?: LocalDate.MIN }?.end ?: return null
        return towns.firstOrNull { it.name == end.city && Geo.km(it.pos, end.pos) < 120 }
    }
    fun known(q: String): List<City> = towns.filter { c -> c.name.split(' ', ',', '(').any { it.startsWith(q, true) } || c.name.startsWith(q, true) }.sortedBy { !it.name.startsWith(q, true) }.take(4)
    /** Le città note di un paese, per dire da dove si comincia. */
    fun cities(cc: String): List<City> = (if (cc == "JP") Curated.cities.take(6) else (Curated.world + Curated.italy).filter { Land.of(it.second).code == cc }).map { City(it.first, it.second) }.let { l -> l + ideas.filter { i -> i.cc == cc && l.none { it.name == i.city.name } }.map { it.city } }

    /** Le cose da sistemare prima di partire, per il promemoria in Oggi. Dopo la partenza non serve più. */
    class Todo(val emoji: String, val text: String, val ask: Ask?)
    fun todo(f: Facts, today: LocalDate, empty: Int): List<Todo> {
        val t = f.trip ?: return emptyList(); if (today >= t.start || f.memo.quiet) return emptyList()
        val n = f.nights.sumOf { java.time.temporal.ChronoUnit.DAYS.between(it.first, it.second).toInt() }; val open = f.beds.count { !it.booked }
        return listOfNotNull(
            // Con il solo ritorno salvato si dice quale manca: "il volo" e basta sembrerebbe un errore.
            if (f.knows(Ask.MEZZO)) null else Todo(f.memo.ride?.emoji ?: "✈️", (if (f.memo.ride == Ride.TRENO) "Il treno" else if (f.tickets.any { it.kind == TicketKind.VOLO && it.way == Way.RITORNO }) "Il volo di andata" else "Il volo") + ": non c'è ancora il biglietto", Ask.MEZZO),
            if (n > 0) Todo("🏨", if (n == 1) "1 notte senza alloggio" else "$n notti senza alloggio", Ask.LETTO) else if (open > 0) Todo("🏨", if (open == 1) "1 alloggio da prenotare" else "$open alloggi da prenotare", Ask.LETTO) else null,
            if (empty > 0) Todo("✨", if (empty == t.days) "L'itinerario è ancora vuoto" else if (empty == 1) "1 giorno senza programma" else "$empty giorni senza programma", null) else null,
        )
    }
}