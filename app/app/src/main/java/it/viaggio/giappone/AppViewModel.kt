package it.viaggio.giappone

import android.Manifest
import android.app.Application
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.core.location.LocationManagerCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import it.viaggio.giappone.core.*
import it.viaggio.giappone.guide.SecretStore
import it.viaggio.giappone.net.*
import it.viaggio.giappone.ui.eraseImages
import java.io.File
import java.io.IOException
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZonedDateTime
import java.time.temporal.ChronoUnit
import kotlin.coroutines.resume
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

data class Spot(val name: String, val pos: LatLon, val gps: Boolean = false) {
    val mine get() = name == HERE
    /** Come si chiama se lo si sceglie per dormire: "La mia posizione" domani vorrebbe dire un altro posto, e sul telefono di chi viene con te il suo. */
    val bed get() = if (mine) "Il mio alloggio" else name
    companion object { const val HERE = DayItem.HERE; const val LAST = "Ultima posizione"; const val PICKED = "Punto sulla mappa" }
}
/** Rientro di una notte: [best] è l'ultima corsa comoda, [rides] tutte quelle utili dalla più tarda. */
data class NightReturn(val best: Itinerary?, val rides: List<Itinerary>, val missed: Boolean, val morning: Itinerary?, val saved: SavedReturn? = null)
data class StopIdea(val stop: Stop, val curated: Stopover?, val sights: List<Place>, val minutes: Int)

class AppViewModel(app: Application) : AndroidViewModel(app) {
    private val prefs = app.getSharedPreferences("viaggio", Context.MODE_PRIVATE)
    init {
        // Aeroporti e confini servono quasi subito, e a leggerli ci vuole un attimo: si comincia prima di disegnare.
        viewModelScope.launch(Dispatchers.Default) { Airport.all.size; Atlas.all.size }
        migrate()
    }
    /** Fino alla 1.8 il viaggio dipendeva dal paese (Giappone o Italia); ora i viaggi sono un elenco e la posizione è una sola. */
    private fun migrate() {
        val old = prefs.getString("land", null)
        prefs.edit().apply {
            if (old == "ITALIA" || old == "GIAPPONE") {
                putString("land", Land.read(old)!!.save()).putString("box", if (old == "ITALIA") "it/" else "")
                if (old == "ITALIA") prefs.getString("it/here", null)?.let { putString("here", it) }
            }
            if (prefs.contains("it/here")) remove("it/here")
            if (!prefs.contains("trips")) putString("trips", Box.json(Box.list(null, prefs.all.keys)))
            // Le foto dei biglietti non si conservano più: via anche quelle salvate prima. Nella galleria restano.
            prefs.all.forEach { (k, v) -> if (k.substringAfterLast('/') == "tickets") Ticket.dropPhotos(v as? String)?.let { putString(k, it) } }
            // La guida che rispondeva alle foto non c'è più (2.5.2): via anche accessi, chiavi e scelte.
            listOf("api_key", "bridge_key", "bridge_model", "bridge_name", "ai", "voice", "p_photo").forEach(::remove)
            // Nelle prime versioni chi viaggiava poteva scrivere il suo indirizzo per i servizi gratuiti: adesso c'è quello del progetto e il suo non deve più uscire.
            remove("contact")
            // Nella versione di Google Play la posta non si collega: chi arriva dall'APK non deve lasciare qui la password.
            if (BuildConfig.PLAY) listOf("mail_user", "mail_host", "mail_pass").forEach(::remove)
        }.apply()
        TicketFiles.dropPhotos(getApplication())
        World.load(prefs.getString("world", null)); Towns.load(prefs.getString(Towns.KEY, null))
    }
    private val mailSecret = SecretStore(prefs, "mail_pass", "mail_password")
    // Fuori dalla cache di sistema: Android la svuota quando manca spazio, e in viaggio servono anche senza rete.
    private val http = Http(File(app.filesDir, "http").also { new -> File(app.cacheDir, "http").let { if (it.exists() && !new.exists()) it.renameTo(new) } }) {
        // L'indirizzo del progetto, mai quello di chi viaggia.
        val c = BuildConfig.CONTACT.filter { it.code in 33..126 }
        // Formato chiesto da Wikimedia: nome/versione (contatto, se c'è) libreria/versione.
        "ViaggioApp/${BuildConfig.VERSION_NAME}" + (if (c.isEmpty()) "" else " ($c)") + " okhttp/${okhttp3.OkHttp.VERSION}"
    }
    private val transit = Transit(http, DailyLimit(600, { (prefs.getString("td", "") ?: "") to prefs.getInt("tn", 0) }, { d, n -> prefs.edit().putString("td", d).putInt("tn", n).apply() }))
    private val places = Places(http, transit)
    private val finder = Finder(transit)
    private val weather = Weather(http)
    val sky = SkyClient(http)
    /** Il volo aperto nella pagina in diretta. */
    var live by mutableStateOf<it.viaggio.giappone.ui.Live?>(null)
    private val planner = Planner { a, b, an, bn, t ->
        val real = try { Transit.sensible(transit.plan(a, b, t), a, b, an, bn, t) } catch (e: ServiceException) { rideError = e.message; null }
        real ?: Transit.estimate(a, b, an, bn, t)
    }

    // --- Senza internet
    private val store = OfflineStore(File(app.filesDir, "offline"))
    private val network = app.getSystemService(ConnectivityManager::class.java)
    var online by mutableStateOf(usable(network.getNetworkCapabilities(network.activeNetwork))); private set
    val maps by lazy { OfflineMaps.install(app); OfflineMaps(app) }
    /** Cosa sta salvando adesso, oppure null. */
    var saving by mutableStateOf<String?>(null); private set
    var savedNote by mutableStateOf(prefs.getString("offnote", null)); private set
    private var rideError: String? = null
    private val watcher = object : ConnectivityManager.NetworkCallback() {
        override fun onCapabilitiesChanged(n: Network, c: NetworkCapabilities) { val ok = usable(c); val some = c.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET); viewModelScope.launch { judge(n, ok, some) } }
        override fun onLost(n: Network) { viewModelScope.launch { judge(null, false, false) } }
    }
    private var probe: kotlinx.coroutines.Job? = null; private var probed: Network? = null; private var reached: Network? = null
    /** Android convalida la rete con un server di Google, che in Cina e con alcune eSIM o VPN non risponde: in quel caso si prova con i servizi dell'app. */
    private fun judge(net: Network?, ok: Boolean, some: Boolean) {
        if (ok || !some) { probe?.cancel(); probe = null; reached = null; return turn(ok) }
        if (reached == net || probed == net && probe?.isActive == true) return
        probe?.cancel(); probed = net
        probe = viewModelScope.launch {
            for (wait in sequenceOf(0L, 5L, 15L, 30L, 60L) + generateSequence { 120L }) {
                delay(wait * 1000); val yes = http.reachable(); turn(yes)
                if (yes) { reached = net; break }
            }
        }
    }
    private fun turn(on: Boolean) { if (on != online) { online = on; if (on) backOnline() } }
    private fun usable(c: NetworkCapabilities?) = c != null && c.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) && c.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
    private fun backOnline() {
        if (!told) return
        if (exploreSaved || exploreError != null) explore()
        hunt?.let { if (it.saved || it.error != null) hunt(it.ask) }
        refreshWeather()
        if (nightReturn?.saved != null || returnError != null) computeReturn()
        sync()
    }

    // --- Aspetto
    var sun by mutableStateOf(prefs.getBoolean("sun", false)); private set
    fun toggleSun() { sun = !sun; prefs.edit().putBoolean("sun", sun).apply() }
    /** Aspetto Minimal al posto del vetro. */
    /** "glass", "minimal" o "nero". */
    var look by mutableStateOf(prefs.getString("theme", null) ?: "glass"); private set
    fun chooseTheme(name: String) { look = name; prefs.edit().putString("theme", name).apply() }

    // --- Viaggi
    private val opened = Box.opened(Box.list(prefs.getString("trips", null), prefs.all.keys), prefs.getString("box", null), ::rank)
    var boxes by mutableStateOf(opened.first); private set
    /** Il viaggio aperto: alloggi, prenotazioni, biglietti e giornate sono i suoi. Non è mai uno concluso. */
    var active by mutableStateOf(opened.second); private set
    /** I viaggi tenuti uguali su altri telefoni. */
    var shares by mutableStateOf(Share.list(prefs.getString(Share.KEY, null))); private set
    fun shareOf(b: Box): Share? = shares.firstOrNull { it.box == b.id && it.on }
    /** Il primo avvio è già passato. Fino alla 2.7.1 il segno spariva eliminando il primo viaggio: chi ne ha altri non è al primo avvio. */
    private val begun = prefs.getBoolean("setup", false) || opened.first.none { it.id.isEmpty() } && opened.first.any { prefs.contains(it.id + "trip") }.also { if (it) prefs.edit().putBoolean("setup", true).apply() }
    init { Box.json(boxes).let { if (it != prefs.getString("trips", null)) prefs.edit().putString("trips", it).putString("box", active.id).apply() } }
    /** I viaggi da fare o in corso. */
    val openBoxes get() = boxes.filter { it.closed == null }
    val closedBoxes get() = boxes.filter { it.closed != null }
    /** Quale viene prima: quelli in calendario, poi quelli senza date, per ultimi quelli già finiti. */
    private fun rank(b: Box): LocalDate = loadTrip(b.id).let { t -> if (t == null) LocalDate.MAX.minusDays(1) else if (t.end < LocalDate.now(ZONE)) LocalDate.MAX else t.start }
    /** Un viaggio in cui non è mai stato scritto niente. */
    fun bare(b: Box) = b.name.isBlank() && b.dest.isBlank() && b.town == null && b.closed == null && !used(b) && !(b.id.isEmpty() && prefs.contains("hotel")) && shareOf(b) == null
    /** Come sopra, e nemmeno il pilota ha ricevuto risposte. */
    private fun blank(b: Box) = bare(b) && !prefs.contains(b.id + Pilot.KEY)
    private fun key(k: String, id: String = active.id) = id + k
    private fun storeBoxes(all: List<Box>) {
        val (l, empty) = all.partition { it.id == active.id || !blank(it) }; boxes = l
        prefs.edit().apply { empty.forEach { b -> Box.keys(b.id, prefs.all.keys).forEach(::remove) } }.putString("trips", Box.json(l)).putString("box", active.id).apply(); alarms()
    }
    fun boxTitle(b: Box = active) = Box.title(b, if (b.id == active.id) lodgings else bedsOf(b.id))
    fun boxDates(b: Box): Trip? = if (b.id == active.id) trip else loadTrip(b.id)
    private fun bedsOf(id: String) = try { Lodging.list(prefs.getString(key("lodgings", id), null)) } catch (_: JSONException) { emptyList() } catch (_: RuntimeException) { emptyList() }
    /** I paesi del viaggio aperto, per capire voli e luoghi. */
    fun tripCodes(): Set<String> = (lodgings.map { Land.of(it.pos).code } + active.dest).filter { it.isNotBlank() }.toSet()
    /** Il paese da cui si parte: quello della SIM, che in viaggio di solito resta la stessa. */
    val home: String by lazy {
        val l = listOfNotNull(app.getSystemService(android.telephony.TelephonyManager::class.java)?.simCountryIso, java.util.Locale.getDefault().country).filter { it.length == 2 }.map { it.uppercase() }
        // Con una eSIM presa per il viaggio la SIM dice un altro paese: vale quello visto la prima volta, e la lingua del telefono se è italiana.
        val memo = app.getSharedPreferences("telefono", 0); val first = memo.getString("paese", null)
        if (l.isEmpty() || "IT" in l) "IT" else first ?: l[0].also { memo.edit().putString("paese", it).apply() }
    }

    /** Falso se adesso non si può cambiare viaggio. */
    fun newBox(name: String, dest: String, town: City? = null): Boolean {
        val b = Box.fresh().copy(name = name.trim().take(60), dest = dest, town = town)
        // Il primo viaggio ancora vuoto si riusa: niente doppioni senza nulla dentro.
        saveDay()
        if (bare(active)) { prefs.edit().remove(key(Pilot.KEY)).apply(); memo = Pilot.Memo(); changeBox(active.copy(name = b.name, dest = dest, town = town)) }
        else if (openBox(b)) storeBoxes(boxes + b) else return false
        return true
    }

    /** Mette via un viaggio finito: esce da quelli attivi ma resta salvato, da riguardare, mandare o riaprire. */
    fun closeBox(b: Box): Boolean {
        if (b.id == active.id) saveDay(); val name = boxTitle(b); val done = b.copy(closed = LocalDate.now(ZONE))
        val (l, next) = Box.opened(boxes.map { if (it.id == b.id) done else it }, active.id, ::rank)
        if (next.id != active.id && !openBox(next)) return false
        // Da qui in poi le giornate si alleggeriscono: gli altri devono tenere le loro intere, quindi prima si esce.
        val with = shareOf(b)?.also { quit(it, Share.End.ESCO) }
        val pre = b.id + "plan/"
        prefs.edit().apply { prefs.all.forEach { (k, v) -> if (k.startsWith(pre) && v is String) putString(k, SavedDays.slim(v)) }; remove(b.id + "dayplan"); remove(b.id + Pilot.KEY) }.apply()
        storeBoxes(l); val said = "$name è tra i viaggi conclusi." + if (with != null) " Chi viaggia con te tiene il suo." else ""
        undo = said to { closedBoxes.firstOrNull { it.id == b.id }?.let(::reopenBox); if (with != null && shares.any { it.key == with.key }) { storeShare(with); meet() } }; message = said
        return true
    }
    fun reopenBox(b: Box) {
        val back = b.copy(closed = null); if (!openBox(back)) return
        storeBoxes(boxes.map { if (it.id == b.id) back else it }); message = "${boxTitle()} è di nuovo tra i viaggi attivi."
    }
    private fun spendCount(b: Box) = try { Expense.list(prefs.getString(key("spend", b.id), null)).size } catch (_: RuntimeException) { 0 } catch (_: JSONException) { 0 }
    /** "2 alloggi, 5 biglietti", oppure null se il viaggio è vuoto. */
    fun boxCount(b: Box): String? {
        val beds = if (b.id == active.id) lodgings.size else bedsOf(b.id).size
        val n = if (b.id == active.id) tickets.size else try { Ticket.list(prefs.getString(key("tickets", b.id), null)).size } catch (_: RuntimeException) { 0 } catch (_: JSONException) { 0 }
        return listOfNotNull(if (beds == 0) null else if (beds == 1) "1 alloggio" else "$beds alloggi", if (n == 0) null else if (n == 1) "1 biglietto" else "$n biglietti", spendCount(b).let { if (it == 0) null else if (it == 1) "1 spesa" else "$it spese" }).joinToString(", ").ifEmpty { null }
    }
    fun changeBox(b: Box) {
        val old = beds; if (b.id == active.id) active = b
        storeBoxes(boxes.map { if (it.id == b.id) b else it }); if (b.id == active.id) loosen(old)
    }
    fun removeBox(b: Box) {
        val files = try { Ticket.list(prefs.getString(key("tickets", b.id), null)).flatMap { it.files } } catch (_: RuntimeException) { emptyList() } catch (_: JSONException) { emptyList() }
        val (rest, next) = Box.opened(boxes.filter { it.id != b.id }, active.id, ::rank)
        if (b.id == active.id && !openBox(next, save = false)) return
        shareOf(b)?.let { quit(it, Share.End.ESCO) }
        prefs.edit().apply { Box.keys(b.id, prefs.all.keys).forEach(::remove) }.apply()
        TicketFiles.remove(getApplication(), files); storeBoxes(rest); meet()
    }

    // --- Il pilota che organizza il viaggio
    var showPilot by mutableStateOf(!begun); private set
    /** La domanda da cui cominciare; nullo: la sceglie il pilota. */
    var pilotAsk by mutableStateOf<Pilot.Ask?>(null); private set
    /** Aperto da "Sorprendimi": si comincia da una meta a caso. */
    var surprise by mutableStateOf(false)
    fun openPilot(a: Pilot.Ask? = null) {
        // Riprendendo da capo tornano anche le domande rimandate.
        if (a == null && memo.later.isNotEmpty()) saveMemo(memo.copy(later = emptySet()))
        pilotAsk = a; surprise = false; showPilot = true
    }
    fun closePilot() {
        showPilot = false; pilotAsk = null; surprise = false; if (!setupDone) finishSetup()
        // Chiuso senza nemmeno una risposta: si torna al viaggio di prima.
        val c = came?.let { id -> openBoxes.firstOrNull { it.id == id } }; came = null
        if (c != null && c.id != active.id && bare(active) && !facts().started) { val e = active.id; if (openBox(c)) { prefs.edit().remove(e + Pilot.KEY).apply(); storeBoxes(boxes) } }
    }
    /** Il viaggio che era aperto quando si è cominciato quello nuovo. */
    private var came: String? = null
    /** Un viaggio nuovo da organizzare: quello aperto adesso resta com'è. */
    fun newTrip(random: Boolean = false) {
        saveDay()
        if (bare(active)) saveMemo(Pilot.Memo()) else { val old = active.id; val b = Box.fresh(); if (!openBox(b)) return; storeBoxes(boxes + b); came = old }
        openPilot(); surprise = random
    }
    /** Quante volte è stata aperta l'app: sceglie il saluto e chi lo dice. */
    val opening = (prefs.getInt("pilot_n", 0) + 1).also { prefs.edit().putInt("pilot_n", it).apply() }
    private fun loadMemo(id: String = active.id) = Pilot.Memo.of(prefs.getString(key(Pilot.KEY, id), null))
    var memo by mutableStateOf(loadMemo()); private set
    fun saveMemo(m: Pilot.Memo) { memo = m; prefs.edit().apply { m.text().let { if (it == null) remove(key(Pilot.KEY)) else putString(key(Pilot.KEY), it) } }.apply() }
    fun facts() = Pilot.Facts(active, trip, rooms, tickets, memo)
    /** Chi accompagna questo viaggio: quello del mezzo scelto o del biglietto che c'è già, altrimenti uno per volta. */
    val guide get() = memo.ride?.who ?: facts().rides.firstOrNull()?.let { if (it.kind == TicketKind.TRENO) Pilot.Who.SBUFFO else Pilot.Who.NUVOLA } ?: Pilot.Who.entries[opening % 2]
    /** La meta del viaggio che si sta organizzando: il paese e, se si sa già, la prima città. */
    fun chooseGoal(dest: String, town: City?) = changeBox(active.copy(dest = dest, town = town))
    /** Se la città non è stata scelta la dicono le prenotazioni, purché sia nel paese del viaggio. */
    fun readGoal() { if (active.town != null) return; val c = Pilot.town(rooms, tickets) ?: return; val cc = Land.of(c.pos).code; if (active.dest.isBlank() || active.dest == cc) chooseGoal(cc, c) }
    /** I gusti: con le date stanno nel viaggio, prima li tiene il pilota. */
    val taste: Taste get() = trip?.taste ?: memo.taste
    /** Un viaggio in calendario o in corso. */
    fun ahead(b: Box) = boxDates(b)?.let { it.end >= LocalDate.now(ZONE) } == true
    /** I viaggi finiti di cui si è detto "Non ancora": la proposta di chiuderli torna dopo una settimana. */
    var resting by mutableStateOf(prefs.getString("riposo", null).orEmpty()); private set
    fun rest(b: Box) { val today = LocalDate.now(ZONE); resting = (resting.split(';').filter { "=" in it && !it.startsWith(b.id + "=") && it.substringAfter('=') > today.toString() } + "${b.id}=${today.plusDays(7)}").joinToString(";"); prefs.edit().putString("riposo", resting).apply() }
    /** Il viaggio finito da proporre di chiudere. */
    fun ended(): Box? { val today = LocalDate.now(ZONE).toString(); return openBoxes.firstOrNull { b -> boxDates(b)?.let { it.end.toString() < today } == true && resting.split(';').none { it.startsWith(b.id + "=") && it.substringAfter('=') > today } } }

    // --- Il giro da riguardare e da mandare agli amici
    /** Il viaggio di cui si guarda il giro. */
    var shownTour by mutableStateOf<Box?>(null)
    /** Un giro ricevuto, da guardare prima di tenerlo. */
    var gift by mutableStateOf<SharedTour?>(null)
    /** Il giro di un viaggio, aperto o concluso; nullo se mancano le date. */
    suspend fun tourOf(b: Box): SharedTour? {
        if (b.id == active.id) saveDay()
        val t = boxDates(b) ?: return null; val pre = key("plan/", b.id); val all = prefs.all.filterKeys { it.startsWith(pre) }; val title = boxTitle(b); val places = seen
        val beds = bedsOf(b.id).let { l -> b.town?.let { l + Lodging(Lodging.CITY, it.name, it.pos) } ?: l }; val want = try { Wish.list(prefs.getString(key("wishes", b.id), null)) } catch (_: RuntimeException) { emptyList() } catch (_: JSONException) { emptyList() }
        return withContext(Dispatchers.Default) {
            val plans = all.mapNotNull { (k, v) -> try { LocalDate.parse(k.substring(pre.length)) } catch (_: java.time.DateTimeException) { null }?.let { it to stopsIn(v).let { l -> val m = minutesIn(v); l.map { p -> SharedTour.Item(p, m[p.id]) } } } }.toMap()
            SharedTour.of(title, b.dest.ifBlank { beds.firstOrNull()?.let { Land.of(it.pos).code }.orEmpty() }, t, beds, plans, want, places, Towns::of)
        }
    }
    /** Quanto si è speso, solo per chi guarda il proprio viaggio. */
    fun spentIn(b: Box): String? = try { Expense.list(prefs.getString(key("spend", b.id), null)).takeIf { it.isNotEmpty() }?.let { Money.text(Accounts.of(it).total, "EUR") } } catch (_: RuntimeException) { null } catch (_: JSONException) { null }
    /** Il giro ricevuto diventa un viaggio nuovo: con la data le tappe vanno nei giorni, senza data restano tra i desideri. */
    fun keepTour(t: SharedTour, start: LocalDate?) {
        val one = t.cities.size <= 1
        if (!newBox(t.title, t.dest, t.days.firstNotNullOfOrNull { it.city }.takeIf { one || start == null })) return
        fun own(p: Place) = if (p.id.isBlank()) p.copy(id = "wish/${newId()}") else p
        if (start == null) storeWishes(wishes + t.days.flatMap { d -> d.items.map { own(it.place) } }.distinctBy { it.id }.map { Wish(newId(), it.name, it) })
        else {
            prefs.edit().apply {
                putString(key("trip"), Trip(start, start.plusDays(maxOf(1, t.days.size - 1).toLong())).text())
                if (!one) putString(key("lodgings"), JSONArray(t.beds(start) { "${Lodging.CITY}/${newId()}" }.map { it.toJson() }).toString())
                t.days.forEachIndexed { i, d -> if (d.items.isNotEmpty()) {
                    val at = start.plusDays(i.toLong()); val l = d.items.map { own(it.place) to it.minutes }
                    putString(key("plan/$at"), dayJson(at, l.map { it.first }, l.mapNotNull { (p, m) -> m?.let { p.id to it } }.toMap(), null, false))
                } }
                remove(key("dayplan"))
            }.apply()
            reload(); if (day != start) chooseDay(start)
        }
        gift = null; showImport = false; if (showPilot) closePilot() else if (!setupDone) finishSetup()
        showJourney = true; message = if (start == null) "Luoghi salvati tra i desideri." else "Giro aggiunto ai tuoi viaggi."
    }

    // --- Posizione
    /** Paese e fuso di dove si sta guardando; il viaggio aperto non cambia spostandosi. */
    var land by mutableStateOf(Land.read(prefs.getString("land", null)) ?: Land.ITALIA); private set
    init { Land.now = land }
    private fun changeLand(l: Land) { if (l == land) return; land = l; Land.now = l; prefs.edit().putString("land", l.save()).apply() }
    var here by mutableStateOf(savedHere()); private set
    private fun savedHere() = loadSpot("here") ?: Curated.cities(land).firstOrNull()?.let { Spot(it.first, it.second) } ?: (Airport.all.firstOrNull { it.cc == land.code } ?: Airport.all.first()).let { Spot(it.city, it.pos) }
    /** I punti già riconosciuti, per avere paese e fuso giusti anche senza rete. */
    private fun keepWorld() { if (!keepPosition) return; val s = World.save(); if (s != prefs.getString("world", null)) prefs.edit().putString("world", s).apply() }
    var lodgings by mutableStateOf(loadLodgings()); private set
    /** Gli alloggi scelti davvero, senza quelli ancora da scegliere: solo lì si può tornare la sera. */
    val rooms: List<Lodging> get() = lodgings.filter { !it.guess }
    /** Alloggio della notte del giorno in programma. */
    val hotel: Spot? get() = Nights.lodging(rooms, day)?.let { Spot(it.name, it.pos) }
    var locating by mutableStateOf(false); private set
    var message by mutableStateOf<String?>(null)

    // --- Esplora
    var cats by mutableStateOf(setOf(Cat.TEMPIO, Cat.MUSEO, Cat.PARCO, Cat.PANORAMA, Cat.ATTRAZIONE, Cat.FAMIGLIA)); private set
    var radius by mutableStateOf(3000); private set
    var found by mutableStateOf<List<Place>>(emptyList()); private set
    var exploring by mutableStateOf(false); private set
    /** Quante ricerche ha fatto Esplora: lo stesso elenco può crescere più volte, e la schermata deve sapere quando ne comincia un altro. */
    var looks by mutableStateOf(0); private set
    var exploreError by mutableStateOf<String?>(null); private set
    /** I luoghi mostrati vengono dalla memoria del telefono. */
    var exploreSaved by mutableStateOf(false); private set
    /** I parchi divertimento oltre il raggio scelto: quasi mai sono in città, e ci si va apposta. */
    var parks by mutableStateOf<List<Place>>(emptyList()); private set
    private var exploreJob: Job? = null

    // --- Giornata
    var day by mutableStateOf(LocalDate.now(ZONE)); private set
    var dayStart by mutableStateOf(LocalTime.of(9, 0)); private set
    var dayEnd by mutableStateOf(LocalTime.of(18, 30)); private set
    var pace by mutableStateOf(Pace.NORMALE); private set
    val stops = mutableStateListOf<Place>()
    var stopMinutes by mutableStateOf<Map<String, Int>>(emptyMap()); private set
    /** Le tappe confermate: restano anche quando si chiedono altre proposte. */
    var kept by mutableStateOf<Set<String>>(emptySet()); private set
    /** Le tappe di cui si è decisa a mano la durata. */
    private var own: Set<String> = emptySet()
    var plan by mutableStateOf<DayPlan?>(null); private set
    var planStale by mutableStateOf(false); private set
    var planning by mutableStateOf(false); private set
    var planError by mutableStateOf<String?>(null); private set
    var forecast by mutableStateOf<DayWeather?>(null); private set
    var dayForecast by mutableStateOf<DayWeather?>(null); private set
    var dayPlace by mutableStateOf<String?>(null); private set
    private var planJob: Job? = null

    // --- Trasporti
    var tFrom by mutableStateOf<Spot?>(null); private set
    var tTo by mutableStateOf<Spot?>(null); private set
    var tWhen by mutableStateOf<ZonedDateTime?>(null); private set
    var tArrive by mutableStateOf(false); private set
    var vias by mutableStateOf<List<Via>>(emptyList()); private set
    var trips by mutableStateOf<List<Itinerary>>(emptyList()); private set
    var direct by mutableStateOf<Itinerary?>(null); private set
    var ideas by mutableStateOf<List<StopIdea>>(emptyList()); private set
    var ideasLoading by mutableStateOf(false); private set
    var tripLoading by mutableStateOf(false); private set
    var tripError by mutableStateOf<String?>(null); private set
    var tripSearched by mutableStateOf(false); private set
    /** Quando sono stati letti gli orari sullo schermo. */
    var tripAt by mutableStateOf<Instant?>(null); private set
    var tripUpdating by mutableStateOf(false); private set
    /** Cambia a ogni nuova ricerca, non quando si aggiornano i ritardi. */
    var tripRound by mutableIntStateOf(0); private set
    /** Dove non si conosce nessuna fermata di autobus: "alla partenza" o "all'arrivo". */
    var noBuses by mutableStateOf<String?>(null); private set
    /** Il giorno e l'ora vengono da un biglietto: valgono solo per quella destinazione. */
    private var tFixed = false
    private var tripJob: Job? = null
    private var ideasJob: Job? = null

    /** Vero quando si è letto che cosa usa l'app e perché. Fino ad allora non chiede la posizione e non interroga nessun servizio. */
    var told by mutableStateOf(prefs.getBoolean("told", false)); private set
    fun understood() { if (told) return; told = true; prefs.edit().putBoolean("told", true).apply(); explore(); refreshWeather(); findEntries() }
    /** Da sola l'app chiede la posizione una volta: a chi dice di no la richiede solo quando tocca "La mia posizione". */
    fun firstAsk(): Boolean = !prefs.getBoolean("p_ask", false).also { prefs.edit().putBoolean("p_ask", true).apply() }

    init {
        restoreDay()
        viewModelScope.launch(Dispatchers.IO) {
            http.trim(); if (!prefs.getBoolean("puliti", false)) { http.dropTrips(); prefs.edit().putBoolean("puliti", true).apply() }
            // Resti della guida tolta nella 2.5.2.
            File(app.cacheDir, "foto").deleteRecursively(); SecretStore.forget("claude_api_key", "bridge_key")
        }
        network.registerDefaultNetworkCallback(watcher)
        alarms()
        explore()
        refreshWeather()
        // I voli con scalo salvati prima della 2.1.1 potevano avere la direzione sbagliata.
        // Dispatchers.Main rimanda a dopo la costruzione: qui i biglietti non sono ancora caricati.
        viewModelScope.launch(Dispatchers.Main) { dock(); val l = tickets; if (l.size > 1 && Journey.arrange(l, home, tripCodes(), l.map { it.id }.toSet()) != l) storeTickets(l) else admit() }
    }

    // ---------------------------------------------------------------- posizione
    fun hasLocationPermission() = listOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
        .any { ContextCompat.checkSelfPermission(getApplication(), it) == PackageManager.PERMISSION_GRANTED }

    /** Apre un altro viaggio, salvando la giornata di quello attuale. */
    fun openBox(b: Box, save: Boolean = true): Boolean {
        if (b.id == active.id) return true
        if (saving != null) { message = "Aspetta la fine del salvataggio, poi cambia viaggio."; return false }
        if (save) saveDay()
        active = b; prefs.edit().putString("box", b.id).apply(); reload()
        return true
    }
    private fun reload() {
        listOf(exploreJob, planJob, returnJob, makeJob).forEach { it?.cancel() }; endHunt()
        making = null; made = null; before = null; wiped = false; outline = emptyMap(); locks = emptyMap(); shown.clear(); spots.clear()
        planning = false; planError = null; exploring = false; returnLoading = false; returnError = null; nightReturn = null; returnFrom = null; returnBy = null; night = null
        tFrom = null; tTo = null; tWhen = null; tArrive = false; resetTrip()
        lodgings = loadLodgings(); trip = loadTrip(); memo = loadMemo(); wishes = loadWishes(); tickets = loadTickets(); loadMoney()
        blank(); skips = loadSkips(); pools.clear(); forecast = null; dayForecast = null; dayPlace = null
        day = LocalDate.now(ZONE); dayStart = LocalTime.of(9, 0); dayEnd = LocalTime.of(18, 30); pace = Pace.NORMALE; restoreDay()
        explore(); refreshWeather(); alarms(); entryJob?.cancel(); admit()
    }

    /** [asked]: l'utente ha toccato il pulsante. */
    private var byHand = false
    fun locate(asked: Boolean = true) {
        // Un tocco durante la ricerca dell'avvio vale lo stesso.
        if (asked) byHand = true
        if (locating) return
        viewModelScope.launch {
            locating = true
            val l = currentLocation()
            locating = false
            val asked = byHand; byHand = false
            if (l != null) { fix = l; chooseHere(Spot(Spot.HERE, LatLon(l.latitude, l.longitude), true)); arrived() }
            else if (asked && waiting == null) message = "Posizione non disponibile. Attiva il GPS o scegli una città."
            lost = !sure()
            val a = waiting; waiting = null
            if (a != null) hunt(a) else if (asked && l != null) hunt?.let { hunt(it.ask.copy(where = Seek.Where.QUI, place = "", near = null)) }
        }
    }
    /** Il permesso della posizione è stato negato: la ricerca che lo aspettava si fa intorno al luogo che si sta guardando. */
    fun unplaced(asked: Boolean) {
        lost = !sure(); val a = waiting; waiting = null
        if (a != null) hunt(a, blind = true) else if (asked) message = "Senza il permesso non posso leggere la posizione: si dà nelle impostazioni del telefono, alla voce App."
    }

    /** Vero quando la prima ricerca di questa apertura è partita: da lì in poi la posizione si tiene aggiornata da sola. */
    var placed = false
    private var following = false
    private fun age() = fix?.let { (android.os.SystemClock.elapsedRealtimeNanos() - it.elapsedRealtimeNanos) / 1_000_000_000L } ?: Long.MAX_VALUE
    /** Si è provato a leggere la posizione e non si può: "La mia posizione" è quella di prima. */
    var lost by mutableStateOf(false); private set
    /** La posizione letta è di adesso: solo così si può dire "da dove sei". */
    fun sure(s: Spot = here) = !s.mine || age() < 900
    fun leaving(s: Spot) = when { !s.mine -> "da ${s.name}"; sure(s) -> "da dove sei"; else -> "dall'ultima posizione conosciuta" }
    /** "La mia posizione" segue chi viaggia: si rilegge tornando nell'app, cambiando pagina e, con Oggi aperta, ogni cinque minuti. Un luogo scelto a mano non cambia. */
    fun follow(seconds: Long = 120) {
        if (!placed || !setupDone || locating || following || age() < seconds || !hasLocationPermission()) return
        if (!here.mine && (!seenAuto || !keepPosition)) return
        following = true
        viewModelScope.launch {
            newer()?.let { fix = it; if (here.mine) move(it) }
            val l = try { currentLocation() } finally { following = false }
            if (l != null) { fix = l; if (here.mine) move(l); arrived() }
            lost = !sure()
        }
    }
    private fun move(l: Location) {
        val at = LatLon(l.latitude, l.longitude); val m = Geo.km(here.pos, at) * 1000; val s = Spot(Spot.HERE, at, true)
        // Per pochi passi l'elenco dei luoghi non si ricarica.
        if (m > 500) chooseHere(s) else if (!here.gps || m > maxOf(100f, l.accuracy)) { here = s; if (keepPosition) saveSpot("here", s) }
    }
    /** Prima di cercare i mezzi "da qui" la posizione deve essere di adesso; se il telefono non la dà in pochi secondi vale l'ultima. */
    private suspend fun renew() {
        if (here.mine && age() >= 120 && hasLocationPermission()) (withTimeoutOrNull(5000) { currentLocation() } ?: newer())?.let { fix = it; move(it) }
        lost = !sure()
    }
    /** L'ultima che il telefono conosce, se è più nuova della nostra: al chiuso o in metro quella di adesso può tardare. */
    @Suppress("MissingPermission")
    private fun newer(): Location? {
        if (!hasLocationPermission()) return null
        val lm = getApplication<Application>().getSystemService(LocationManager::class.java); val now = android.os.SystemClock.elapsedRealtimeNanos()
        return lm.getProviders(true).mapNotNull { try { lm.getLastKnownLocation(it) } catch (_: SecurityException) { null } }
            .filter { it.hasAccuracy() && it.accuracy < 200 && now - it.elapsedRealtimeNanos < 1_800_000_000_000L && it.elapsedRealtimeNanos > (fix?.elapsedRealtimeNanos ?: 0L) }.maxByOrNull { it.elapsedRealtimeNanos }
    }

    @Suppress("MissingPermission")
    private suspend fun currentLocation(): Location? {
        if (!hasLocationPermission()) return null
        val ctx: Application = getApplication()
        val lm = ctx.getSystemService(LocationManager::class.java)
        val on = lm.getProviders(true)
        // Quella che il telefono conosce già, se è di adesso e precisa, basta e arriva subito.
        on.mapNotNull { try { lm.getLastKnownLocation(it) } catch (_: SecurityException) { null } }.filter { it.hasAccuracy() && it.accuracy < 100 && android.os.SystemClock.elapsedRealtimeNanos() - it.elapsedRealtimeNanos < 45_000_000_000L }.maxByOrNull { it.elapsedRealtimeNanos }?.let { return it }
        for (p in listOf("fused", LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER).filter { it in on }) {
            val l = try {
                // Senza rete il GPS non riceve aiuti e la prima posizione richiede più tempo.
                withTimeoutOrNull(if (!online && p == LocationManager.GPS_PROVIDER) 35_000 else 12_000) {
                    suspendCancellableCoroutine<Location?> { c ->
                        LocationManagerCompat.getCurrentLocation(lm, p, null as android.os.CancellationSignal?, ContextCompat.getMainExecutor(ctx)) { if (c.isActive) c.resume(it) }
                    }
                }
            } catch (_: SecurityException) { null }
            if (l != null) return l
        }
        return on.mapNotNull { try { lm.getLastKnownLocation(it) } catch (_: SecurityException) { null } }
            .filter { System.currentTimeMillis() - it.time < 30 * 60_000 }.maxByOrNull { it.time }
    }

    fun chooseHere(s: Spot) {
        val old = land; changeLand(Land.of(s.pos))
        here = s; if (keepPosition) saveSpot("here", s); explore(); refreshWeather()
        if (land.code != old.code) message = "${land.flag} Ora stai guardando: ${land.label}."
        if (online && !World.known(s.pos)) viewModelScope.launch {
            val ok = try { transit.learn(s.pos) } catch (_: IOException) { false } catch (_: JSONException) { false }
            if (ok) { keepWorld(); if (here.pos == s.pos) changeLand(Land.of(s.pos)) }
        }
    }

    private fun loadLodgings(): List<Lodging> {
        val saved = try { Lodging.list(prefs.getString(key("lodgings"), null)) } catch (_: JSONException) { emptyList() } catch (_: RuntimeException) { emptyList() }
        // Il vecchio "hotel" unico delle versioni precedenti diventa un alloggio senza date.
        return if (active.id.isNotEmpty()) saved else saved.ifEmpty { loadSpot("hotel")?.let { listOf(Lodging("vecchio", it.name, it.pos)) }.orEmpty() }
    }
    private fun storeLodgings(l: List<Lodging>) {
        val old = beds; lodgings = Nights.settle(l).sortedWith(compareBy(nullsLast()) { it.checkIn })
        prefs.edit().putString(key("lodgings"), JSONArray(lodgings.map { it.toJson() }).toString()).apply { if (active.id.isEmpty()) remove("hotel") }.apply()
        loosen(old); night = null; alarms()
    }
    fun saveLodging(l: Lodging) {
        val old = lodgings.firstOrNull { it.id == l.id }
        // L'hotel scelto al posto di "da scegliere" è un alloggio come gli altri.
        val new = if (l.guess && old != null && (l.booked || l.name != old.name || l.pos != old.pos)) l.copy(id = newId()) else l
        storeLodgings(lodgings.filter { it.id != l.id } + new)
        viewModelScope.launch { fillJapanese(new) }
    }
    /** Da dove partono le giornate: nelle notti senza alloggio il centro della città scelta, se c'è. */
    val beds: List<Lodging> get() = active.town?.let { lodgings + Lodging(Lodging.CITY, "centro di ${it.name}", it.pos, booked = false) } ?: lodgings
    /** I giorni che adesso cominciano o finiscono in un altro posto vanno ricalcolati. Le tappe restano. */
    private fun loosen(old: List<Lodging>) {
        val new = beds; val today = LocalDate.now(ZONE); val pre = key("plan/"); val end = trip?.end
        fun moved(d: LocalDate) = Nights.ends(old, d, end) != Nights.ends(new, d, end)
        if (plan != null && moved(day)) changed()
        prefs.edit().apply { prefs.all.forEach { (k, v) ->
            if (!k.startsWith(pre) || v !is String || "\"items\":[{" !in v) return@forEach
            val d = try { LocalDate.parse(k.substring(pre.length)) } catch (_: java.time.DateTimeException) { return@forEach }
            if (d != day && d >= today && moved(d)) putString(k, SavedDays.loose(v))
        } }.apply()
    }
    /** Nome e quartiere in giapponese per il tassista. */
    private suspend fun fillJapanese(l: Lodging): Boolean {
        findTowns()
        if (!Land.of(l.pos).japan) return true
        val (n, a) = try { transit.japanese(l.name, l.pos) } catch (_: IOException) { return false } catch (_: JSONException) { return false }
        lodgings.firstOrNull { it.id == l.id && it.pos == l.pos }?.let { cur ->
            lodgings = lodgings.map { if (it.id == cur.id) cur.copy(localName = n, localArea = a) else it }
            prefs.edit().putString(key("lodgings"), JSONArray(lodgings.map { it.toJson() }).toString()).apply()
        }
        return true
    }

    /** Cambia quando si impara il nome di una città: le schermate si aggiornano. */
    var townRound by mutableIntStateOf(0); private set
    private val townAsked = HashSet<String>()
    /** Il nome della città degli alloggi, chiesto una volta sola e poi ricordato. */
    suspend fun findTowns() {
        for (l in lodgings) {
            if (!online || Towns.of(l.pos) != null || !townAsked.add("${l.id}${l.pos}")) continue
            val name = try { transit.town(l.pos) } catch (_: IOException) { townAsked.remove("${l.id}${l.pos}"); continue } catch (_: JSONException) { continue }
            if (Towns.learn(l.pos, name)) { prefs.edit().putString(Towns.KEY, Towns.save()).apply(); townRound++ }
        }
    }
    /** Dove si dorme la notte del giorno [d]: città e alloggio. L'ultimo giorno vale la notte prima. */
    fun bedOf(d: LocalDate): Lodging? = (if (trip?.let { d >= it.end } == true) null else Nights.lodging(lodgings, d))

    // --- Preparazione per l'uso senza internet
    private fun planPoints() = plan?.visits.orEmpty().map { it.place.name to it.place.pos }
    /** Zone di mappa utili: tappe del giorno, alloggi e luogo attuale. */
    fun usefulAreas(saved: List<Area> = emptyList()): List<Area> = Area.useful(planPoints(), lodgings.map { it.name to it.pos } + (hereName() to here.pos), saved)
    /** "La mia posizione" fra due giorni non vorrà dire più niente. */
    private val MINE get() = "Posizione del "
    private fun hereName(s: Spot = here) = if (s.mine) "$MINE${LocalDate.now().format(java.time.format.DateTimeFormatter.ofPattern("d/M"))}" else s.name

    /** Salva luoghi, indirizzi e ultimi rientri del giorno in programma. Il programma è già salvato da solo. */
    fun prepareOffline() {
        if (saving != null) return
        if (!online) { message = "Per salvare serve internet: fallo con il Wi-Fi dell'hotel."; return }
        viewModelScope.launch {
            saving = if (lodgings.any { Geo.inJapan(it.pos) }) "Indirizzi in giapponese…" else "Preparo i dati…"
            val failed = mutableListOf<String>(); val ids = HashSet<String>(); var rides = 0
            lodgings.filter { it.localName.isBlank() && it.localArea.isBlank() }.forEach { if (!fillJapanese(it)) failed += "indirizzo di ${it.name}" }
            val sights = Cat.entries.filter { it.sight }.toSet()
            for (a in usefulAreas().take(4)) {
                saving = "Luoghi vicino a ${a.name}…"
                try {
                    // Due ricerche separate: bar e negozi sono così tanti che escluderebbero i luoghi da vedere.
                    val l = places.around(a.center, 4000, sights) + places.around(a.center, 1000, setOf(Cat.CIBO, Cat.BAR, Cat.SERVIZI))
                    store.addPlaces(l); l.forEach { ids += it.id }
                } catch (_: IOException) { failed += "luoghi vicino a ${a.name}" }
            }
            val bed = Nights.lodging(rooms, day)
            if (bed != null) for ((name, pos) in (planPoints() + listOfNotNull((hereName() to here.pos).takeIf { keepPosition || !here.mine })).filter { Geo.km(it.second, bed.pos) in 0.7..60.0 }.distinct()) {
                saving = "Ultimo rientro da $name…"
                if (Zones.onMiyajima(pos) != Zones.onMiyajima(bed.pos)) { failed += "rientro da $name (chiedi l'ultimo traghetto al molo)"; continue }
                try {
                    val l = transit.lateRides(pos, bed.pos, Nights.limit(day, null, bed.pos.zone)).take(6)
                    if (l.isEmpty()) failed += "rientro da $name" else { store.addReturn(SavedReturn(day, bed.id, bed.pos, name, pos, null, Instant.now(), l)); rides++ }
                } catch (_: IOException) { failed += "rientro da $name" }
            }
            savedNote = "Salvati il ${ZonedDateTime.now().format(java.time.format.DateTimeFormatter.ofPattern("d/M 'alle' HH:mm"))}: ${ids.size} luoghi e $rides ultimi rientri per il ${day.format(java.time.format.DateTimeFormatter.ofPattern("d/M"))}." +
                (if (bed == null) " Nessun alloggio per quella notte, quindi nessun rientro." else "") + if (failed.isEmpty()) "" else " Non riusciti: ${failed.joinToString("; ")}."
            prefs.edit().putString("offnote", savedNote).apply(); saving = null
        }
    }
    // --- Viaggio
    var trip by mutableStateOf(loadTrip()); private set
    var setupDone by mutableStateOf(begun); private set
    private fun loadTrip(id: String = active.id): Trip? = try {
        Trip.of(prefs.getString(key("trip", id), null))
    } catch (_: RuntimeException) { null }
    fun saveTrip(new: Trip?) {
        // Cambiando le date, o togliendole, i gusti scelti restano.
        val keep = taste; val t = new?.copy(taste = if (keep == Taste()) new.taste else keep)
        trip = t; prefs.edit().putString(key("trip"), t?.text()).apply(); alarms()
        val m = memo.copy(taste = if (t == null) keep else Taste()); if (m != memo) saveMemo(m)
        // Se non c'è ancora un programma, si comincia dal primo giorno di viaggio.
        if (t != null && plan == null && stops.isEmpty() && (day < t.start || day > t.end) && t.start >= LocalDate.now(ZONE)) chooseDay(t.start)
    }
    fun finishSetup() { setupDone = true; prefs.edit().putBoolean("setup", true).apply() }
    /** Nuovo alloggio con le date già proposte: il buco indicato, o il primo del viaggio. */
    fun draftLodging(s: Spot, gap: Pair<LocalDate, LocalDate>? = null): Lodging {
        val g = gap ?: trip?.missing(lodgings)?.firstOrNull()
        return Lodging(java.util.UUID.randomUUID().toString(), s.bed, s.pos, g?.first, g?.second)
    }

    /** Quante giornate hanno un programma o almeno una tappa. */
    fun savedDays() = (prefs.all.keys.filter { it.startsWith(key("plan/")) }.map { it.substring(key("plan/").length) } + listOfNotNull(day.toString().takeIf { plan != null || stops.isNotEmpty() })).distinct().size
    var erasing by mutableStateOf(false); private set

    /**
     * Cancella il viaggio dal telefono. Dopo, questo modello non è più utilizzabile: l'app va riaperta da capo,
     * così nessun dato resta in memoria. Com'è andata lo dice [erased].
     */
    suspend fun eraseTrip(withMaps: Boolean) {
        erasing = true; leaveRooms(); stopAll()
        val app: Application = getApplication()
        val files = withContext(NonCancellable + Dispatchers.IO) {
            // Per primo il registro dei viaggi online: se la cancellazione si interrompe a metà, un registro rimasto direbbe che i viaggi li ha tolti l'utente, e sparirebbero anche dal suo account.
            val log = (!syncFile.exists() || syncFile.delete()) and File(app.filesDir, Share.KEY).deleteRecursively()
            val done = prefs.edit().apply { Erase.keys(prefs.all.keys).forEach(::remove) }.commit()
            // Senza viaggio non resta niente da annunciare: toglie anche la sveglia di sistema.
            Alerts.refresh(app); Alerts.clear(app)
            app.getSharedPreferences("telefono", 0).edit().clear().commit()
            listOf(log, done, store.erase(), http.erase(), eraseImages(app.cacheDir), TicketFiles.erase(app), File(app.cacheDir, "foto").deleteRecursively(), File(app.cacheDir, "luoghi").deleteRecursively()).all { it }
        }
        val all = (if (withMaps) withContext(NonCancellable) { maps.eraseAll() } else true) && files
        prefs.edit().putBoolean("erased", all).commit()
    }
    /** Com'è andata la cancellazione appena fatta, da dire una volta sola alla riapertura. Sta fra le preferenze: così un'altra app non può far comparire il messaggio. */
    fun erased(): Boolean? = if (!prefs.contains("erased")) null else prefs.getBoolean("erased", true).also { prefs.edit().remove("erased").apply() }

    /** Un calcolo ancora in corso potrebbe riscrivere ciò che si sta cancellando o sostituendo. */
    private fun stopAll() { erasing = true; viewModelScope.cancel() }

    // --- Copia del viaggio
    var lastBackup by mutableStateOf(prefs.getString("backup", null)); private set
    var pendingBackup by mutableStateOf<Backup?>(null)
    private fun used(b: Box) = (listOf("lodgings", "wishes", "tickets") + Box.extra).any { (prefs.getString(key(it, b.id), null) ?: "[]").length > 2 } || prefs.getString(key("trip", b.id), null) != null || prefs.all.keys.any { it.startsWith(key("plan/", b.id)) }
    val somethingToSave get() = trip != null || lodgings.isNotEmpty() || wishes.isNotEmpty() || tickets.isNotEmpty() || seen.isNotEmpty() || seenRegions.isNotEmpty() || savedDays() > 0 || boxes.any(::used)

    fun saveBackup(uri: android.net.Uri) {
        viewModelScope.launch {
            saveDay()
            val now = Instant.now()
            val ok = withContext(Dispatchers.IO) {
                val bytes = Sealed.close(Backup.write(prefs.all, now, boxes.filter(::used).ifEmpty { listOf(active) }) { TicketFiles.read(getApplication(), it) }.toByteArray())
                try { getApplication<Application>().contentResolver.openOutputStream(uri, "wt")?.use { it.write(bytes) } != null } catch (_: IOException) { false } catch (_: SecurityException) { false } catch (_: IllegalArgumentException) { false }
            }
            if (ok) { lastBackup = java.time.LocalDateTime.now().format(java.time.format.DateTimeFormatter.ofPattern("d/M/yyyy 'alle' HH:mm")); prefs.edit().putString("backup", lastBackup).apply() }
            // Avviso di sistema: si vede anche sopra le finestre aperte.
            android.widget.Toast.makeText(getApplication(), if (ok) "Copia salvata. Si apre solo con questa app, ma contiene i tuoi codici: non condividerla." else "Copia non salvata: riprova scegliendo un'altra cartella.", android.widget.Toast.LENGTH_LONG).show()
        }
    }
    // La copia che si tiene aggiornata da sola: un file scelto dall'utente, per esempio su Google Drive.
    var copyUri by mutableStateOf(prefs.getString("copy_uri", null)); private set
    var copyFailed by mutableStateOf(prefs.getBoolean("copy_bad", false)); private set
    fun keepCopy(uri: android.net.Uri?) {
        val r = getApplication<Application>().contentResolver; val flags = android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION or android.content.Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        copyUri?.let { try { r.releasePersistableUriPermission(android.net.Uri.parse(it), flags) } catch (_: SecurityException) { } }
        copyUri = null; copyFailed = false
        if (uri != null) try { r.takePersistableUriPermission(uri, flags); copyUri = uri.toString(); saveBackup(uri) } catch (_: SecurityException) { message = "In questa posizione la copia non può aggiornarsi da sola. Scegline un'altra." }
        prefs.edit().putString("copy_uri", copyUri).remove("copy_bad").remove("copy_hash").apply()
    }
    /** Lasciando l'app, se qualcosa è cambiato. Un viaggio vuoto non sovrascrive mai una copia piena. */
    fun autoCopy() {
        val uri = copyUri ?: return; if (erasing || !somethingToSave) return
        viewModelScope.launch {
            saveDay(); val all = prefs.all; val l = boxes.filter(::used).ifEmpty { listOf(active) }
            withContext(Dispatchers.IO + NonCancellable) {
                fun text(at: Instant) = Backup.write(all, at, l) { TicketFiles.read(getApplication(), it) }
                val hash = text(Instant.EPOCH).hashCode().toString(); if (hash == prefs.getString("copy_hash", null)) return@withContext
                // Aprire il file lo svuota: la copia nuova dev'essere già pronta, o un'app chiusa in quel momento lascerebbe un file vuoto al posto di quella buona.
                val bytes = Sealed.close(text(Instant.now()).toByteArray())
                val ok = try { getApplication<Application>().contentResolver.openOutputStream(android.net.Uri.parse(uri), "wt")?.use { it.write(bytes) } != null } catch (_: IOException) { false } catch (_: RuntimeException) { false }
                launch(Dispatchers.Main) {
                    copyFailed = !ok; prefs.edit().putBoolean("copy_bad", !ok).apply { if (ok) putString("copy_hash", hash) }.apply()
                    if (ok) { lastBackup = java.time.LocalDateTime.now().format(java.time.format.DateTimeFormatter.ofPattern("d/M/yyyy 'alle' HH:mm")); prefs.edit().putString("backup", lastBackup).apply() }
                }
            }
        }
    }

    fun readBackup(uri: android.net.Uri) {
        viewModelScope.launch {
            val text = outside { readFile(uri) }
            if (text != null && SharedTour.isTour(text)) SharedTour.read(text)?.let { gift = it; return@launch }
            if (text != null && Invite.isInvite(text)) Invite.read(text)?.let { invite = it; return@launch }
            pendingBackup = text?.let(Backup::read)
            if (pendingBackup == null) android.widget.Toast.makeText(getApplication(), "Questo file non è una copia dei viaggi, oppure è rovinato.", android.widget.Toast.LENGTH_LONG).show()
        }
    }
    /** Aggiunge i viaggi della copia a quelli sul telefono, senza toccarli. Un viaggio già identico non si doppia. Risponde con ciò che ha aggiunto. */
    suspend fun restore(b: Backup): String {
        val places = b.seen.filter { s -> seen.none { it.id == s.id } }; val marks = b.regions - seenRegions.keys
        if (places.isNotEmpty() || marks.isNotEmpty()) { storeSeen(seen + places, seenRegions + marks); recount() }
        val n = restoreTrips(b)
        val parts = listOfNotNull(if (n == 0) null else if (n == 1) "1 viaggio" else "$n viaggi", if (places.isEmpty()) null else if (places.size == 1) "1 posto visto" else "${places.size} posti visti", "regioni viste".takeIf { places.isEmpty() && marks.isNotEmpty() })
        return if (parts.isEmpty()) "Nella copia non c'è niente di nuovo." else "Dalla copia: ${parts.joinToString(" e ")}."
    }
    private suspend fun restoreTrips(b: Backup): Int {
        saveDay(); val all = prefs.all; val day = b.made?.atZone(java.time.ZoneId.systemDefault())?.let { "${it.dayOfMonth}/${it.monthValue}" }
        val keep = boxes.filterNot(::blank); val new = mutableListOf<Box>()
        val e = prefs.edit(); val images = HashMap<String, ByteArray>()
        for (c in b.trips) {
            if (c.empty || keep.any { c.same(all, it) }) continue
            val id = "v" + java.util.UUID.randomUUID().toString().replace("-", "").take(8) + "/"
            var box = c.box.copy(id = id); val title = Box.title(box, Lodging.list(c.values["lodgings"]))
            if (keep.any { boxTitle(it) == title }) box = box.copy(name = "$title (copia${day?.let { " del $it" }.orEmpty()})")
            c.values.forEach { (k, v) -> if (k != "book") e.putString(id + k, v) else if (!prefs.contains("book")) e.putString("book", v) }
            images += c.images; new += box
        }
        if (new.isEmpty()) return 0
        withContext(NonCancellable + Dispatchers.IO) { TicketFiles.write(getApplication(), images); e.putBoolean("setup", true).commit() }
        setupDone = true; picks = loadPicks()
        // Si apre il primo viaggio attivo arrivato con la copia; se sono tutti conclusi resta quello di adesso.
        val go = new.filter { it.closed == null }.minByOrNull(::rank)
        if (go != null) openBox(go)
        storeBoxes(boxes + new)
        return new.size
    }

    // --- Account: gli stessi viaggi su ogni dispositivo
    /** L'indirizzo dell'account (vuoto se Google non lo dice), nullo se non si è entrati. */
    var cloudUser by mutableStateOf(prefs.getString("sync_user", null)); private set
    var syncing by mutableStateOf(false); private set
    var syncError by mutableStateOf<String?>(null); private set
    private var syncTime by mutableStateOf(prefs.getLong("sync_at", 0))
    val syncedAt get() = syncTime.takeIf { it > 0 }?.let(Sync::time)
    /** La finestra di Google da mostrare. */
    var googleAsk by mutableStateOf<android.app.PendingIntent?>(null)
    private val google by lazy { GoogleLogin(getApplication()) }
    // Solo nella versione di prova: un server finto al posto di Google. Nella versione vera è sempre nullo.
    private val trial = if (BuildConfig.DEBUG) prefs.getString("trial", null) else null
    private suspend fun enter(user: String?, scope: String = GoogleLogin.SCOPE) = if (trial != null) GoogleLogin.Answer("prova", null) else google.enter(user, scope)
    private fun drive(token: String) = if (trial != null) DriveCloud(token, trial) else DriveCloud(token)
    private val syncFile get() = File(getApplication<Application>().filesDir, "sync.json")
    private var syncTry = 0L; private var syncAgain = false
    private val AGAIN = "Google chiede di accedere di nuovo: tocca Aggiorna ora."
    /** Com'erano i viaggi l'ultima volta. Nullo se il registro c'è ma non si legge più. */
    private fun lastSync(): Map<String, Rec>? = if (!syncFile.exists()) emptyMap() else try { Sync.read(syncFile.readText()) } catch (_: SyncException) { null }
    private fun syncIds(): Map<String, String> = try { prefs.getString("sync_ids", null)?.let { s -> JSONObject(s).let { o -> o.keys().asSequence().associateWith(o::getString) } }.orEmpty() } catch (_: JSONException) { emptyMap() }

    private fun withGoogle(work: suspend () -> Unit) {
        if (syncing || erasing) return
        syncing = true; syncError = null
        viewModelScope.launch {
            try { work() } catch (e: SyncException) { syncError = e.message } finally { syncing = false }
            if (syncAgain) { syncAgain = false; sync(leaving = true) }
        }
    }
    fun connectGoogle() = withGoogle { val a = enter(null); if (a.ask != null) googleAsk = a.ask else entered(a.token!!) }
    fun googleAnswer(data: android.content.Intent?) = if (mailAsked) { mailAsked = false; googleMail { google.read(data, GoogleLogin.MAIL) } } else withGoogle { entered(google.read(data).token ?: throw SyncException("Google non ha dato l'accesso. Riprova.")) }
    private suspend fun entered(token: String) {
        val who = try { withContext(Dispatchers.IO) { drive(token).who() } } catch (_: DriveDenied) { "" }
        // Con un altro account si riparte da capo: le cancellazioni fatte nel primo non valgono nel secondo. Lo stesso se non si era entrati: un registro rimasto da prima non conta.
        if (cloudUser != who) forgetSync()
        cloudUser = who; prefs.edit().putString("sync_user", who).apply(); round(true)
    }
    private fun forgetSync() { prefs.edit().remove("sync_user").remove("sync_ids").remove("sync_at").commit(); syncFile.delete(); cloudUser = null; syncTime = 0 }
    fun leaveGoogle() { if (!syncing) { forgetSync(); syncError = null } }
    fun clearCloud() = withGoogle { emptyCloud() }
    private suspend fun emptyCloud() {
        val token = enter(cloudUser).token ?: throw SyncException(AGAIN)
        try { withContext(Dispatchers.IO) { drive(token).let { d -> d.list().forEach { d.delete(it.id) } } } } catch (_: DriveDenied) { google.forget(token); throw SyncException("Riprova: Google ha chiuso l'accesso.") }
        forgetSync()
    }
    /** Come sopra, ma chi chiama aspetta la fine. Nullo se è andata, altrimenti il perché. */
    suspend fun dropCloud(): String? {
        if (cloudUser == null) return null
        if (syncing) return "I viaggi online si stanno aggiornando: riprova fra un momento."
        if (!online) return "Senza internet non posso cancellare la copia online."
        syncing = true
        return try { emptyCloud(); null } catch (e: SyncException) { e.message } finally { syncing = false }
    }

    /** All'apertura, all'uscita e quando torna la rete. [asked]: l'ha chiesto l'utente, quindi gli si può mostrare la finestra di Google. */
    fun sync(asked: Boolean = false, leaving: Boolean = false) {
        meet(leaving = leaving)
        if (cloudUser == null || erasing) return
        if (syncing) { if (leaving) syncAgain = true; return }
        if (!online) { if (asked) syncError = "Senza internet: i viaggi si aggiornano appena torna la rete."; return }
        val now = System.currentTimeMillis(); if (!asked && !leaving && now - syncTry < 20_000) return
        syncTry = now; withGoogle { round(asked) }
    }
    /** Le voci dei viaggi, per accorgersi se qualcosa cambia mentre si parla con Google. */
    private fun tripData(all: Map<String, *>) = (boxes.flatMap { Box.keys(it.id, all.keys) } + "book" + SeenPlace.KEY + SeenPlace.REGIONS).distinct().associateWith { all[it] }
    private fun adopt(h: Habits) {
        prefs.edit().apply { h.lead?.let { putInt("al_lead", it) }; h.auto?.let { putBoolean("seenauto", it) }; putBoolean("alerts", h.alerts).putBoolean("al_check", h.check) }.apply()
        alerts = h.alerts; checkAll = h.check; h.lead?.let { alertLead = it }; h.auto?.let { seenAuto = it }
        if (h.sun != sun) toggleSun(); if (h.theme != look) chooseTheme(h.theme); alarms()
    }
    private suspend fun round(asked: Boolean) {
        val app: Application = getApplication()
        if (prefs.getString(Habits.DEVICE, null) == null) prefs.edit().putString(Habits.DEVICE, Sync.newUid().take(12)).apply()
        repeat(4) {
            val a = enter(cloudUser)
            val token = a.token ?: if (asked) { googleAsk = a.ask; return } else throw SyncException(AGAIN)
            saveDay(); val all = prefs.all; val list = boxes; val now = System.currentTimeMillis()
            val r = try {
                withContext(Dispatchers.IO) { Syncer(SealedCloud(drive(token)), { TicketFiles.read(app, it) }, { TicketFiles.file(app, it) != null }).run(all, list, syncIds(), lastSync(), now) }
            } catch (_: DriveDenied) { google.forget(token); return@repeat } catch (_: IOException) { throw SyncException("Memoria del telefono piena o non leggibile.") }
            withContext(Dispatchers.IO) { TicketFiles.write(app, r.images) }
            saveDay(); if (boxes != list || tripData(prefs.all) != tripData(all)) return@repeat
            accept(r, all, now); return
        }
        throw SyncException("Non sono riuscito ad aggiornare i viaggi. Riprova tra poco.")
    }
    private suspend fun accept(r: Syncer.Result, all: Map<String, *>, now: Long) {
        val c = r.change; val app: Application = getApplication(); val before = boxes
        fun pics(m: Map<String, *>, l: List<Box>) = l.flatMap { b -> try { Ticket.list(m[b.id + "tickets"] as? String).flatMap { it.files } } catch (_: RuntimeException) { emptyList() } catch (_: JSONException) { emptyList() } }.toSet()
        val had = pics(all, before)
        // Un viaggio nuovo e ancora vuoto non va sugli altri dispositivi, ma qui resta aperto se non ce n'è un altro.
        val mine = active.takeIf { a -> a.closed == null && a.id !in syncIds() && c.boxes.none { it.id == a.id || it.closed == null } }
        val list = c.boxes + listOfNotNull(mine); val open = list.firstOrNull { it.id == active.id && it.closed == null }; val touched = open == null || Box.keys(active.id, c.put.keys).isNotEmpty()
        prefs.edit().apply {
            c.put.forEach { (k, v) -> putString(k, v) }
            putString("sync_ids", JSONObject(c.uids).toString()).putLong("sync_at", now)
            if (c.uids.isNotEmpty()) putBoolean("setup", true)
        }.apply()
        // Il viaggio aperto può essere stato concluso o eliminato da un altro dispositivo.
        val (l, next) = Box.opened(list, open?.id, ::rank); boxes = l; active = next
        prefs.edit().putString("trips", Box.json(l)).putString("box", next.id).apply()
        syncTime = now; if (c.uids.isNotEmpty()) setupDone = true
        // Su un telefono nuovo tornano anche tema e notifiche, se qui non è stato ancora scelto nulla.
        if (!syncFile.exists() && Habits.of(prefs.all) == Habits()) Habits.last(r.state, prefs.getString(Habits.DEVICE, null))?.let(::adopt)
        if (touched) reload(); if ("book" in c.put) picks = loadPicks()
        if (SeenPlace.KEY in c.put || SeenPlace.REGIONS in c.put) { loadSeen(); recount() }
        if (c.put.isNotEmpty()) alarms()
        // Prima i viaggi, poi il registro: se l'app si chiude a metà, al contrario le voci mancanti sembrerebbero cancellate.
        withContext(Dispatchers.IO + NonCancellable) {
            // Se il registro non si può scrivere resta quello di prima: la prossima volta si confronta con quello.
            if (prefs.edit().commit()) try { syncFile.replace(Sync.write(r.state).toByteArray()) } catch (_: IOException) {}
            TicketFiles.remove(app, (had - pics(prefs.all, c.boxes)).toList())
        }
    }

    // --- Lo stesso viaggio su più telefoni
    /** Falso se a questa copia dell'app non è stato dato uno spazio comune: allora la condivisione non si propone. */
    val canShare get() = BuildConfig.ROOM.isNotEmpty()
    /** Il viaggio di cui si guarda la condivisione. */
    var shownShare by mutableStateOf<Box?>(null)
    /** Un invito ricevuto, da guardare prima di entrare. */
    var invite by mutableStateOf<Invite?>(null)
    /** "Ho ricevuto un invito". */
    var showJoin by mutableStateOf(false)
    /** Si è appena entrati in un viaggio: le pagine aperte sopra si chiudono, e si vede quello. */
    var joined by mutableStateOf(false)
    /** La fotocamera che aspetta il codice di un invito. */
    var inviteScan by mutableStateOf(false)
    /** Sta parlando con lo spazio comune. */
    var meeting by mutableStateOf(false); private set
    /** Prepara la stanza di un viaggio, oppure ci entra. */
    var joining by mutableStateOf(false); private set
    var shareError by mutableStateOf<String?>(null)
    private val shelf by lazy { Room(BuildConfig.ROOM) }
    private fun together(): Together { val app: Application = getApplication(); return Together(shelf, home, checkAll, { TicketFiles.read(app, it) }, { TicketFiles.file(app, it) != null }) { leaf(it) != null } }
    private fun register(s: Share) = File(File(getApplication<Application>().filesDir, Share.KEY), "${s.room}.json")
    /** Com'era ogni stanza l'ultima volta, per non rileggere il registro a ogni sguardo. */
    private val memos = HashMap<String, Memo>()
    /** Com'era il viaggio qui dopo l'ultimo giro: finché è ancora così non c'è niente da mandare. */
    private val calm = HashMap<String, Pair<Box, Map<String, Any?>>>()
    private fun here(b: Box) = b to Together.own(prefs.all, b.id)
    private fun boxOf(s: Share) = boxes.firstOrNull { it.id == s.box && it.closed == null }
    private fun edited(s: Share) = !s.on || boxOf(s)?.let { here(it) != calm[s.key] } != false
    /** Mentre si calcola un programma il viaggio è a metà: non si manda e non si riceve. */
    private val busy get() = planning || making != null || saving != null || erasing
    private fun storeShares(l: List<Share>) { shares = l; prefs.edit().apply { if (l.isEmpty()) remove(Share.KEY) else putString(Share.KEY, Share.json(l)) }.apply() }
    private fun storeShare(s: Share) = storeShares(shares.filter { it.key != s.key } + s)
    private fun unlearn(s: Share) { register(s).delete(); memos.remove(s.key); calm.remove(s.key) }
    /** Qui è finita: gli altri lo vengono a sapere al prossimo giro. */
    private fun quit(s: Share, how: Share.End) { unlearn(s); storeShare(s.copy(end = how)) }

    private val door = Mutex(); private var again = false; private var rests = 0L; private var fails = 0; private var lively = 0L; private var watchJob: Job? = null
    /** Con lo spazio comune si parla una cosa per volta. */
    private fun talk(work: suspend () -> Unit) {
        viewModelScope.launch {
            door.withLock { meeting = true; try { work() } finally { meeting = false } }
            if (again) { again = false; meet(leaving = !front) }
        }
        watch()
    }
    /** Un giro dei viaggi condivisi, o solo di uno ([only]). [asked]: l'ha chiesto l'utente; [leaving]: si lascia l'app, e si manda solo ciò che è cambiato. */
    fun meet(asked: Boolean = false, leaving: Boolean = false, only: Share? = null) {
        if (shares.isEmpty() || erasing || !canShare) return
        if (door.isLocked) { again = true; return }
        if (!online) { if (asked) shareError = "Senza internet: le novità arrivano appena torna la rete."; return }
        if (asked) shareError = null
        talk {
            for (s in shares.filter { (only == null || it.key == only.key) && (!leaving || edited(it)) })
                try { visit(s); fails = 0; shareError = null } catch (e: SyncException) { shareError = e.message; rests = System.currentTimeMillis() + (30_000L shl minOf(fails++, 4)) }
        }
    }
    private suspend fun visit(s: Share) {
        val app: Application = getApplication(); val t = together(); val today = LocalDate.now(ZONE)
        // Eliminato, messo tra i conclusi anche da un altro dispositivo, o finito da due mesi: da qui si esce.
        val end = if (!s.on) s.end else if (boxOf(s)?.let { b -> boxDates(b)?.let { it.end.plusDays(60) < today } != true } != true) Share.End.ESCO else null
        if (end != null) { withContext(Dispatchers.IO) { t.leave(s, end == Share.End.CHIUDO) }; unlearn(s); return storeShares(shares.filter { it.key != s.key }) }
        repeat(4) {
            val b = boxOf(s); if (b == null || busy) return
            val all = prefs.all; val was = here(b); val now = System.currentTimeMillis(); val known = memos[s.key]
            // Qui non è cambiato niente: basta sapere se la stanza è ancora quella, senza scaricarla.
            if (known != null && was == calm[s.key] && withContext(Dispatchers.IO) { t.still(s, known) }) { shares = shares.map { if (it.key == s.key) it.copy(at = now) else it }; return }
            val d = withContext(Dispatchers.IO) {
                val memo = known ?: register(s).takeIf { it.exists() }?.let { f -> try { Memo.read(f.readText()) } catch (_: IOException) { null } }
                t.meet(s, all, b, memo, now)?.also { TicketFiles.write(app, it.files) }
            }
            // Intanto si può essere usciti, o aver cominciato un calcolo: il registro resta quello di prima e se ne riparla.
            if (busy || shares.none { it.key == s.key && it.on }) return
            if (boxOf(s) != b || here(b) != was) return@repeat
            if (d == null) { unlearn(s); storeShares(shares.filter { it.key != s.key }); message = "👥 ${boxTitle(b)} non è più condiviso: resta qui, e da adesso è solo tuo."; return }
            return absorb(s, d)
        }
    }
    /** Applica le novità in un colpo solo: a metà non ci si può mettere di mezzo nessuno. Si rilegge solo ciò che è cambiato, così chi guarda una pagina la ritrova dov'era. */
    private suspend fun absorb(s: Share, d: Together.Done) {
        val app: Application = getApplication(); val b = d.box; val open = b.id == active.id; val sent = d.stamp != memos[s.key]?.stamp; val files = if (b.id + "tickets" in d.put) passes() else emptySet()
        prefs.edit().apply { d.put.forEach { (k, v) -> if (v == null) remove(k) else putString(k, v) } }.apply()
        if (b !in boxes) { if (open) active = b; boxes = boxes.map { if (it.id == b.id) b else it }; prefs.edit().putString("trips", Box.json(boxes)).apply() }
        if (open) refresh(d.put.keys.map { it.substring(b.id.length) }.toSet())
        if (d.put.isNotEmpty()) alarms()
        storeShare(d.share); calm[s.key] = here(b); val mine = Together.mine(prefs.all, b)
        if (sent || d.news.isNotEmpty()) lively = d.share.at
        // Un messaggio che c'è già può avere il suo "Annulla": non si copre.
        val text = if (d.share.mates > s.mates) "l'altro è entrato, adesso siete collegati." else if (d.share.mates < s.mates && d.share.mates == 0) "l'altro ha smesso di condividere. A te il viaggio resta." else if (d.news.isNotEmpty()) "novità su ${d.news.joinToString(", ")}." else null
        if (text != null && message == null) message = "👥 ${boxTitle(b)}: $text"
        keep(d, mine)
        if (files.isNotEmpty()) (files - passes()).toList().let { l -> withContext(Dispatchers.IO) { TicketFiles.remove(app, l) } }
    }
    private fun passes(): Set<String> = boxes.flatMap { b -> try { Ticket.list(prefs.getString(key("tickets", b.id), null)).flatMap { it.files } } catch (_: RuntimeException) { emptyList() } catch (_: JSONException) { emptyList() } }.toSet()
    /** Ricorda com'è la stanza. Prima si scrive il viaggio e poi il registro: al contrario, se l'app si chiude a metà, le voci mancanti sembrerebbero cancellate da qui. */
    private suspend fun keep(d: Together.Done, mine: Map<String, String>) {
        val m = Memo(d.stamp, d.sheet, Together.odd(d.sheet, mine)); memos[d.share.key] = m; val f = register(d.share)
        withContext(Dispatchers.IO + NonCancellable) { if (prefs.edit().commit()) try { f.parentFile?.mkdirs(); f.replace(m.text().toByteArray()) } catch (_: IOException) {} }
    }
    /** Rilegge le parti del viaggio aperto che sono cambiate fuori da qui. */
    private fun refresh(k: Set<String>) {
        if ("lodgings" in k) { lodgings = loadLodgings(); night = null }
        if ("trip" in k) trip = loadTrip()
        if ("wishes" in k) wishes = loadWishes()
        if ("tickets" in k) tickets = loadTickets()
        if ("spend" in k || "people" in k) loadMoney()
        if (Skip.KEY in k) skips = loadSkips()
        if ("plan/$day" in k) { planJob?.cancel(); planError = null; undo = null; blank(); prefs.getString(key("plan/$day"), null)?.let(::readDay); saveDay() }
        if (k.any { it.startsWith("plan/") }) viewModelScope.launch { readOutline() }
    }

    /** Apre la stanza di un viaggio: da lì in poi si può invitare. */
    fun openRoom(b: Box) {
        if (joining || shareOf(b) != null) return
        if (!online) { shareError = "Per invitare serve internet."; return }
        joining = true; shareError = null
        talk {
            try {
                val x = boxes.firstOrNull { it.id == b.id } ?: return@talk; val all = prefs.all; val was = here(x); val s = Share(x.id, Invite.newKey())
                val d = withContext(Dispatchers.IO) { together().start(s, all, x, System.currentTimeMillis()) }
                // Ciò che è cambiato mentre si parlava con lo spazio comune parte al prossimo giro.
                calm[s.key] = was; storeShare(d.share); lively = d.share.at; keep(d, Together.mine(all, x))
            } catch (e: SyncException) { shareError = e.message } finally { joining = false }
        }
    }
    /** Da adesso ognuno ha il suo viaggio. [everyone]: la stanza si chiude per tutti. */
    fun unshare(b: Box, everyone: Boolean) { quit(shareOf(b) ?: return, if (everyone) Share.End.CHIUDO else Share.End.ESCO); shareError = null; message = "Da adesso questo viaggio è solo tuo."; meet() }

    /** Il testo incollato, o il codice inquadrato, nella pagina degli inviti. */
    fun readInvite(text: String) { if (Invite.isInvite(text)) receive(text) else readError = "Qui non c'è un invito. Copia tutto il messaggio che ti è arrivato, fino all'ultima riga." }
    /** Il viaggio di questo invito, se è già su questo telefono. */
    fun invited(i: Invite): Box? = shares.firstOrNull { it.key == i.key && it.on }?.let(::boxOf)
    /** Che viaggio è, prima di entrare; nullo se non è più condiviso. */
    suspend fun look(i: Invite): Together.Look? = withContext(Dispatchers.IO) { together().look(i.key) }
    fun join(i: Invite) {
        if (joining) return
        invited(i)?.let { b -> if (openBox(b)) { invite = null; showJoin = false; showJourney = true; joined = true }; return }
        if (busy) { shareError = "Aspetta che finisca il calcolo in corso, poi riprova."; return }
        if (!online) { shareError = "Per entrare serve internet."; return }
        joining = true; shareError = null
        talk {
            // Chi rientra subito dopo essere uscito tiene il suo nome, o nella stanza sembrerebbe un telefono in più.
            val app: Application = getApplication(); val s = shares.firstOrNull { it.key == i.key }?.copy(box = "", end = Share.End.NO) ?: Share("", i.key); var d: Together.Done? = null
            try {
                for (n in 1..4) {
                    saveDay(); val all = prefs.all; val list = boxes; val was = tripData(all)
                    val x = withContext(Dispatchers.IO) { together().join(s, all, list, System.currentTimeMillis())?.also { TicketFiles.write(app, it.files) } } ?: throw SyncException("Questo viaggio non è più condiviso. Fatti mandare un invito nuovo.")
                    saveDay(); if (boxes == list && tripData(prefs.all) == was) { d = x; break }
                }
                settleIn(d ?: throw SyncException("Non sono riuscito a entrare. Riprova tra poco."))
            } catch (e: SyncException) { shareError = e.message } finally { joining = false }
        }
    }
    /** Il viaggio a cui si è appena entrati diventa uno dei propri, e si apre. */
    private suspend fun settleIn(d: Together.Done) {
        val b = d.box.copy(closed = null); val had = boxes.any { it.id == b.id }
        prefs.edit().apply { d.put.forEach { (k, v) -> if (v == null) remove(k) else putString(k, v) } }.apply()
        val mine = Together.mine(prefs.all, b); calm[d.share.key] = here(b); storeShare(d.share); lively = d.share.at
        if (had) boxes = boxes.map { if (it.id == b.id) b else it }
        // Il viaggio aperto non cambia sotto agli occhi di chi sta salvando per l'uso senza rete: in quel caso resta nell'elenco.
        val open = if (b.id == active.id) { active = b; reload(); true } else openBox(b)
        storeBoxes(if (had) boxes else boxes + b); keep(d, mine)
        invite = null; showJoin = false; showImport = false; shownShare = null; if (showPilot) closePilot() else if (!setupDone) finishSetup()
        if (!open) return
        trip?.let { if (it.start > LocalDate.now(ZONE)) chooseDay(it.start) }
        showJourney = true; joined = true; message = "👥 Siete collegati: quello che cambia uno lo vede anche l'altro."
    }
    /** Con l'app davanti le proprie modifiche partono appena ci si ferma. Quelle degli altri si guardano ogni tanto: più spesso se ne stanno arrivando, o se si aspetta chi è stato invitato. */
    private fun watch() {
        if (watchJob?.isActive == true) return
        watchJob = viewModelScope.launch {
            var last: Any? = null; var sent = 0L; var ends = 0
            while (true) {
                delay(4000); if (!front || shares.isEmpty()) break
                val now = System.currentTimeMillis(); if (door.isLocked || busy || !online || now < rests) continue
                // Chi è appena uscito può ancora ripensarci con "Annulla".
                if (shares.any { !it.on }) { if (++ends >= 4) { ends = 0; meet() }; continue }
                val s = shareOf(active) ?: continue; val data = here(active); val idle = now - lively
                if (data != calm[s.key]) { if (data == last && now - sent > 12_000) { sent = now; meet(only = s) }; last = data }
                else if (now - s.at > if (shownShare != null && idle < 600_000) 12_000 else if (idle < 300_000) 20_000 else if (idle < 1_200_000) 45_000 else 120_000) meet(only = s)
            }
        }
    }
    /** Cancellando tutto si esce anche dai viaggi condivisi. Senza rete, o se ci mette troppo, si cancella lo stesso: gli altri tengono il loro. */
    private suspend fun leaveRooms() {
        if (shares.isEmpty() || !online || !canShare) return
        // Un giro già cominciato va lasciato finire, o rimetterebbe questo telefono nell'elenco dopo che ne è uscito.
        val t = together(); val job = viewModelScope.launch { door.withLock { withContext(Dispatchers.IO) { shares.forEach { try { t.leave(it, it.end == Share.End.CHIUDO) } catch (_: SyncException) {} } } } }
        withTimeoutOrNull(8000) { job.join() }
    }

    // --- Spese, assicurazione e frasi
    var people by mutableStateOf<List<Person>>(emptyList()); private set
    var spends by mutableStateOf<List<Expense>>(emptyList()); private set
    var cover by mutableStateOf<Cover?>(null); private set
    var showSpend by mutableStateOf(false)
    var showWords by mutableStateOf(false)
    var showRescue by mutableStateOf(false)
    private fun <T> safely(read: (String?) -> List<T>, k: String): List<T> = try { read(prefs.getString(key(k), null)) } catch (_: JSONException) { emptyList() } catch (_: RuntimeException) { emptyList() }
    private fun loadMoney() { people = safely(Person::list, "people"); spends = safely(Expense::list, "spend"); cover = safely(Cover::list, "safe").firstOrNull() }
    init { loadMoney() }
    private fun put(k: String, v: String) = prefs.edit().putString(key(k), v).apply()
    fun savePerson(p: Person) { val n = p.copy(name = p.name.trim().take(30)); if (n.name.isEmpty()) return; people = if (people.any { it.id == n.id }) people.map { if (it.id == n.id) n else it } else people + n; put("people", Person.json(people)) }
    fun addPerson(name: String) { val n = name.trim(); if (n.isEmpty() || people.size >= Person.MAX || people.any { it.name.equals(n, true) }) return; savePerson(Person(Person.idOf(n).takeIf { i -> people.none { it.id == i } } ?: Sync.newUid().take(12), n)) }
    /** Chi compare in una spesa non si può togliere: i conti degli altri cambierebbero. */
    fun canDrop(p: Person) = spends.none { it.payer == p.id || p.id in it.parts }
    fun dropPerson(p: Person) { if (canDrop(p)) { people = people.filter { it.id != p.id }; put("people", Person.json(people)) } }
    private fun sorted(l: List<Expense>) = l.sortedWith(compareBy({ it.date }, { it.id }))
    fun saveSpend(e: Expense) {
        // Il cambio può essere arrivato mentre la si scriveva.
        val x = if (e.rate == null && e.cur != "EUR") e.copy(rate = rates?.of(e.cur)) else e
        spends = sorted(spends.filter { it.id != e.id } + x); put("spend", Expense.json(spends))
    }
    private var dropped: List<Expense> = emptyList(); private var droppedAt = 0L
    /** Cancella una spesa e offre "Annulla". Se se ne cancellano più d'una di fila, "Annulla" le rimette tutte. */
    fun dropSpend(e: Expense) {
        if (spends.none { it.id == e.id }) return
        val now = System.currentTimeMillis(); val l = (if (message != null && now - droppedAt < 10_000) dropped else emptyList()) + e; dropped = l; droppedAt = now
        spends = spends.filter { it.id != e.id }; put("spend", Expense.json(spends))
        val box = active.id; val k = key("spend"); val t = if (l.size == 1) "Cancellata: ${e.what.ifBlank { e.kind.label }}, ${Money.text(e.minor, e.cur)}." else "${l.size} spese cancellate."
        undo = t to { if (active.id == box) l.filter { x -> spends.none { it.id == x.id } }.forEach(::saveSpend) else prefs.edit().putString(k, Expense.json(sorted(safelyAt(k).filter { x -> l.none { it.id == x.id } } + l))).apply() }; message = t
    }
    private fun safelyAt(k: String): List<Expense> = try { Expense.list(prefs.getString(k, null)) } catch (_: JSONException) { emptyList() } catch (_: RuntimeException) { emptyList() }
    /** La moneta del posto; in Italia, prima di partire, quella dell'ultima spesa o della meta. */
    fun newCurrency(): String = Money.of(land.code).takeIf { it != "EUR" } ?: prefs.getString("cur_last", null)?.takeIf { it in Money.all } ?: tripCodes().map(Money::of).firstOrNull { it != "EUR" } ?: "EUR"
    fun tonightBed(): Lodging? = Nights.lodging(rooms, Nights.current(ZonedDateTime.now(ZONE)))
    fun newSpend(): Expense { val cur = newCurrency(); return Expense(Expense.newId(), LocalDate.now(ZONE), 0, cur, "", SpendKind.CIBO, people.firstOrNull()?.id.orEmpty(), people.map { it.id }.toSet(), rates?.of(cur)) }
    fun usedCurrency(c: String) = prefs.edit().putString("cur_last", c).apply()
    fun settle(d: Accounts.Debt) = saveSpend(Expense(Expense.newId(), LocalDate.now(ZONE), d.cents, "EUR", "", SpendKind.PAREGGIO, d.from, setOf(d.to)))
    fun saveCover(c: Cover) { val x = c.takeIf { !it.blank }; cover = x; if (x == null) prefs.edit().remove(key("safe")).apply() else put("safe", Cover.json(listOf(x))) }
    fun newCover() = Cover(Sync.newUid().take(16))

    var rates by mutableStateOf(Rates.of(prefs.getString(Rates.KEY, null))); private set
    /** Sta chiedendo i cambi. */
    var rating by mutableStateOf(false); private set
    private var ratesTried = 0L
    var showRates by mutableStateOf(false)
    /**
     * I cambi: quelli dal vivo quando il servizio può averne di nuovi, cioè ogni ora, gli ufficiali due volte al giorno. Senza rete restano gli ultimi. Non si manda nessun importo.
     * [now]: li vuole subito chi guarda. Falso se il servizio non risponde, nullo se non serviva chiedere.
     */
    suspend fun freshRates(now: Boolean = false): Boolean? {
        val t = System.currentTimeMillis(); val old = rates
        val live = now || Math.abs(t - (old?.at?.toEpochMilli() ?: 0)) > 61 * 60_000L; val day = old == null || old.map.isEmpty() || t - prefs.getLong("rates_at", 0) !in 0..12 * 3_600_000L
        if (!online || rating || !live && !day || t - ratesTried in 0..(if (now) 20_000L else 600_000L)) { fillRates(); return null }
        rating = true; ratesTried = t
        try {
            val (a, b) = coroutineScope {
                val a = async { if (live) try { Rates.live(http.fresh(Rates.LIVE, "Il cambio")) } catch (_: IOException) { null } else null }
                val b = async { if (day) try { Rates.read(http.fresh(Rates.URL, "Il cambio")) } catch (_: IOException) { null } else null }
                a.await() to b.await()
            }
            if (a != null || b != null) rates = Rates.join(old, b, a)?.also { prefs.edit().apply { putString(Rates.KEY, it.text()); if (b != null) putLong("rates_at", t) }.apply() }
            // Se non ha risposto si può riprovare appena torna la rete.
            return (if (live) a != null else b != null).also { if (!it) ratesTried = 0 }
        } finally { rating = false; fillRates() }
    }
    /** "Aggiorna adesso", e com'è andata. */
    suspend fun askRates(): String {
        val last = if (rates == null) "Riprova tra poco." else "Uso l'ultimo cambio letto."; if (!online) return "Senza internet. $last"
        val before = rates?.at; val ok = freshRates(true)
        return if (ok == false) "Il servizio non risponde. $last" else if (ok == true && rates?.at != before) "Aggiornato." else "È già l'ultimo: si rinnova ogni ora."
    }
    /** Le spese segnate senza rete e senza cambio si completano appena ce n'è uno. */
    private fun fillRates() { val r = rates ?: return; spends.filter { it.euro == null && r.of(it.cur) != null }.forEach(::saveSpend) }

    /** Allergie e cibi da evitare: solo su questo telefono, mai nelle copie né online. */
    var avoid by mutableStateOf(prefs.getStringSet("avoid", null).orEmpty().toSet()); private set
    fun chooseAvoid(k: String) { avoid = if (k in avoid) avoid - k else avoid + k; prefs.edit().putStringSet("avoid", avoid).apply() }

    // --- Avvisi
    var alerts by mutableStateOf(prefs.getBoolean("alerts", false)); private set
    fun chooseAlerts(on: Boolean) { alerts = on; prefs.edit().putBoolean("alerts", on).apply(); alarms(); if (on) Alerts.hello(getApplication(), alertLead) }
    var alertLead by mutableStateOf(Notices.lead(prefs.all["al_lead"])); private set
    fun chooseLead(min: Int) {
        alertLead = min; prefs.edit().putInt("al_lead", min).apply()
        // Con più anticipo il prossimo avviso può essere già dovuto: in quel caso parte subito.
        alarmJob?.cancel(); alarmJob = viewModelScope.launch(Dispatchers.Default) { Alerts.refresh(getApplication(), fire = true) }
    }
    /** Check-in: acceso vale per tutti i voli, anche quelli aggiunti dopo. Il singolo volo si cambia dalla sua pagina. */
    var checkAll by mutableStateOf(prefs.getBoolean("al_check", false)); private set
    fun chooseCheckIn(on: Boolean) {
        checkAll = on; val e = prefs.edit().putBoolean("al_check", on)
        for (b in boxes) if (b.id != active.id) try { prefs.getString(key("tickets", b.id), null)?.let { e.putString(key("tickets", b.id), Ticket.json(CheckIn.remindAll(Ticket.list(it), on))) } } catch (_: RuntimeException) {} catch (_: JSONException) {}
        e.apply(); storeTickets(CheckIn.remindAll(tickets, on))
    }
    suspend fun nextNotice(): Notice? = withContext(Dispatchers.Default) { val now = Instant.now(); SavedDays.notices(prefs.all, now, java.time.ZoneId.systemDefault()).firstOrNull { it.at > now } }
    private var alarmJob: Job? = null
    /** Rimette la sveglia del prossimo avviso. Le modifiche ravvicinate contano una volta sola. */
    private fun alarms() { alarmJob?.cancel(); alarmJob = viewModelScope.launch { delay(400); withContext(Dispatchers.Default) { Alerts.refresh(getApplication()) } } }

    // --- Oggi
    /** Pagina chiesta toccando un avviso. */
    var asked by mutableStateOf<String?>(null)
    fun savedDay(d: LocalDate): SavedDay? = if (d == day) SavedDay(plan, stops.map { it.id }.toSet(), planStale) else SavedDays.read(prefs.getString(key("plan/$d"), null))
    private var returnKey: List<Any?>? = null
    private var returnAt = 0L
    /** Ultimo rientro di stanotte per la schermata Oggi: si richiede di nuovo solo se cambia qualcosa o dopo dieci minuti. */
    fun tonightReturn() {
        val tonight = Nights.current(ZonedDateTime.now(ZONE)); if (night != null && night != tonight) night = null
        val bed = Nights.lodging(rooms, tonight) ?: return
        // Se intanto ci si è spostati, un calcolo a metà non vale più: si ricomincia da dove si è.
        if (returnWhat(tonight, bed) == returnKey && (returnLoading || (nightReturn != null || returnError != null) && System.currentTimeMillis() - returnAt < 600_000)) return
        computeReturn()
    }
    private fun returnWhat(n: LocalDate, to: Lodging) = listOf(n, to.id, to.pos, (returnFrom ?: here).pos, returnBy, online)

    // --- Da prenotare prima
    var showAdvance by mutableStateOf(false)
    private fun loadPicks(): Map<String, Pick> = try { Pick.map(prefs.getString("book", null)) } catch (_: RuntimeException) { emptyMap() } catch (_: JSONException) { emptyMap() }
    var picks by mutableStateOf(loadPicks()); private set
    fun pick(id: String, change: (Pick) -> Pick) { picks = picks + (id to change(picks[id] ?: Pick())); prefs.edit().putString("book", Pick.json(picks)).apply(); alarms() }
    private fun japan(b: Box) = if (b.id == active.id) "JP" in tripCodes() else b.japan(prefs.all)
    /** Il viaggio in Giappone, se c'è: quello aperto oppure un altro. Le vendite aprono anche mentre se ne guarda uno diverso. */
    val japanBox: Box? get() = active.takeIf(::japan) ?: openBoxes.firstOrNull(::japan)
    fun advance(now: Instant): List<Advance.Item> {
        val b = japanBox ?: return emptyList()
        if (b.id == active.id) return Advance.items(trip, lodgings, wishes, picks, now)
        val w = try { Wish.list(prefs.getString(key("wishes", b.id), null)) } catch (_: RuntimeException) { emptyList() } catch (_: JSONException) { emptyList() }
        return Advance.items(loadTrip(b.id), bedsOf(b.id), w, picks, now)
    }
    /** Le prenotazioni del Giappone si salvano nel viaggio in Giappone. */
    fun toJapan(): Boolean { val b = japanBox ?: return true; if (b.id == active.id) return true; return openBox(b).also { if (it) message = "Ora è aperto il viaggio: ${boxTitle()}." } }
    /** Una prenotazione appena fatta entra nel viaggio con il suo giorno; ora e codice si aggiungono subito dopo. */
    fun bookedWish(i: Advance.Item): Wish { val id = newId(); return Wish(id, i.a.name.substringBefore(" ("), Place("wish/$id", i.a.name.substringBefore(" ("), "", i.a.cat, i.a.pos!!), WishKind.PRENOTAZIONE, i.date) }

    // --- Scelte sui dati
    var keepPosition by mutableStateOf(prefs.getBoolean("p_here", true)); private set
    fun chooseKeepPosition(on: Boolean) { keepPosition = on; prefs.edit().putBoolean("p_here", on).apply { if (!on) remove("here").remove("world") }.apply(); if (on) saveSpot("here", here) else viewModelScope.launch { store.dropReturns(MINE) } }

    fun removeLodging(l: Lodging) = storeLodgings(lodgings.filter { it.id != l.id })

    // --- Rientro
    var night by mutableStateOf<LocalDate?>(null); private set
    var returnBy by mutableStateOf<LocalTime?>(null); private set
    var returnFrom by mutableStateOf<Spot?>(null); private set
    var nightReturn by mutableStateOf<NightReturn?>(null); private set
    var returnLoading by mutableStateOf(false); private set
    var returnError by mutableStateOf<String?>(null); private set
    private var returnJob: Job? = null

    fun returnNight(): LocalDate = night ?: Nights.next(rooms, Nights.current(ZonedDateTime.now(ZONE)))
    fun returnLodging(): Lodging? = Nights.lodging(rooms, returnNight())
    fun chooseNight(d: LocalDate?) { night = d; computeReturn() }
    fun chooseReturnBy(t: LocalTime?) { returnBy = t; computeReturn() }
    fun chooseReturnFrom(s: Spot?) { returnFrom = s; computeReturn() }
    /** Rientro dall'ultima tappa della giornata in programma. */
    fun returnFromPlan() { val v = plan?.visits?.lastOrNull() ?: return; returnFrom = Spot(v.place.name, v.place.pos); chooseNight(day) }

    fun computeReturn() {
        returnJob?.cancel(); nightReturn = null; returnError = null; returnLoading = false
        val to = returnLodging() ?: return
        val from = (returnFrom ?: here).pos
        val n = returnNight()
        returnKey = returnWhat(n, to); returnAt = System.currentTimeMillis()
        if (Geo.km(from, to.pos) < 0.7) return
        if (Geo.km(from, to.pos) > 300) { returnError = "${to.name} è a ${Geo.distanceText(Geo.km(from, to.pos))} da qui: l'ultimo rientro si calcola quando sarai in zona, oppure scegli un altro punto di partenza."; return }
        if (Zones.onMiyajima(from) != Zones.onMiyajima(to.pos)) {
            returnError = "Da Miyajima l'ultimo traghetto parte di solito verso le 22, ma l'orario non è tra i dati aperti: controllalo al molo e parti con largo anticipo."
            return
        }
        returnJob = viewModelScope.launch {
            returnLoading = true
            // Le corse salvate compaiono subito senza rete, e dopo 4 secondi se la rete è lenta: una richiesta può restare appesa un minuto.
            val early = launch { if (online) delay(4000); showSaved(n, to, from) }
            try {
                val now = Instant.now()
                val all = transit.lateRides(from, to.pos, Nights.limit(n, returnBy, to.pos.zone))
                // Chi ha chiesto di non ricordare la posizione non deve ritrovarla scritta nei rientri.
                if (all.isNotEmpty() && (keepPosition || !(returnFrom ?: here).mine)) store.addReturn(SavedReturn(n, to.id, to.pos, hereName(returnFrom ?: here), from, returnBy, now, all.take(6)))
                val left = all.filter { it.start > now }
                val missed = all.isNotEmpty() && left.isEmpty()
                val morning = if (missed && returnBy == null) transit.firstRide(from, to.pos, n) else null
                early.cancel(); returnError = null
                nightReturn = NightReturn(Nights.easiest(left), left.take(6), missed, morning)
            } catch (e: IOException) {
                early.cancel()
                if (!showSaved(n, to, from)) returnError = if (online) e.message else "Senza internet e nessun rientro salvato per questa scelta. La prossima volta salvalo prima da Impostazioni, \"Uso senza internet\"."
            }
            returnLoading = false
        }
    }
    /** Mostra il rientro salvato più vicino; falso se non ce n'è nessuno per questa notte. */
    private suspend fun showSaved(n: LocalDate, to: Lodging, from: LatLon): Boolean {
        val s = SavedReturn.pick(store.returns(), n, to, from, returnBy) ?: return false
        val far = Geo.km(s.from, from)
        if (far > 3) returnError = "${if (online) "Rete lenta" else "Senza internet"}: il rientro salvato più vicino parte da ${s.fromName}, a ${Geo.distanceText(far)} da te." + (Nights.easiest(s.rides)?.let { " Da lì l'ultima corsa comoda è alle ${it.startText}." } ?: "")
        else { val left = s.rides.filter { it.start > Instant.now() }; nightReturn = NightReturn(Nights.easiest(left), left, left.isEmpty(), null, s) }
        return true
    }

    private fun saveSpot(k: String, s: Spot?) = prefs.edit().putString(k, s?.let { JSONObject().put("n", it.name).put("a", it.pos.lat).put("o", it.pos.lon).toString() }).apply()
    private fun loadSpot(k: String): Spot? = try { prefs.getString(k, null)?.let { val o = JSONObject(it); Spot(o.getString("n"), LatLon(o.getDouble("a"), o.getDouble("o"))) } } catch (_: JSONException) { null }

    /** Cerca in tutto il mondo; ciò che è vicino a [near] viene prima. */
    suspend fun search(q: String, near: LatLon? = null): List<Found> {
        Coordinates.find(q)?.let { return listOf(Found("Punto copiato", "%.5f, %.5f".format(java.util.Locale.US, it.lat, it.lon), it, null)) }
        if (q.any { it in '\u3040'..'\u30ff' || it in '\u4e00'..'\u9fff' } && q.any { it.isDigit() || it in "丁番号" }) {
            val exact = transit.address(q); if (exact.isNotEmpty()) return exact
        }
        val centre = near ?: here.pos; val at = Land.of(centre)
        val city = (Curated.italy + Curated.cities + Curated.world).filter { it.first.equals(q.trim(), true) || it.first.substringBefore(',').equals(q.trim(), true) }.map { Found(it.first, Land.of(it.second).label, it.second, null) }.take(1)
        val air = Airport.search(q, 2).filter { q.trim().length == 3 && it.code.equals(q.trim(), true) || Regex("(?i)aeroporto|airport").containsMatchIn(q) }.map { Found(it.name, "Aeroporto · ${it.label}", it.pos, null) }
        // Prima gli indirizzi del paese in cui si è, poi quelli del resto del mondo.
        val street = try { if (at.italy) transit.italian(q, centre).ifEmpty { transit.photon(q, centre) } else transit.photon(q, centre) } catch (_: IOException) { emptyList() }
        // Con via e numero gli altri archivi danno solo omonimi lontani.
        if (street.isNotEmpty() && (at.italy && Streets.looks(q) || Regex("\\p{L}.*\\d").containsMatchIn(q) && street.any { f -> f.name.any(Char::isDigit) || f.detail.any(Char::isDigit) })) return (street + air).also { keepWorld() }
        val famous = try { transit.landmarks(q) } catch (_: IOException) { emptyList() }
        val stops = try { transit.search(q, centre) } catch (e: IOException) { if ((famous + city + air + street).isEmpty()) throw e else emptyList() }
        // Prima la città con quel nome, poi le stazioni: "Genova" è anche una fermata di Bologna.
        val (exact, rest) = stops.partition { it.name.equals(q.trim(), ignoreCase = true) && (it.stopId != null || it.town) }
        val towns = if (city.isEmpty()) exact.filter { it.town }.take(2) else emptyList()
        val heart = (city + towns).firstOrNull()?.pos
        val halls = exact.filter { it.stopId != null }.let { l -> if (heart == null) l else l.sortedBy { Geo.km(heart, it.pos) } }.take(2)
        keepWorld()
        val all = (city + air + towns + halls + famous + rest + street.take(4)).distinctBy { it.name.lowercase() + it.detail }
        return if (city.isEmpty()) Transit.nearFirst(q, centre, all) else all
    }
    /** Le mete possibili di un viaggio: città, paesi e isole, poi i borghi. Le regioni servono solo a dire di scegliere una loro città. */
    suspend fun searchTowns(q: String): List<Found> = transit.search(q, null).filter { it.town || it.hamlet || it.wide }.sortedBy { it.hamlet }.also { keepWorld() }
    suspend fun searchStops(q: String): List<Found> = transit.search(q, here.pos, stopsOnly = true).filter { it.stopId != null }

    // ---------------------------------------------------------------- esplora
    fun toggle(c: Cat) { cats = if (c in cats) cats - c else cats + c; explore() }
    fun chooseRadius(m: Int) { radius = m; explore() }

    fun explore() {
        if (!told) return
        exploreJob?.cancel(); looks++
        if (cats.isEmpty()) { found = emptyList(); parks = emptyList(); exploreError = null; exploring = false; return }
        // Ciò che non c'entra più sparisce subito: cambiando città, i ristoranti di prima resterebbero in elenco, a migliaia di chilometri, finché non arrivano i nuovi.
        val from = here.pos; found = found.filter { it.cat in cats && Geo.km(from, it.pos) * 1000 <= radius }
        exploreJob = viewModelScope.launch {
            exploring = true; exploreError = null; exploreSaved = false
            val at = here.pos; val far = radius; fun beyond(l: List<Place>) = l.filter { Geo.km(at, it.pos) * 1000 > far }
            parks = if (Cat.FAMIGLIA in cats) withContext(Dispatchers.IO) { beyond(places.parksNow(at)) } else emptyList()
            // Prima i nomi, che l'app sa già; gli orari e chi ha chiuso arrivano quando le mappe rispondono.
            if (parks.isNotEmpty() && online) launch { val l = places.parks(at); parks = withContext(Dispatchers.Default) { beyond(l) } }
            val rainy = forecast?.rainy == true
            suspend fun show(l: List<Place>) { found = withContext(Dispatchers.Default) { Food.first(l, at, LocalDateTime.now(at.zone), rainy) } }
            val v = places.explore(at, far, cats) { show(it) }
            store.addPlaces(v.list)
            if (v.missed.isNotEmpty()) {
                // Per chi non ha risposto valgono i luoghi già salvati, e si dice di che cosa l'elenco è incompleto.
                show((v.list + store.places(at, far, v.missed)).distinctBy { it.wikidata ?: it.id }.distinctBy { it.id }); val names = v.missed.joinToString { it.title(land) }
                exploreSaved = v.list.isEmpty() && found.isNotEmpty()
                exploreError = if (found.isEmpty()) { if (online) v.why?.message else "Senza internet e nessun luogo salvato qui vicino." } else if (exploreSaved) null else if (online) "Elenco incompleto per: $names. Riprova tra poco." else "Senza internet l'elenco è incompleto per: $names."
            } else { if (found.isEmpty()) exploreError = "Nessun luogo trovato: prova ad allargare il raggio." }
            if (here.gps && v.list.isNotEmpty()) arrived()
            exploring = false
        }
    }

    // ---------------------------------------------------------------- "Cercami…"
    /**
     * Una ricerca a parole. [at]: intorno a dove; [all]: tutto ciò che si è trovato, [list]: ciò che si mostra, in ordine; [reach]: fin dove si è guardato, in metri.
     * [named]: ha trovato proprio quel nome; [note]: cosa è bene sapere dei risultati; [saved]: vengono dalla memoria del telefono.
     */
    data class Hunt(val ask: Seek.Ask, val at: Spot, val all: List<Place> = emptyList(), val list: List<Place> = emptyList(), val reach: Int = 0, val named: Boolean = false, val busy: Boolean = true, val note: String? = null, val error: String? = null, val saved: Boolean = false) {
        val more get() = !busy && !named && !saved && error == null && reach < ask.reach.last()
    }
    var hunt by mutableStateOf<Hunt?>(null); private set
    private var huntJob: Job? = null
    /** La finestra in cui si dice o si scrive che cosa cercare. */
    var showSeek by mutableStateOf(false)
    /** Le ultime cose cercate, la più recente per prima. Restano su questo telefono. */
    var hunted by mutableStateOf(prefs.getString("cercati", null)?.lines()?.filter { it.isNotBlank() }.orEmpty()); private set
    fun forgetHunted() { hunted = emptyList(); prefs.edit().remove("cercati").apply() }
    /** "Qui vicino" ha bisogno del permesso della posizione: la ricerca aspetta la risposta. */
    private var waiting: Seek.Ask? = null
    var wantsPlace by mutableStateOf(false)

    fun seek(a: Seek.Ask) {
        val t = a.text.replace('\n', ' ').trim(); hunted = (listOf(t) + hunted.filter { !it.equals(t, true) }).take(5); prefs.edit().putString("cercati", hunted.joinToString("\n")).apply()
        hunt(a)
    }
    /** Cambia il luogo che si guarda: una ricerca aperta lo segue. */
    fun lookAt(s: Spot) { chooseHere(s); hunt?.let { hunt(it.ask.copy(where = Seek.Where.MAPPA, place = "", near = null)) } }
    fun endHunt() { huntJob?.cancel(); waiting = null; hunt = null }
    /** La stessa ricerca intorno a un altro punto. */
    fun huntAt(w: Seek.Where) { hunt?.let { hunt(it.ask.copy(where = w, place = "", near = null)) } }
    fun huntAgain() { hunt?.let { hunt(it.ask) } }
    fun huntFurther() { hunt?.let { hunt(it.ask, past = it.reach) } }
    fun huntOpen() { val h = hunt ?: return; val a = h.ask.copy(open = !h.ask.open); hunt = h.copy(ask = a, list = order(a, h.at, h.all, h.named)) }
    private fun order(a: Seek.Ask, at: Spot, l: List<Place>, named: Boolean): List<Place> { val now = ZonedDateTime.now(at.pos.zone); return Seek.show(l, at.pos, now.toLocalDate(), now.toLocalTime(), a.open, named) }

    /** [past]: si è già guardato fin lì, si cerca più lontano. [blind]: la posizione non si può leggere. */
    private fun hunt(a: Seek.Ask, past: Int = 0, blind: Boolean = false) {
        huntJob?.cancel(); val old = hunt?.takeIf { past > 0 }
        hunt = old?.copy(busy = true) ?: Hunt(a, here)
        if (a.where == Seek.Where.QUI && !blind && !hasLocationPermission()) { waiting = a; wantsPlace = true; return }
        huntJob = viewModelScope.launch {
            var ask = a; var at = old?.at ?: here; var note = old?.note; var placed = old != null
            fun say(t: String) { val n = note; note = if (n == null) t else if (t in n) n else "$n\n$t" }
            try {
                if (old == null) { val (s, n) = centre(a, blind); at = s; note = n; hunt = Hunt(a, at) }
                placed = true
                var h = places.find(ask, at.pos, past) { part -> hunt = Hunt(ask, at, part.list, order(ask, at, part.list, false), part.reach, false, true, note) }; val name = "\u201C${ask.name}\u201D"
                if (h.list.isEmpty()) Seek.guess(ask)?.let { g -> h = places.find(g, at.pos); if (h.list.isNotEmpty()) { say("$name non c'è: forse cercavi questo."); ask = g } }
                else if (h.named && h.list.minOf { Geo.km(at.pos, it.pos) } >= Places.FAR_KM) say("$name qui vicino non c'è: ti mostro i più conosciuti, anche se lontani.")
                else if (ask.name.isNotEmpty() && !h.named) { say("$name qui vicino non c'è: ti mostro ciò che gli somiglia di più."); ask = ask.copy(name = "", rest = "") }
                if (h.short) say("Il servizio delle mappe è occupato: questi sono i più vicini, ma possono mancare alcuni luoghi e gli orari.")
                store.addPlaces(h.keep)
                // Prima l'elenco, subito; poi foto e descrizioni di chi le ha.
                val l = withContext(Dispatchers.Default) { h.list.sortedBy { if (h.named) 0.0 else Geo.km(at.pos, it.pos) }.take(300) }
                hunt = Hunt(ask, at, l, withContext(Dispatchers.Default) { order(ask, at, l, h.named) }, h.reach, h.named, false, note)
                val full = withContext(Dispatchers.IO) { places.dress(l.take(80)) } + l.drop(80)
                hunt?.let { if (full != l) hunt = it.copy(all = full, list = withContext(Dispatchers.Default) { order(it.ask, at, full, h.named) }) }
            } catch (e: IOException) {
                if (old != null) { hunt = old.copy(note = if (online) e.message else "Senza internet non posso cercare più lontano."); return@launch }
                val kinds = if (ask.name.isNotEmpty()) Cat.entries.toSet() else ask.things.flatMap { if (it.cat.food) listOf(Cat.CIBO, Cat.BAR) else listOf(it.cat) }.toSet()
                val l = if (!placed) emptyList() else withContext(Dispatchers.Default) { store.places(at.pos, 8000, kinds).filter { Seek.fits(ask, it) } }
                hunt = Hunt(ask, at, l, withContext(Dispatchers.Default) { order(ask, at, l, false) }, 0, false, false, note, if (l.isNotEmpty()) null else if (online) e.message else if (placed) "Senza internet cerco tra i luoghi già salvati, e qui vicino non ce n'è. Riprovo da solo appena torna la rete." else "Senza internet non so dov'è \u201C${ask.place}\u201D. Riprovo da solo appena torna la rete.", l.isNotEmpty())
            }
        }
    }
    /** Intorno a dove cercare, e che cosa dire se non è proprio il punto chiesto. */
    private suspend fun centre(a: Seek.Ask, blind: Boolean): Pair<Spot, String?> = when (a.where) {
        Seek.Where.MAPPA -> { renew(); if (lost) last() else here to null }
        Seek.Where.QUI -> if (here.mine) { renew(); if (lost) last() else here to null } else if (blind) here to "Senza il permesso della posizione non so dove sei: ho cercato ${around(here)}." else {
            val l = currentLocation()
            if (l == null) here to "Non riesco a leggere la tua posizione (il GPS è acceso?): ho cercato ${around(here)}." else { fix = l; Spot(Spot.HERE, LatLon(l.latitude, l.longitude), true) to null }
        }
        Seek.Where.ALLOGGIO -> {
            val tonight = Nights.current(ZonedDateTime.now(ZONE)); val b = Nights.lodging(rooms, Nights.next(rooms, tonight)) ?: rooms.firstOrNull()
            if (b == null) { renew(); val s = if (lost) last().first else here; s to "Non so ancora dove dormi: ho cercato ${around(s)}. L'alloggio si aggiunge nel viaggio." } else Spot(b.name, b.pos) to null
        }
        Seek.Where.LUOGO -> {
            renew(); val n = a.near
            (if (n != null) places.find(Seek.Ask(a.place, listOf(n)), here.pos).list.minByOrNull { Geo.km(here.pos, it.pos) }?.let { Spot(it.name, it.pos) } else spotOf(a.place))?.let { it to null } ?: throw ServiceException("Non trovo \u201C${a.place}\u201D. Prova ad aggiungere la città.")
        }
    }
    /** La posizione non si riesce a leggere: si cerca intorno all'ultima conosciuta, e lo si dice. */
    private fun last() = Spot(Spot.LAST, here.pos) to (if (hasLocationPermission()) "Non riesco a leggere la tua posizione (il GPS è acceso?)" else "Senza il permesso della posizione non so dove sei") + ": ho cercato intorno all'ultima che conosco, le distanze partono da lì."
    /** Riprova a leggere la posizione, chiedendo il permesso se manca, e cerca intorno a chi guarda. */
    fun huntHere() { hunt?.let { waiting = it.ask.copy(where = Seek.Where.QUI, place = "", near = null); wantsPlace = true } }
    fun around(s: Spot) = if (s.mine) "intorno a te" else if (s.name == Spot.LAST) "intorno all'ultima posizione" else if (s.name == Spot.PICKED) "intorno al punto scelto" else "in zona ${s.name}"
    /** Il posto detto a parole. Con lo stesso nome vale quello vicino a dove si è o a dove si dorme, ma "Kyoto" detto da Tokyo è la città e non un ristorante. */
    private suspend fun spotOf(name: String): Spot? {
        fun far(p: LatLon) = minOf(Geo.km(here.pos, p), rooms.minOfOrNull { Geo.km(it.pos, p) } ?: 1e9)
        val halt = Regex("^stazione (?:(?:ferroviaria|centrale|dei treni|della metro|metro|dei bus) )?(?:(?:di|del|della|dell|d) )?(.+)$").find(name)?.groupValues?.get(1)
        fun known(n: String) = (Curated.italy + Curated.cities + Curated.world).firstOrNull { Seek.plain(it.first.substringBefore(',')) == Seek.plain(n) }
        if (halt != null) Seek.station(halt, searchStops(halt), listOf(here.pos) + rooms.map { it.pos }, known(halt)?.second, { it.name }, { it.pos })?.let { return Spot("stazione ${it.name}", it.pos) }
        val l = search(name, here.pos); val same = l.filter { Seek.plain(it.name.substringBefore(',')) == Seek.plain(name) }; val like = l.filter { Seek.match(name, it.name) >= .99 }
        val city = known(name)
        val f = same.filter { (it.town || it.stopId != null) && far(it.pos) < 60 }.minByOrNull { far(it.pos) } ?: city?.let { return Spot(it.first, it.second) } ?: same.firstOrNull { it.town } ?: same.firstOrNull { far(it.pos) < 100 } ?: like.firstOrNull { far(it.pos) < 100 } ?: same.firstOrNull() ?: like.firstOrNull() ?: l.firstOrNull()
        return f?.let { Spot(it.name, it.pos) }
    }
    /** Il percorso verso un luogo trovato: con "qui vicino" si parte da dove si è, anche se in Esplora si sta guardando un'altra città. */
    fun reach(s: Spot) { val h = hunt; if (h != null && h.at.mine && !here.mine) goTo(h.at, s, ZonedDateTime.now(ZONE), false) else goTo(s) }

    // ---------------------------------------------------------------- giornata
    /** Ristoranti e bar a piedi da [at]; senza rete quelli già salvati. Prima chi risulta aperto alle [time], poi i più vicini. */
    suspend fun foodNear(at: LatLon, d: LocalDate, time: LocalTime): List<Place> {
        val l = try { places.around(at, 1000, setOf(Cat.CIBO, Cat.BAR)).also { store.addPlaces(it) } } catch (e: IOException) { store.places(at, 1000, setOf(Cat.CIBO, Cat.BAR)).ifEmpty { throw e } }
        return withContext(Dispatchers.Default) { Food.near(l, at, d, time) }
    }
    /** Mette il locale nel programma del giorno: subito dopo la tappa [after], oppure per primo. */
    fun eatAt(p: Place, after: String?) = edit { stops.removeAll { it.id == p.id }; stops.add((if (after == null) 0 else stops.indexOfFirst { it.id == after } + 1).coerceIn(0, stops.size), p); picked(p) }

    /** Un luogo mandato da un compagno di viaggio: si salva solo se lo si vuole. */
    var tip by mutableStateOf<Tip?>(null)
    fun keepTip(t: Tip) {
        tip = null; val old = wishes.firstOrNull { it.place?.let { p -> p.id == t.place.id || Match.same(p, t.place) } == true }
        if (old != null) { message = "C'è già tra i tuoi luoghi."; return }
        val id = newId(); saveWish(Wish(id, t.place.name, if (t.place.id.isBlank()) t.place.copy(id = "wish/$id") else t.place, note = t.note)); message = "Salvato tra i desideri."
    }

    private fun changed() { planStale = plan != null; saveDay() }
    /** Ogni giorno ha il suo programma: cambiando data si ritrova quello già preparato. */
    fun chooseDay(d: LocalDate) {
        if (d == day) return
        saveDay()
        val moving = plan == null && stops.isNotEmpty() && stopsOnly(d)
        planJob?.cancel(); planning = false; planError = null
        // Le tappe appena scelte in Esplora, non ancora calcolate, seguono la nuova data.
        if (moving) prefs.edit().remove(key("plan/$day")).apply() else { blank(); prefs.getString(key("plan/$d"), null)?.let(::readDay) }
        day = d; saveDay(); refreshWeather()
    }
    private fun stopsOnly(d: LocalDate) = prefs.getString(key("plan/$d"), null) == null
    fun planned(d: LocalDate) = if (d == day) plan != null else prefs.getString(key("plan/$d"), null)?.contains("\"items\":[{") == true

    fun toggleStop(p: Place) { val had = stops.filter { it.twin(p) }.map { it.id }.toSet(); if (had.isNotEmpty()) { stops.removeAll { it.id in had }; kept = kept - had } else { stops += p; picked(p) }; changed() }
    fun isStop(p: Place) = stops.any { it.twin(p) }
    fun move(p: Place, by: Int) {
        val i = stops.indexOfFirst { it.id == p.id }; val k = i + by
        if (i < 0 || k !in stops.indices) return
        edit { stops.removeAt(i); stops.add(k, p) }
    }
    /** Toglie una tappa. Non si propone più in questo viaggio, altrimenti tornerebbe appena si chiede di aggiungerne altre; a mano si rimette quando si vuole. */
    fun removeAndRecompute(p: Place) {
        val was = dayText()
        edit(done = { storeSkips(skips.filter { !it.hits(p) } + Skip.of(p)); offerBack("Tolta: ${p.name}.", was) { storeSkips(skips.filter { !it.hits(p) }) } }) { stops.removeAll { it.id == p.id }; kept = kept - p.id; own = own - p.id }
    }
    fun changeMinutes(p: Place, delta: Int) {
        val cur = plan?.visits?.firstOrNull { it.place.id == p.id }?.takeIf { whole(day) != null }?.let { minutesBetween(it.start, it.end) } ?: minutes()[p.id] ?: planner.visitMinutes(p, pace, trip?.taste ?: Taste())
        edit { stopMinutes = stopMinutes + (p.id to (cur + delta).coerceIn(15, 840)); own = own + p.id }
    }

    // --- Tappe confermate, da cambiare e scartate
    /** Un luogo scelto a mano è già una conferma, e se era stato scartato ci si è ripensato. */
    private fun picked(p: Place) { kept = kept + p.id; if (skips.any { it.hits(p) }) storeSkips(skips.filter { !it.hits(p) }) }
    fun toggleLock(p: Place) {
        kept = if (p.id in kept) kept - p.id else kept + p.id; saveDay()
        if (p.id in kept && !prefs.getBoolean("lucchetto", false)) { prefs.edit().putBoolean("lucchetto", true).apply(); message = "Bloccata: resta anche se fai cambiare le altre." }
    }
    /** Una prenotazione, o l'impegno di tutto il giorno: è ferma di suo. */
    fun booked(p: Place, d: LocalDate = day) = wishOf(p)?.fixed == true || whole(d)?.let { w -> p.id == w.id || w.wish?.place?.id == p.id } == true
    /** Le tappe che restano chiedendo altre proposte: le confermate e, con loro, i desideri. Vuoto se non se n'è confermata nessuna. */
    private fun held(l: List<Place> = stops.toList(), locks: Set<String> = kept): List<Place> { val mine = l.filter { !booked(it) }; return if (mine.none { it.id in locks }) emptyList() else mine.filter { it.id in locks || wishOf(it) != null } }
    /** Quante tappe cambierebbero; nullo se non ce n'è nessuna confermata e quindi cambierebbero tutte. */
    fun loose(): Int? { val h = held(); val done = pastIds(); return if (h.none { it.id !in done }) null else stops.count { s -> s.id !in done && !booked(s) && h.none { it.id == s.id } } }

    /** I luoghi che in questo viaggio non si vogliono: li si è cambiati con altri. */
    var skips by mutableStateOf(loadSkips()); private set
    private fun loadSkips(): List<Skip> = try { Skip.list(prefs.getString(key(Skip.KEY), null)) } catch (_: RuntimeException) { emptyList() } catch (_: JSONException) { emptyList() }
    private fun storeSkips(l: List<Skip>) { skips = l; prefs.edit().apply { if (l.isEmpty()) remove(key(Skip.KEY)) else putString(key(Skip.KEY), Skip.json(l)) }.apply() }
    fun forgetSkips() = storeSkips(emptyList())

    /** Mette [new] al posto di [old], che in questo viaggio non si propone più. Le altre tappe non si toccano. */
    fun swap(old: Place, new: Place) {
        if (old.id == new.id) return; val was = dayText()
        edit(done = { storeSkips(skips.filter { !it.hits(old) && !it.hits(new) } + Skip.of(old)); offerBack("${new.name} al posto di ${old.name}.", was) { storeSkips(skips.filter { !it.hits(old) }) } }) {
            val i = stops.indexOfFirst { it.id == old.id }; stops.removeAll { it.id == new.id && it.id != old.id }
            if (i in stops.indices && stops[i].id == old.id) stops[i] = new else stops += new
            kept = kept - old.id + new.id; own = own - old.id; stopMinutes = stopMinutes - old.id
        }
    }
    /** Che cosa mettere al posto di una tappa. [busy]: ne arrivano altri; [shut]: chi quel giorno è chiuso; [trouble]: perché la ricerca si è fermata. */
    class Others(val list: List<Place>, val busy: Boolean, val shut: Set<String> = emptySet(), val trouble: String? = null)
    /**
     * Le alternative a una tappa che non piace a tutti. Prima quelle che il telefono conosce già, quindi subito e anche senza rete. Alle mappe si chiede solo se sono poche o se si vuole altro ([wide]),
     * e solo lì intorno: richiedere tutta la città costava mezzo minuto (29/12/2026). Chi è già sullo schermo ([shown]) resta al suo posto, i nuovi si aggiungono in fondo.
     */
    suspend fun instead(p: Place, want: Want = Want(), wide: Boolean = false, shown: List<Place> = emptyList(), tell: (Others) -> Unit) {
        val d = day; val (done, r) = rest(request()); val gone = done.filterIsInstance<DayItem.Visit>().map { it.place }; val list = stops.filter { s -> gone.none { it.id == s.id } }
        val shop = want.niche; val cats = if (shop) setOf(Cat.SHOPPING) else want.cat?.let(::setOf) ?: (trip?.taste ?: Taste()).cats
        val keep = list.filter { it.id != p.id }; val used = elsewhere(setOf(d)) + gone; var seen = shown; var known = nearby(p, cats, shop)
        fun add(l: List<Place>) { known = (l + known).distinctBy { it.wikidata ?: it.id } }
        suspend fun sift() {
            val near = known.sortedByDescending { (if (shop) Niche.worth(it) else it.fame.toDouble()) - 4 * Geo.km(it.pos, p.pos) }.take(300)
            val next = candidates(r, keep, used, near).let { c -> withContext(Dispatchers.Default) { planner.instead(c, list, p, r, if (wide) 24 else 12, want) } }
            seen = seen.map { s -> known.firstOrNull { it.twin(s) } ?: s } + next.filter { n -> seen.none { Match.overlap(it, n) } }
        }
        fun say(busy: Boolean, trouble: String? = null) = tell(Others(seen, busy, seen.filter { planner.shut(it, r.day) }.map { it.id }.toSet(), trouble))
        sift(); var trouble: String? = null
        if (wide || seen.size < if (want.any) 8 else 5) {
            say(true)
            // Chi passa in fretta da un genere all'altro non fa partire una domanda per ognuno.
            delay(300)
            try {
                val l = if (shop) oddAt(p.pos, if (wide) 4000 else 1500, true) else if (want.cat != null) places.around(p.pos, if (wide) 8000 else 4000, cats) else places.around(p.pos, if (wide) 5000 else 3000, cats, known = wide || seen.size >= 3)
                add(l); pools[d] = (l + pools[d].orEmpty()).distinctBy { it.wikidata ?: it.id }; store.addPlaces(l); sift()
            } catch (e: IOException) { trouble = e.message ?: "Non riesco a cercare altri luoghi." } catch (_: JSONException) { trouble = "Un servizio ha risposto in modo sbagliato." }
        }
        say(false, trouble)
        // Quelli che vengono dall'elenco dell'app non hanno gli orari: si chiedono dopo, mentre si guarda.
        if (online) places.timed(seen).let { l -> if (l != seen) { seen = l; store.addPlaces(l.filter { it.hours != null }); say(false, trouble) } }
    }
    /** I luoghi che il telefono conosce già intorno a una tappa: trovati per il viaggio, visti in Esplora, o nell'elenco dei più noti che è nell'app. Nessuna rete. */
    private suspend fun nearby(p: Place, cats: Set<Cat>, shop: Boolean): List<Place> {
        val km = if (shop) 3.0 else 8.0; val mine = pools.values.flatten().filter { it.cat in cats && Geo.km(it.pos, p.pos) < km }
        val top = if (shop) emptyList() else places.now(p.pos, km, cats) + if (p.fullDay) withContext(Dispatchers.IO) { places.parksNow((stay(day) ?: here).pos) } else emptyList()
        return (mine + store.places(p.pos, (km * 1000).toInt(), cats) + top).distinctBy { it.wikidata ?: it.id }
    }
    /** I luoghi trovati per ogni giorno da quando l'app è aperta. Restano anche sul telefono: così un'alternativa si propone subito, anche giorni dopo e senza rete. */
    private val pools = HashMap<LocalDate, List<Place>>()
    private fun save(l: List<Place>) { if (l.isNotEmpty()) viewModelScope.launch { store.addPlaces(l) } }
    /** I luoghi per l'itinerario intorno a un punto. Più notti nello stesso posto, più lontano si guarda; [out]: è una gita. */
    private suspend fun sightsAt(c: LatLon, out: Boolean, nights: Int, cats: Set<Cat>): List<Place> = coroutineScope {
        val odd = async { oddAt(c, if (out) 2500 else 5000) }
        val known = places.sights(c, if (out) 3000 else TripPlan.radius(nights), cats, known = true, need = if (out) 20 else maxOf(30, nights * 9), far = !out && nights >= 3, likes = trip?.taste?.likes.orEmpty())
        // Nelle città piccole i luoghi con una scheda sono pochi: si aggiungono anche gli altri.
        val all = if (known.size >= maxOf(12, nights * 8)) known else (known + places.around(c, if (out) 3000 else 5000, cats)).distinctBy { it.wikidata ?: it.id }
        all + odd.await()
    }
    /** I negozi particolari intorno a un punto, per chi li ha chiesti. Se le mappe non rispondono la giornata si fa lo stesso. */
    private suspend fun oddAt(c: LatLon, radiusM: Int, ask: Boolean = taste.niche): List<Place> = if (!ask) emptyList() else try { withTimeoutOrNull(30_000) { places.odd(c, radiusM) }.orEmpty() } catch (_: IOException) { emptyList() }
    /** I giorni da passare in un parco divertimento. Se ce n'è già uno negli altri giorni conta anche quello. */
    private suspend fun parkDays(t: Taste, bases: List<TripPlan.Base>, busy: Set<LocalDate>, had: List<Place>): Map<LocalDate, Place> {
        val today = LocalDate.now(ZONE); val near = HashMap<LatLon, List<Place>>(); val free = busy + today; val no = skips; val paid = paid(); val all = had + wishes.filter { !it.done }.mapNotNull { it.place }
        for (p in bases.filter { it.free && it.date !in free }.map { it.pos }.distinct()) {
            val old = near.keys.firstOrNull { Geo.km(it, p) < 3 }; near[p] = if (old != null) near.getValue(old) else places.parks(p).filter { k -> no.none { it.hits(k) } && seen.none { it.same(k) } && paid.none { Match.score(it, k.name) >= .8 } }
        }
        return withContext(Dispatchers.Default) { TripPlan.parks(bases, free, if (Cat.FAMIGLIA in t.likes) 2 else 3, near, all) }
    }

    // --- Oggi, a giornata cominciata
    /** Le tappe di oggi già cominciate: non si spostano e non si ripropongono. */
    fun pastIds(): Set<String> = if (day == LocalDate.now(ZONE)) Today.past(plan, stops.map { it.id }.toSet(), Instant.now()).filterIsInstance<DayItem.Visit>().map { it.place.id }.toSet() else emptySet()
    /** A una tappa già passata secondo il programma invece non si è ancora andati: torna tra quelle da fare. */
    fun stillToDo(p: Place) = edit(again = p.id) {}
    /** La parte di giornata già vissuta e la richiesta per il resto: si riparte da dove si è, dopo ciò che è già cominciato. */
    private fun rest(r: DayRequest, again: String? = null, plan: DayPlan? = this.plan, stops: Collection<Place> = this.stops): Pair<List<DayItem>, DayRequest> {
        val now = Instant.now(); if (r.day != now.atZone(r.from.zone).toLocalDate()) return emptyList<DayItem>() to r
        val l = Today.past(plan, stops.map { it.id }.toSet() - setOfNotNull(again), now); if (l.isEmpty()) return l to r
        val spot = l.filterIsInstance<DayItem.Visit>().last().place; val end = when (val x = l.last()) { is DayItem.Visit -> x.end; is DayItem.Meal -> x.end; is DayItem.Travel -> x.trip.end }
        val x = r.copy(lunch = r.lunch && l.none { it is DayItem.Meal }, firm = true)
        val t = end.atZone(r.from.zone)
        return l to if (end > now && t.toLocalDate() == r.day) x.copy(start = maxOf(r.start, t.toLocalTime().withSecond(0).withNano(0)), from = spot.pos, fromName = spot.name) else if (!here.mine) x.copy(from = spot.pos, fromName = spot.name) else x
    }

    /** Il giorno com'è adesso, per poterci tornare. */
    private fun dayText() = dayJson(day, stops, stopMinutes, plan, planStale, kept, own)
    /** Dice che cosa è cambiato, con "Annulla" per rimettere il giorno com'era. */
    private fun offerBack(text: String, was: String, also: () -> Unit = {}) {
        val d = day; val box = active.id
        undo = text to { if (active.id == box) { also(); if (d == day) { planJob?.cancel(); planning = false; planError = null; blank(); readDay(was); saveDay() } else prefs.edit().putString(key("plan/$d"), was).apply() } }; message = text
    }
    private fun blank(new: DayPlan? = null) { stops.clear(); stopMinutes = emptyMap(); kept = emptySet(); own = emptySet(); plan = new; planStale = false }
    fun chooseHours(s: LocalTime, e: LocalTime) {
        if (!e.isAfter(s)) { message = "L'ora di fine deve essere dopo quella di inizio."; return }
        dayStart = s; dayEnd = e; changed()
    }
    fun choosePace(p: Pace) { pace = p; changed() }
    /** Toglie tutte le tappe del giorno, anche le confermate. */
    fun clearDay() { planJob?.cancel(); planning = false; blank(); planError = null; saveDay() }
    fun emptyDay() { val was = dayText(); clearDay(); offerBack("Giorno svuotato.", was) }

    private suspend fun sky(p: LatLon, d: LocalDate = day) = try { weather.forDay(p, d) } catch (_: IOException) { null } catch (_: JSONException) { null }
    private fun refreshWeather() { if (told) viewModelScope.launch { forecast = sky(here.pos); dayWeather() } }
    /** Preparando il viaggio da casa conta il tempo che fa là. */
    suspend fun dayWeather() {
        val s = (stay() ?: stay(day.minusDays(1)))?.takeIf { here.mine && Geo.km(it.pos, here.pos) > 60 }
        dayPlace = s?.name; dayForecast = if (s == null) forecast else sky(s.pos)
    }

    /** Se la giornata è oggi ed è già iniziata, si parte da adesso. */
    private fun wishMinutes() = wishes.mapNotNull { w -> val p = w.place; val m = w.minutes; if (p == null || m == null) null else p.id to m }.toMap()
    private fun minutes() = wishMinutes() + stopMinutes

    /** Dove si passa la giornata: l'alloggio, o la città dove si è atterrati se l'alloggio manca. Non i dintorni dell'aeroporto né di casa. */
    private fun stay(day: LocalDate = this.day): Spot? {
        Nights.lodging(lodgings, day)?.let { return Spot(it.name, it.pos) }
        val town = active.town?.let { Spot("centro di ${it.name}", it.pos) }
        val a = wishes.filter { it.place != null && it.date != null && it.date <= day && (it.kind == WishKind.ARRIVO || it.kind == WishKind.PARTENZA && it.date < day) }.maxByOrNull { it.date!! }?.takeIf { it.kind == WishKind.ARRIVO }
        val at = a?.place?.pos
        // Con la città scelta l'atterraggio conta solo se quel giorno si arriva da tutt'altra parte.
        if (at == null || town != null && (a.date != day || Geo.km(at, town.pos) < 150)) return town
        val home = here.mine
        return if (!home && Geo.km(here.pos, at) < 120) here
            else if (a.date == day || home && Geo.km(here.pos, at) > 300) Curated.cityNear(at)?.let { Spot(it.first, it.second) } ?: town else town
    }

    // --- Giornate intere: un parco a tema o una gita bloccano il giorno
    fun whole(d: LocalDate): Whole.Day? = Whole.day(d, wishes, tickets)
    private val spots = HashMap<String, Place>()
    /** Dov'è l'impegno: dalla prenotazione, da una ricerca già fatta o dai parchi più noti. */
    private fun wholeSpot(d: LocalDate, w: Whole.Day): Place? = w.wish?.place ?: spots[w.id] ?: (if (d == day) stops else outline[d].orEmpty()).firstOrNull { it.id == w.id }
        ?: (stay(d) ?: stay(d.minusDays(1)))?.let { Whole.known("${w.name} ${w.where}", it.pos) }?.let { Place(w.id, w.name, "", Cat.FAMIGLIA, it) }
    private suspend fun findWhole(d: LocalDate): Place? {
        val w = whole(d) ?: return null; wholeSpot(d, w)?.let { return it }
        val near = (stay(d) ?: stay(d.minusDays(1)))?.pos ?: return null
        finder.begin(Land.of(near).code, near)
        val hit = lookup { finder.find(w.name, "", "", w.where, food = false) }?.takeIf { it.sure && Geo.km(it.pos, near) < Whole.NEAR_KM } ?: return null
        val p = Place(w.id, w.name, "", Cat.FAMIGLIA, hit.pos)
        if (w.wish != null) { val fixed = p.copy(id = "wish/${w.wish.id}"); storeWishes(wishes.map { if (it.id == w.wish.id) it.copy(place = fixed) else it }); return fixed }
        spots[w.id] = p; return p
    }
    /** Le tappe che non c'entrano con l'impegno di tutto il giorno. */
    fun extras(d: LocalDate): List<Place> {
        val w = whole(d) ?: return emptyList(); val booked = wishes.filter { it.fixed && it.date == d }.mapNotNull { it.place?.id } + w.id
        return (if (d == day) stops else outline[d].orEmpty()).filter { it.id !in booked && it.cat != Cat.SERVIZI }
    }

    private fun request(day: LocalDate = this.day, rainy: Boolean = dayForecast?.rainy == true, minutes: Map<String, Int> = minutes()): DayRequest {
        val today = wishes.filter { it.fixed && it.date == day && it.place != null }
        val landing = today.firstOrNull { it.kind == WishKind.ARRIVO }; val flight = today.firstOrNull { it.kind == WishKind.PARTENZA }
        val base = stay(day)
        // Al mattino si parte da dove si è dormito la notte prima, la sera si va nell'alloggio di quella notte.
        val woke = Nights.lodging(lodgings, day.minusDays(1))?.let { Spot(it.name, it.pos) } ?: base
        val now = ZonedDateTime.now((landing?.place ?: flight?.place)?.pos?.zone ?: woke?.pos?.zone ?: ZONE)
        // Il giorno dell'arrivo si comincia all'aeroporto, tre quarti d'ora dopo l'atterraggio.
        val open = landing?.time?.takeIf { it < LocalTime.of(23, 0) }?.plusMinutes(45)?.coerceAtLeast(dayStart) ?: dayStart
        val running = day == now.toLocalDate() && now.toLocalTime() > open
        val start = if (running) now.toLocalTime().plusMinutes(5).withSecond(0).withNano(0) else open
        // A programma aperto da casa il viaggio è lontano: si parte comunque dall'alloggio.
        val away = woke != null && Geo.km(woke.pos, here.pos) > 300
        val ahead = day > now.toLocalDate() && here.mine
        val from = if (landing != null && !running) Spot(landing.name, landing.place!!.pos) else if (away) woke!! else if (running || woke == null || (!ahead && Geo.km(woke.pos, here.pos) > 60)) here else woke
        val must = today.filter { it.kind != WishKind.ARRIVO }
        val fixed = must.filter { it.time != null }.associate { it.place!!.id to it.time!!.toSecondOfDay() / 60 }
        val lunchOut = must.any { it.place!!.cat == Cat.CIBO && it.time != null && it.time.hour in 11..14 }
        val liked = spread()?.days?.firstOrNull { it.date == day }?.wishes ?: wishes.filter { !it.fixed && !it.done && it.place != null && Geo.km(it.place.pos, (base ?: from).pos) < Spread.NEAR_KM }
        val r = DayRequest(day, start, dayEnd, from.pos, from.name, if (flight != null) null else (base ?: from).pos, (base ?: from).name, pace, rainy, !lunchOut,
            fixed, must.map { it.place!!.id }.toSet(), liked.map { it.place!!.id }.toSet(), minutes, trip?.taste ?: Taste(), firm = landing != null || running,
            hops = must.mapNotNull { w -> (if (w.kind == WishKind.PARTENZA) Hop() else tickets.firstOrNull { it.wishId == w.id }?.hop())?.let { w.place!!.id to it } }.toMap()).let { x -> planner.early(x, must.map { it.place!! }) }
        val w = whole(day) ?: return r; val spot = wholeSpot(day, w) ?: return r.copy(whole = true)
        // Nel parco si mangia lì: la pausa pranzo non va aggiunta.
        val full = r.copy(whole = true, lunch = false, must = r.must + spot.id, fixed = w.time?.let { r.fixed + (spot.id to it.toSecondOfDay() / 60) } ?: r.fixed).let { x -> planner.early(x, listOf(spot)) }
        val asked = w.wish?.minutes; if (minutes[spot.id] != null && minutes[spot.id] != asked) return full
        return full.copy(minutes = minutes + (spot.id to Whole.minutes(full, spot, must.map { it.place!! }, asked)))
    }

    /** Senza rete un ricalcolo sostituirebbe gli orari veri già salvati con delle stime. */
    private fun blocked(): Boolean {
        if (making != null) { message = "Sto preparando l'itinerario: aspetta che finisca o interrompilo."; return true }
        if (!online) message = if (plan != null) "Senza internet non ricalcolo gli orari: il programma salvato resta com'è." else "Per calcolare il programma serve internet."
        return !online
    }

    /** Il giorno in cui si atterra serve comunque il percorso fino all'hotel, anche se non c'è tempo per visitare nulla. */
    private fun landing(day: LocalDate = this.day) = wishes.any { it.kind == WishKind.ARRIVO && it.date == day && it.place != null }
    private suspend fun transferOnly(r: DayRequest) {
        plan = planner.schedule(emptyList(), r, auto = false).takeIf { it.items.isNotEmpty() } ?: throw ServiceException("Aggiungi l'alloggio di questa notte: calcolo il percorso dall'aeroporto.")
        blank(plan)
    }

    /** Propone un programma. Se qualche tappa è confermata cambiano solo le altre; con [alone] nella giornata resta soltanto l'impegno che la occupa. */
    fun proposeDay(alone: Boolean = false) = if (blocked()) Unit else runPlan {
        val was = dayText(); val now = stops.toList()
        // Chiedere "un altro programma" vuol dire luoghi diversi da quelli già proposti per questo giorno.
        val old = shown.getOrPut(day) { mutableSetOf() }; if (plan != null) old += now.map { it.id }
        val block = whole(day); if (block != null) findWhole(day)
        val firm = if (alone) emptyList() else held(); val times = stopMinutes.filterKeys { k -> k in own && firm.any { it.id == k } }
        val (done, ask) = rest(request(minutes = minutes() - stopMinutes.keys + wishMinutes() + times))
        val gone = done.places(); fun ahead(p: Place) = gone.none { it.id == p.id }
        val due = mustOf(ask).filter(::ahead); val stay = firm.filter { s -> ahead(s) && due.none { it.id == s.id || Match.overlap(it, s) } }; val must = due + stay
        val left = now.count { ahead(it) && !booked(it) && !Niche.has(it) }; val others = elsewhere(setOf(day))
        val r = ask.copy(shops = others.filter(Niche::has).mapNotNull { it.description }.toSet(), kept = stay.map { it.id }.toSet(), total = if (stay.isNotEmpty()) maxOf(left, stay.count { !Niche.has(it) } + 1) else if (gone.isNotEmpty()) maxOf(left, planner.usual(ask) - gone.size, 1) else null)
        if (r.whole && must.isEmpty() && gone.isNotEmpty()) return@runPlan lay(done, Made(planner.schedule(emptyList(), r, auto = false), emptyMap()))
        if (block != null && must.isEmpty()) throw ServiceException("${block.name} occupa tutta la giornata, quindi non aggiungo altro. Per calcolare i mezzi mi serve sapere dov'è: " + if (block.wish != null) "indica il luogo da \"Tutti i giorni\"." else "scrivi la città nel biglietto, alla voce \"Dove\".")
        if (landing() && must.isEmpty() && gone.isEmpty() && r.start >= r.end.minusMinutes(60)) return@runPlan transferOnly(r)
        if (must.isEmpty() && r.start >= r.end.minusMinutes(60)) throw ServiceException("Per oggi resta troppo poco tempo: scegli un altro giorno o sposta l'ora di fine.")
        val sights = cats.filter { it.sight }.toSet().ifEmpty { Cat.entries.filter { it.sight }.toSet() } + r.taste.likes
        val at = middle(r, stay)
        val cands = if (r.whole) emptyList() else candidates(r, must, others + gone, coroutineScope { val odd = async { oddAt(at, 5000) }; places.sights(at, maxOf(radius, 5000), sights, likes = r.taste.likes, parksKm = if (r.taste.parks) PARK_KM else 0.0) + odd.await() }.also { pools[day] = it; save(it) })
        fun fresh(m: Made?) = m?.plan?.visits.orEmpty().count { v -> must.none { it.id == v.place.id } }
        suspend fun attempt() = build(r, cands.filter { it.id !in old || it.id in r.liked }, must)
        var made = attempt()
        // Finite le novità si ricomincia dai primi. Con delle tappe confermate restano fuori quelle di adesso: sono proprio quelle da cambiare.
        if (stay.isEmpty()) { if ((made?.plan?.visits?.size ?: 0) < minOf(2, now.count(::ahead))) { old.clear(); made = attempt() } }
        else if (!r.whole && fresh(made) < maxOf(1, left - stay.count { !Niche.has(it) }) && old.size > now.size) { old.clear(); old += now.map { it.id }; val again = attempt(); if (fresh(again) > fresh(made)) made = again }
        if (made == null && landing() && gone.isEmpty()) return@runPlan transferOnly(r)
        if (made == null) throw ServiceException("Qui vicino non trovo altri luoghi nuovi: quelli migliori sono già negli altri giorni. Allarga il raggio in Esplora o cambia categorie.")
        if (!r.whole && stay.isNotEmpty() && fresh(made) == 0) throw ServiceException(if (left <= stay.size) "Non trovo altre tappe che ci stiano in questa giornata: resta com'è." else "Non trovo altri luoghi che ci stiano insieme a quelli bloccati: il programma resta com'è. Sblocca una tappa, o allarga il raggio in Esplora.")
        rideError?.let { if (plan != null) throw ServiceException("$it Ho tenuto il programma di prima.") }
        lay(done, Made(made.plan, made.minutes + times, stay.map { it.id }.filter { it in kept }.toSet(), times.keys))
        if (alone && block != null) offerBack("Resta solo ${block.name}.", was)
        else if (!r.whole && now.isNotEmpty()) offerBack(if (stay.isEmpty()) "Ecco un altro programma." else if (fresh(made) == 1) "Una tappa nuova. Quelle bloccate sono rimaste." else "${fresh(made)} tappe nuove. Quelle bloccate sono rimaste.", was)
    }
    private val shown = HashMap<LocalDate, MutableSet<String>>()

    private class Made(val plan: DayPlan, val minutes: Map<String, Int>, val kept: Set<String> = emptySet(), val own: Set<String> = emptySet())
    private fun List<DayItem>.places() = filterIsInstance<DayItem.Visit>().map { it.place }
    /** Mette nel giorno aperto le tappe calcolate, dopo quelle già vissute. */
    private fun lay(done: List<DayItem>, m: Made) {
        val gone = done.places(); val ids = gone.map { it.id }.toSet()
        stopMinutes = stopMinutes.filterKeys { it in ids } + m.minutes; kept = (kept intersect ids) + m.kept; own = (own intersect ids) + m.own
        stops.clear(); stops += gone + m.plan.visits.map { it.place }; plan = m.plan.copy(items = done + m.plan.items)
    }
    /** Dove cercare: intorno a dove si parte, o vicino alle tappe confermate quando sono lontane, come in una gita. */
    private fun middle(r: DayRequest, stay: List<Place>): LatLon { val c = centre(r); return stay.map { it.pos }.minByOrNull { Geo.km(c, it) }?.takeIf { Geo.km(c, it) > 8 } ?: c }
    private fun mustOf(r: DayRequest): List<Place> {
        val l = wishes.filter { it.place != null && it.place.id in r.must && !it.done }.map { it.place!! }; val w = whole(r.day) ?: return l
        return l + listOfNotNull(wholeSpot(r.day, w)?.takeIf { s -> w.wish?.done != true && l.none { it.id == s.id } })
    }
    /** Nei giorni di trasferimento si visita la città di arrivo, dove si dorme. */
    private fun centre(r: DayRequest) = r.back?.takeIf { Geo.km(it, r.from) > if (landing(r.day)) 8.0 else 25.0 } ?: r.from

    /** I desideri del giorno più i luoghi trovati, senza quelli di altri giorni, quelli già visti e i desideri assegnati altrove. */
    private suspend fun candidates(r: DayRequest, must: List<Place>, busy: List<Place>, around: List<Place>, parks: Boolean = true): List<Place> {
        val wanted = wishes.filter { it.place != null && it.place.id in r.liked }.map { it.place!! }
        // Ciò che è prenotato per un altro giorno non si propone. Con il biglietto in mano nemmeno se non si sa dov'è.
        val taken = wishes.filter { it.kind == WishKind.DESIDERIO || it.kind == WishKind.PRENOTAZIONE }.mapNotNull { it.place } + must + busy; val been = seen; val no = skips
        val paid = paid()
        // Un parco costa una giornata: oltre un certo numero non se ne propongono altri.
        val full = !parks || taken.filter { it.fullDay }.distinctBy { it.wikidata ?: it.id }.size >= TripPlan.parkDays(trip?.days ?: 1)
        return withContext(Dispatchers.Default) { wanted.filter { w -> busy.none { it.id == w.id } } + TripPlan.sift(around).filter { c -> !(full && c.fullDay) && no.none { it.hits(c) } && paid.none { Match.score(it, c.name) >= .8 } && taken.none { Match.overlap(it, c) || Geo.km(it.pos, c.pos) < .15 && !Niche.has(c) && !Niche.has(it) } && been.none { it.same(c) } } }
    }

    /** Dove si ha già un biglietto. */
    private fun paid(): List<String> = tickets.filter { it.kind == TicketKind.EVENTO && it.date != null }.flatMap { listOf(it.name, it.from) }.filter { it.length >= 4 }.distinct()

    /** Sceglie le tappe, allunga le visite se avanza tempo e mette tutto in orario. Nullo se non c'è niente da vedere. */
    private suspend fun build(r: DayRequest, cands: List<Place>, must: List<Place>): Made? {
        val chosen = withContext(Dispatchers.Default) { planner.propose(cands, r, must) }; if (chosen.isEmpty()) return null
        val more = withContext(Dispatchers.Default) { planner.stretch(chosen, r) }
        val p = planner.schedule(chosen, r.copy(minutes = r.minutes + more), auto = true)
        // Con gli orari veri le visite più lunghe possono far saltare una tappa: allora si torna alla durata normale.
        if (more.isNotEmpty() && p.skipped.isNotEmpty()) return Made(planner.schedule(chosen, r, auto = true), emptyMap())
        return Made(p, more)
    }

    /** Le tappe degli altri giorni di questo viaggio, per non proporle due volte. */
    private suspend fun elsewhere(except: Set<LocalDate>): List<Place> {
        val pre = key("plan/"); val all = prefs.all.filterKeys { it.startsWith(pre) }; val open = if (day in except) emptyList() else stops.toList()
        return withContext(Dispatchers.Default) { all.filterKeys { k -> val d = k.substring(pre.length); d != day.toString() && except.none { it.toString() == d } }.values.flatMap(::stopsIn) } + open
    }
    private fun minutesIn(json: Any?): Map<String, Int> = try { JSONObject(json as String).optJSONObject("min")?.let { m -> m.keys().asSequence().associateWith { m.getInt(it) } }.orEmpty() } catch (_: RuntimeException) { emptyMap() } catch (_: JSONException) { emptyMap() }
    private fun stopsIn(json: Any?): List<Place> = try { JSONObject(json as String).optJSONArray("stops").objects().map(Place::fromJson) } catch (_: RuntimeException) { emptyList() } catch (_: JSONException) { emptyList() }

    /** Le tappe di ogni giorno, per mostrarle nell'elenco e per segnalare un luogo che compare due volte. */
    var outline by mutableStateOf<Map<LocalDate, List<Place>>>(emptyMap()); private set
    suspend fun readOutline() {
        val pre = key("plan/"); val all = prefs.all.filterKeys { it.startsWith(pre) }; val now = day to stops.toList(); val mine = day to kept
        val l = withContext(Dispatchers.Default) { all.mapNotNull { (k, v) -> dated(k.substring(pre.length))?.let { Triple(it, stopsIn(v), marksIn(v, "lock")) } } }
        outline = l.associate { it.first to it.second } + now; locks = l.associate { it.first to it.third } + mine
    }
    /** Le tappe bloccate di ogni giorno, per segnarle nell'elenco. */
    var locks by mutableStateOf<Map<LocalDate, Set<String>>>(emptyMap()); private set
    /** L'altro giorno in cui si va già in questo luogo. */
    fun alsoOn(p: Place): LocalDate? = if (wishOf(p)?.fixed == true) null else outline.entries.filter { it.key != day && it.key >= LocalDate.now(ZONE) }.sortedBy { it.key }.firstOrNull { (_, l) -> l.any { Match.overlap(it, p) } }?.key

    // ---------------------------------------------------------------- itinerario di tutto il viaggio
    class Making(val done: Int, val total: Int, val text: String)
    class MadeTrip(val days: Int, val places: Int, val whole: List<Pair<LocalDate, String>>, val free: List<LocalDate>, val homeless: List<LocalDate>, val guessed: Boolean, val stopped: String?, val redo: Boolean,
        /** I giorni al parco, e quanti negozi particolari; nullo se non li si è chiesti. */
        val parks: List<Pair<LocalDate, String>>? = null, val shops: Int? = null)
    var showMake by mutableStateOf(false)
    var making by mutableStateOf<Making?>(null); private set
    var made by mutableStateOf<MadeTrip?>(null)
    private var makeJob: Job? = null
    private var before by mutableStateOf<Map<String, String>?>(null)
    /** Vero dopo "Azzera i giorni", finché non si crea un nuovo itinerario. */
    var wiped by mutableStateOf(false); private set
    val canUndoMake get() = before != null
    /** Falso quando l'app non è sullo schermo: Android le toglie la rete dopo pochi secondi, quindi si aspetta. */
    var front = true

    fun saveTaste(t: Taste) {
        if (trip == null) return saveMemo(memo.copy(taste = t))
        trip = trip?.copy(taste = t); prefs.edit().putString(key("trip"), trip?.text()).apply()
    }
    /** I giorni ancora da vivere, e quali hanno già delle tappe. */
    fun daysLeft(): List<LocalDate> = trip?.let { t -> (0 until t.days).map { t.start.plusDays(it.toLong()) }.filter { it >= LocalDate.now(ZONE) } }.orEmpty()
    fun filled(d: LocalDate) = if (d == day) stops.isNotEmpty() || plan != null else prefs.getString(key("plan/$d"), null) != null
    /** Il giorno ha già orari e mezzi, e valgono ancora. */
    fun timed(d: LocalDate) = if (d == day) plan != null && !planStale else prefs.getString(key("plan/$d"), null)?.let { "\"items\":[{" in it && "\"stale\":true" !in it } == true
    /** I luoghi ci sono in tutti i giorni, ma in più d'uno mancano gli orari: un giro ricevuto da un amico, o un hotel cambiato. */
    fun untimed(): Boolean = daysLeft().let { l -> l.all(::filled) && l.count { !timed(it) } > 1 }

    private fun bases(): List<TripPlan.Base> {
        val s = spread()?.days.orEmpty().associateBy { it.date }; val l = beds
        return daysLeft().mapNotNull { d ->
            val bed = Nights.lodging(l, d).takeIf { d != trip?.end } ?: Nights.lodging(l, d.minusDays(1)) ?: return@mapNotNull null
            val woke = Nights.lodging(l, d.minusDays(1)); val x = s[d]
            TripPlan.Base(d, bed.pos, x != null && x.fixed.isEmpty() && x.wishes.isEmpty() && ridesOf(d).isEmpty() && d != trip?.start && d != trip?.end && woke != null && Geo.km(woke.pos, bed.pos) < 3)
        }
    }
    /** Le gite che l'itinerario farebbe: nome e giorno. */
    fun outings(): Map<LocalDate, Stopover> = TripPlan.outings(bases(), beds.map { it.pos }, wishes.mapNotNull { it.place?.pos })

    /** Riempie i giorni del viaggio uno alla volta, senza ripetere luoghi. [redo]: rifà anche quelli già pronti. */
    fun makeTrip(redo: Boolean) {
        val t = trip ?: return; if (making != null) return
        if (!online) { message = "Per preparare l'itinerario serve internet."; return }
        planJob?.cancel(); planning = false; planError = null; saveDay(); made = null
        val todo = daysLeft().filter { redo || !timed(it) }
        // Chi ha già scelto dove andare trova solo orari e mezzi: le tappe non si toccano.
        // Dopo un azzeramento le tappe rimaste sono solo quelle bloccate, e il resto del giorno va riempito.
        val chosen = if (redo || wiped) emptySet() else todo.filter(::filled).toSet()
        if (todo.isEmpty()) { message = "Tutti i giorni hanno già un programma. Scegli \"Rifai tutti\" per cambiarli."; return }
        // Dopo un azzeramento si deve poter tornare ai giorni di prima, non a quelli vuoti.
        val now = days(); if (!wiped || now != bare) before = now
        wiped = false
        making = Making(0, todo.size, "Cerco i luoghi migliori…"); val box = active.id
        makeJob = viewModelScope.launch {
            var done = 0; var count = 0; var shops = 0; var guessed = false; var stopped: String? = null; val rides = mutableListOf<Pair<LocalDate, String>>()
            val taken = mutableListOf<Pair<LocalDate, String>>(); val free = mutableListOf<LocalDate>(); val homeless = mutableListOf<LocalDate>()
            try {
                findEntries(); entryJob?.join()
                // Le tappe bloccate restano nel loro giorno, e negli altri non si ripropongono.
                val was = (todo.toSet() - chosen).associateWith(::sheet); val used = (elsewhere(was.keys) + was.values.flatMap { it.firm }).toMutableList(); val homes = beds; val bases = bases(); val trips = if (t.taste.outings) outings() else emptyMap()
                val around = HashMap<LatLon, List<Place>>()
                val parks = if (t.taste.parks) parkDays(t.taste, bases, trips.keys + chosen + was.filterValues { it.firm.isNotEmpty() }.keys + bases.map { it.date }.filter { it !in todo }, used) else emptyMap()
                for ((n, d) in todo.withIndex()) {
                    val base = bases.firstOrNull { it.date == d }
                    val known = base != null || stay(d) != null
                    val at = base?.let { Nights.lodging(homes, d)?.name ?: Nights.lodging(homes, d.minusDays(1))?.name }; val out = trips[d].takeIf { was[d]?.firm?.isEmpty() == true }
                    making = Making(n, todo.size, d.format(java.time.format.DateTimeFormatter.ofPattern("EEEE d MMMM", java.util.Locale.ITALIAN)) + (out?.let { ": gita a ${it.name}" } ?: parks[d]?.let { ": ${it.name}" } ?: at?.let { ": $it" } ?: ""))
                    if (!known) { homeless += d; continue }
                    var result: Made? = null; var tries = 0
                    while (true) {
                        while (!front || !online) delay(400)
                        rideError = null
                        try {
                            result = was[d]?.let { makeDay(d, t.taste, used, out, around, bases.count { b -> base != null && Geo.km(b.pos, base.pos) < 3 }, it, parks[d]) } ?: if (d in chosen) timeDay(d, t.taste) else null
                            // Gli orari mancano perché la rete è caduta a metà: il giorno si rifà.
                            if (rideError == null || front && online || ++tries >= 3) break
                        } catch (e: ServiceException) { if (++tries >= 3) throw e; delay(4000L * tries) }
                    }
                    if (rideError != null) guessed = true
                    val r = result
                    val block = whole(d); if (block != null) taken += d to block.name
                    if (r == null) { if (block == null) free += d; continue }
                    put(d, r); val l = r.plan.visits.map { it.place }; used += l; if (l.isEmpty()) free += d else done++; count += l.count { it.cat != Cat.SERVIZI && !Niche.has(it) }; shops += l.count(Niche::has); if (block == null) l.filter { it.fullDay }.forEach { rides += d to it.name }
                }
            } catch (e: IOException) { stopped = e.message }
            catch (_: JSONException) { stopped = "Un servizio ha risposto in modo sbagliato." }
            finally {
                // Se intanto si è aperto un altro viaggio, il risultato non lo riguarda.
                if (!erasing && active.id == box) { made = MadeTrip(done, count, taken, free, homeless, guessed, stopped ?: if (isActive) null else "Hai interrotto.", redo, rides.takeIf { t.taste.parks }, shops.takeIf { t.taste.niche }); making = null; rideError = null; alarms() }
            }
        }
    }
    fun stopMaking() { makeJob?.cancel() }

    /** Riempie un giorno. Di quello che c'era restano le tappe bloccate e, se è oggi, la parte già vissuta. */
    private suspend fun makeDay(d: LocalDate, taste: Taste, used: List<Place>, out: Stopover?, around: HashMap<LatLon, List<Place>>, nights: Int, was: Sheet, park: Place? = null): Made? {
        val bed = stay(d); val rainy = bed != null && d <= LocalDate.now(ZONE).plusDays(10) && sky(bed.pos, d)?.rainy == true
        val times = was.minutes.filterKeys { it in was.own && it in was.kept }
        val block = findWhole(d); val (done, ask) = rest(request(d, rainy, wishMinutes() + times).copy(taste = taste), null, was.plan, was.stops)
        val gone = done.places(); val ids = gone.map { it.id }.toSet(); val due = mustOf(ask).filter { it.id !in ids }
        val stay = was.firm.filter { s -> s.id !in ids && due.none { it.id == s.id || Match.overlap(it, s) } }; val must = due + stay
        val r = ask.copy(kept = stay.map { it.id }.toSet(), total = if (gone.isEmpty()) null else maxOf(planner.usual(ask) - gone.size, stay.size, 1), shops = used.filter(Niche::has).mapNotNull { it.description }.toSet())
        fun after(m: Made) = Made(m.plan.copy(items = done + m.plan.items), was.minutes.filterKeys { it in ids } + m.minutes + times, was.kept intersect (ids + r.kept), was.own intersect (ids + r.kept))
        // Se non c'è altro da mettere resta il rientro, o il percorso dall'aeroporto.
        suspend fun bare() = if (ids.isNotEmpty()) after(Made(planner.schedule(emptyList(), r, auto = false), emptyMap())) else if (landing(d)) transfer(r) else null
        // Giorno bloccato: solo l'impegno con i suoi mezzi. Se non si sa dov'è, resta libero e lo si dice.
        if (r.whole) return if (block == null && must.isEmpty()) null else build(r, emptyList(), must)?.let(::after) ?: bare()
        if (must.isEmpty() && r.start >= r.end.minusMinutes(60)) return bare()
        // Il giorno del parco è tutto suo: ci si resta fino all'ora di tornare, e si pranza lì.
        if (park != null && must.isEmpty() && gone.isEmpty()) {
            val x = r.copy(whole = true, lunch = false, kept = setOf(park.id)); val long = mapOf(park.id to Whole.minutes(x, park, emptyList(), null))
            build(x.copy(minutes = x.minutes + long), emptyList(), listOf(park))?.let { return after(Made(it.plan, it.minutes + long)) }
        }
        val c = out?.pos ?: middle(r, stay); val list = around.getOrPut(c) { sightsAt(c, out != null || c != centre(r), nights, taste.cats).also(::save) }; pools[d] = list
        val made = build(r, candidates(r, must, used, list, parks = false), must)?.let(::after) ?: return bare()
        return if (out == null) made else Made(made.plan.copy(notes = listOf("Gita a ${out.name}: ${out.why}.") + made.plan.notes), made.minutes, made.kept, made.own)
    }
    /** Il giorno ha già le sue tappe: si aggiungono solo le prenotazioni che mancano e si mette tutto in orario. */
    private suspend fun timeDay(d: LocalDate, taste: Taste): Made? {
        val was = sheet(d); findWhole(d)
        val (done, r) = rest(request(d, false, wishMinutes() + was.minutes).copy(taste = taste), null, was.plan, was.stops); val gone = done.places()
        val more = mustOf(r).filter { m -> was.stops.none { it.id == m.id } }; val l = was.stops.filter { p -> gone.none { it.id == p.id } && more.none { Match.overlap(it, p) } }
        val list = if (more.isEmpty()) l else withContext(Dispatchers.Default) { planner.order(l + more, r) }
        if (list.isEmpty() && gone.isEmpty()) return if (landing(d)) transfer(r) else null
        return Made(planner.schedule(list, r, auto = false).let { it.copy(items = done + it.items) }, was.minutes, was.kept, was.own)
    }
    private suspend fun transfer(r: DayRequest) = planner.schedule(emptyList(), r, auto = false).takeIf { it.items.isNotEmpty() }?.let { Made(it, emptyMap()) }

    private fun put(d: LocalDate, m: Made) {
        val l = m.plan.visits.map { it.place }
        if (d == day) { blank(m.plan); stopMinutes = m.minutes; stops += l; kept = m.kept; own = m.own; planError = null; saveDay() }
        else prefs.edit().putString(key("plan/$d"), dayJson(d, l, m.minutes, m.plan, false, m.kept, m.own)).apply()
    }
    /** Un giorno com'è salvato, o com'è adesso se è quello aperto. */
    private class Sheet(val stops: List<Place> = emptyList(), val minutes: Map<String, Int> = emptyMap(), val kept: Set<String> = emptySet(), val own: Set<String> = emptySet(), val plan: DayPlan? = null) { val firm get() = stops.filter { it.id in kept } }
    private fun sheet(d: LocalDate): Sheet = if (d == day) Sheet(stops.toList(), stopMinutes, kept, own, plan) else prefs.getString(key("plan/$d"), null)?.let { Sheet(stopsIn(it), minutesIn(it), marksIn(it, "lock"), marksIn(it, "own"), SavedDays.read(it)?.plan) } ?: Sheet()
    /** I giorni da oggi in poi con delle tappe bloccate. */
    private fun firmDays(): Map<LocalDate, Sheet> {
        val pre = key("plan/"); val now = LocalDate.now(ZONE)
        return (prefs.all.filter { (k, v) -> k.startsWith(pre) && v is String && "\"lock\":[" in v }.keys.mapNotNull { dated(it.substring(pre.length)) } + day).distinct().filter { it >= now }.associateWith(::sheet).filterValues { it.firm.isNotEmpty() }
    }
    fun lockedAhead(): Int = firmDays().values.sumOf { it.firm.size }
    private fun dated(s: String): LocalDate? = try { LocalDate.parse(s) } catch (_: java.time.DateTimeException) { null }
    private fun marksIn(json: Any?, k: String): Set<String> = try { JSONObject(json as String).optJSONArray(k)?.let { a -> (0 until a.length()).map(a::getString).toSet() }.orEmpty() } catch (_: RuntimeException) { emptySet() } catch (_: JSONException) { emptySet() }

    /** I programmi salvati di questo viaggio, così come sono scritti sul telefono. */
    private fun days(): Map<String, String> { val pre = key("plan/"); return prefs.all.filterKeys { it.startsWith(pre) }.mapValues { it.value as String } }

    /** Svuota i giorni del viaggio aperto, da oggi in poi: quelli già vissuti restano. Alloggi, prenotazioni, desideri, biglietti, gusti, orari e impostazioni non si toccano. Le tappe bloccate vanno via solo con [all]. */
    fun resetDays(all: Boolean = false) {
        if (making != null) { message = "Sto preparando l'itinerario: prima interrompilo."; return }
        planJob?.cancel(); planning = false; saveDay(); before = days(); wiped = true
        val today = LocalDate.now(ZONE); val pre = key("plan/"); val stay = if (all) emptyMap() else firmDays()
        prefs.edit().apply {
            before!!.keys.filter { it.substring(pre.length) >= today.toString() }.forEach(::remove)
            stay.forEach { (d, s) -> putString("$pre$d", dayJson(d, s.firm, s.minutes.filterKeys { it in s.own && it in s.kept }, null, false, s.kept, s.own)) }
        }.commit()
        shown.clear(); made = null; outline = emptyMap()
        if (day >= today) { blank(); planError = null; prefs.getString("$pre$day", null)?.let(::readDay); saveDay() }
        bare = days()
    }
    /** I giorni subito dopo l'azzeramento: vuoti, o con le sole tappe bloccate. */
    private var bare: Map<String, String> = emptyMap()
    /** I giorni da oggi in poi che hanno già qualcosa. */
    fun daysAhead(): Int { val pre = key("plan/"); val now = LocalDate.now(ZONE).toString(); return (prefs.all.keys.filter { it.startsWith(pre) }.map { it.substring(pre.length) } + listOfNotNull(day.toString().takeIf { plan != null || stops.isNotEmpty() })).filter { it >= now }.distinct().size }

    /** Rimette i giorni com'erano prima dell'ultimo itinerario o dell'azzeramento. */
    fun undoMake() {
        val old = before ?: return; if (making != null) return; val pre = key("plan/"); planJob?.cancel(); planning = false
        prefs.edit().apply { prefs.all.keys.filter { it.startsWith(pre) }.forEach(::remove); old.forEach { (k, v) -> putString(k, v) } }.commit()
        before = null; wiped = false; made = null; blank(); planError = null
        old["$pre$day"]?.let(::readDay); saveDay(); message = "Ho rimesso i giorni com'erano."
    }

    /** Le prenotazioni del giorno ci sono sempre, anche se sono arrivate dopo le tappe. */
    fun computeDay(reorder: Boolean) = edit(reorder) {
        if (whole(day) == null) for (p in wishes.filter { it.kind == WishKind.PRENOTAZIONE && it.date == day && !it.done }.mapNotNull { it.place }) if (stops.none { it.id == p.id }) { stops.removeAll { Match.overlap(it, p) }; stops.add(p) }
    }

    /** Cambia le tappe e ricalcola; se gli orari non arrivano rimette tutto com'era. Di oggi si rifà solo ciò che deve ancora cominciare; [again]: la tappa in programma a cui non si è ancora andati. [done] si fa solo se è andata bene. */
    private fun edit(reorder: Boolean = false, again: String? = null, done: () -> Unit = {}, change: () -> Unit) {
        if (blocked()) return
        val before = stops.toList(); val minutes = stopMinutes; val locks = kept; val mine = own
        change()
        if (stops.isEmpty() && landing()) return runPlan { transferOnly(request()); done() }
        if (stops.isEmpty()) { planJob?.cancel(); planning = false; blank(); saveDay(); done(); return }
        runPlan {
            val (past, r) = rest(request(), again); val gone = past.places(); val todo = stops.filter { s -> gone.none { it.id == s.id } }
            val list = if (reorder) withContext(Dispatchers.Default) { planner.order(todo, r) } else todo
            val p = planner.schedule(list, r, auto = false)
            rideError?.let { if (plan != null) { stops.clear(); stops += before; stopMinutes = minutes; kept = locks; own = mine; throw ServiceException("$it Ho tenuto il programma di prima.") } }
            stops.clear(); stops += gone + list; plan = p.copy(items = past + p.items); done()
        }
    }

    private fun runPlan(block: suspend () -> Unit) {
        planJob?.cancel()
        planJob = viewModelScope.launch {
            planning = true; planError = null; rideError = null
            try { block(); planStale = false; planError = rideError; saveDay() } catch (e: IOException) { planError = e.message }
            planning = false
        }
    }

    private fun saveDay() {
        val o = dayText()
        prefs.edit().putString(key("dayplan"), o).apply { if (stops.isEmpty() && plan == null) remove(key("plan/$day")) else putString(key("plan/$day"), o) }.apply(); alarms()
    }
    private fun dayJson(day: LocalDate, stops: List<Place>, minutes: Map<String, Int>, plan: DayPlan?, stale: Boolean, kept: Set<String> = emptySet(), own: Set<String> = emptySet()): String {
        fun marks(s: Set<String>) = stops.map { it.id }.filter { it in s }.takeIf { it.isNotEmpty() }?.let { JSONArray(it) }
        return JSONObject().put("day", day.toString()).put("start", dayStart.toString()).put("end", dayEnd.toString()).put("pace", pace.name).put("stale", stale)
            .put("stops", JSONArray(stops.map { it.toJson() })).put("min", JSONObject(minutes)).put("items", SavedDays.items(plan)).putOpt("lock", marks(kept)).putOpt("own", marks(own))
            .put("notes", JSONArray(plan?.notes.orEmpty())).put("skipped", JSONArray(plan?.skipped.orEmpty())).putOpt("zone", plan?.zone?.id).toString()
    }

    /** Riapre il giorno che si guardava oppure oggi, sempre con il suo programma: un giorno aperto senza leggerlo si salverebbe vuoto. */
    private fun restoreDay() {
        val last = prefs.getString(key("dayplan"), null); val now = LocalDate.now(ZONE)
        // I giorni del viaggio restano anche dopo: sono il ricordo del giro. Quelli fuori dalle date, passati, non servono più.
        if (last != null) {
            val t = loadTrip(); val limit = now.minusDays(1).toString()
            prefs.all.keys.filter { k -> k.startsWith(key("plan/")) && k.substring(key("plan/").length).let { it < limit && (t == null || it < t.start.toString() || it > t.end.toString()) } }.let { old -> if (old.isNotEmpty()) prefs.edit().apply { old.forEach(::remove) }.apply() }
        }
        val (d, text) = SavedDays.reopen(last, now) { prefs.getString(key("plan/$it"), null) }
        day = d; text?.let(::readDay)
    }
    private class Leaf(val start: LocalTime, val end: LocalTime, val pace: Pace, val stops: List<Place>, val minutes: Map<String, Int>, val plan: DayPlan?, val stale: Boolean)
    /** Un giorno salvato; nullo se non si legge tutto. */
    private fun leaf(json: String): Leaf? = try {
        val o = JSONObject(json)
        Leaf(LocalTime.parse(o.getString("start")), LocalTime.parse(o.getString("end")), Pace.valueOf(o.getString("pace")), o.optJSONArray("stops").objects().map { Place.fromJson(it) },
            o.optJSONObject("min")?.let { m -> m.keys().asSequence().associateWith { m.getInt(it) } }.orEmpty(), SavedDays.plan(o), o.optBoolean("stale"))
    } catch (_: RuntimeException) { null } catch (_: JSONException) { null }
    private fun readDay(json: String) {
        val l = leaf(json); blank(l?.plan); if (l == null) return
        dayStart = l.start; dayEnd = l.end; pace = l.pace; stops += l.stops; stopMinutes = l.minutes; kept = marksIn(json, "lock"); own = marksIn(json, "own"); planStale = l.stale
    }

    // ---------------------------------------------------------------- desideri e importazione
    private fun loadWishes(): List<Wish> = try { Wish.list(prefs.getString(key("wishes"), null)) } catch (_: RuntimeException) { emptyList() } catch (_: JSONException) { emptyList() }
    var wishes by mutableStateOf(loadWishes()); private set
    var showImport by mutableStateOf(false)
    /** Il punto di raccolta delle prenotazioni. */
    var showAdd by mutableStateOf(false)
    var importMaps = false
    var showJourney by mutableStateOf(false)
    /** Dati letti e in attesa di conferma. */
    var review by mutableStateOf<Review?>(null); private set
    var reading by mutableStateOf<String?>(null); private set
    var readError by mutableStateOf<String?>(null)
    private var readJob: Job? = null

    data class Row<T>(val item: T, val hit: Finder.Hit?, val on: Boolean = true)
    data class Review(val draft: Draft, val hotels: List<Row<Draft.Hotel>>, val items: List<Row<Draft.Item>>, val useTrip: Boolean, val busy: Boolean)

    private fun storeWishes(l: List<Wish>) { wishes = l; prefs.edit().putString(key("wishes"), JSONArray(l.map { it.toJson() }).toString()).apply(); alarms() }
    fun saveWish(w: Wish) {
        val before = wishes.firstOrNull { it.id == w.id }
        storeWishes(if (before != null) wishes.map { if (it.id == w.id) w else it } else wishes + w)
        // "Già visto" tra i desideri e i posti visti dicono la stessa cosa.
        val p = w.place ?: return
        if (w.done && seenOf(p) == null) see(p) else if (!w.done && before?.done == true) seenOf(p)?.let(::unsee)
    }
    fun removeWish(w: Wish) { storeWishes(wishes.filter { it.id != w.id }); w.place?.let { p -> if (isStop(p)) { stops.removeAll { it.id == p.id }; changed() } } }
    fun wishOf(p: Place) = wishes.firstOrNull { it.place?.id == p.id }
    fun toggleWish(p: Place) { val w = wishOf(p); if (w != null) removeWish(w) else saveWish(Wish(newId(), p.name, p)) }
    fun placeWish(w: Wish, s: Spot) { val id = "wish/${w.id}"; saveWish(w.copy(name = if (w.name.startsWith("Post ")) s.name else w.name, place = (w.place ?: Place(id, s.name, "", Cat.ATTRAZIONE, s.pos)).copy(id = id, name = s.name, pos = s.pos))); completeWishes() }
    private fun newId() = java.util.UUID.randomUUID().toString()

    // --- Posti visti e medaglie: valgono per tutti i viaggi e restano se un viaggio si elimina
    var seen by mutableStateOf<List<SeenPlace>>(emptyList()); private set
    /** Regioni aggiunte (vero) o tolte (falso) a mano. */
    var seenRegions by mutableStateOf<Map<String, Boolean>>(emptyMap()); private set
    var album by mutableStateOf<Album?>(null); private set
    var showMedals by mutableStateOf(false)
    var seenAuto by mutableStateOf(prefs.getBoolean("seenauto", true)); private set
    /** Il messaggio che si può annullare, con cosa fare. */
    var undo: Pair<String, () -> Unit>? = null; private set
    private var albumJob: Job? = null
    /** L'ultima posizione vera ricevuta dal telefono. */
    private var fix: Location? = null
    private fun loadSeen() { seen = Album.places(prefs.getString(SeenPlace.KEY, null)); seenRegions = Album.byHand(prefs.getString(SeenPlace.REGIONS, null)) }
    init {
        loadSeen()
        // La prima volta entrano i desideri già segnati come visti, di tutti i viaggi.
        if (!prefs.contains(SeenPlace.KEY)) {
            val old = boxes.flatMap { b -> try { Wish.list(prefs.getString(key("wishes", b.id), null)) } catch (_: RuntimeException) { emptyList() } catch (_: JSONException) { emptyList() } }.filter { it.done }.mapNotNull { it.place }
            val l = ArrayList<SeenPlace>(); old.forEach { p -> if (l.none { it.same(p) }) l += SeenPlace.of(p, null) }; if (l.isNotEmpty()) storeSeen(l)
        }
        recount()
    }
    private fun storeSeen(l: List<SeenPlace>, r: Map<String, Boolean> = seenRegions) { seen = l; seenRegions = r; prefs.edit().putString(SeenPlace.KEY, SeenPlace.json(l)).putString(SeenPlace.REGIONS, SeenPlace.json(r)).apply() }
    /** Rifà i conti. Con [note] lo dice, e se è arrivata una medaglia la annuncia. */
    private fun recount(note: String? = null, back: (() -> Unit)? = null) {
        val l = seen; val r = seenRegions; val old = album
        albumJob?.cancel()
        albumJob = viewModelScope.launch {
            val a = withContext(Dispatchers.Default) { Album.of(l, r) }; album = a
            if (note == null) return@launch
            val won = old?.let { o -> a.medals.zip(o.medals).firstOrNull { (x, y) -> x.level > y.level }?.first }
            val text = (note + if (won != null) " 🏅 ${won.name}: ${won.rank!!.lowercase()}!" else "").trim()
            undo = back?.let { text to it }; message = text
        }
    }
    fun seenOf(p: Place): SeenPlace? = seen.firstOrNull { it.same(p) }
    private fun see(p: Place, day: LocalDate? = LocalDate.now(p.pos.zone), note: String = "Segnato tra i posti visti.") {
        val s = SeenPlace.of(p, day)
        viewModelScope.launch {
            val r = withContext(Dispatchers.Default) { Atlas.land(p.pos) }; if (seenOf(p) != null) return@launch
            // Un posto nuovo riporta la sua regione, anche se era stata tolta a mano.
            storeSeen(listOf(s) + seen, if (r != null && seenRegions[r.id] == false) seenRegions - r.id else seenRegions)
            refuse(p.id, false); recount(note) { unsee(s) }
        }
    }
    fun unsee(s: SeenPlace) {
        storeSeen(seen.filter { it.id != s.id }); refuse(s.id, true); recount()
        wishes.firstOrNull { it.done && it.place?.let(s::same) == true }?.let { w -> storeWishes(wishes.map { if (it.id == w.id) w.copy(done = false) else it }) }
    }
    fun toggleSeen(p: Place) {
        val s = seenOf(p); if (s != null) return unsee(s)
        wishOf(p)?.let { w -> storeWishes(wishes.map { if (it.id == w.id) w.copy(done = true) else it }) }; see(p)
    }
    /** Un posto visitato in passato, senza sapere quando. */
    fun addSeen(s: Spot) = see(Place("mano/${newId()}", s.name, "", Cat.ATTRAZIONE, s.pos), null, "${s.name}: aggiunto ai posti visti.")
    fun markRegion(r: Region, on: Boolean) {
        val fromPlace = album?.regionOf?.values?.any { it?.id == r.id } == true
        storeSeen(seen, if (on == fromPlace) seenRegions - r.id else seenRegions + (r.id to on)); recount("")
    }
    fun chooseSeenAuto(on: Boolean) { seenAuto = on; prefs.edit().putBoolean("seenauto", on).apply() }
    /** Un posto tolto dall'utente non si risegna da solo passandoci davanti. */
    private fun refuse(id: String, on: Boolean) { val l = prefs.getStringSet("seenno", null).orEmpty(); prefs.edit().putStringSet("seenno", if (on) l + id else l - id).apply() }


    private fun arrived() {
        val l = fix ?: return
        if (!seenAuto || !keepPosition || !setupDone || android.os.SystemClock.elapsedRealtimeNanos() - l.elapsedRealtimeNanos > 3 * 60_000_000_000L) return
        if (!l.hasAccuracy() || !Arrival.still(l.accuracy, if (l.hasSpeed()) l.speed else null)) return
        val at = LatLon(l.latitude, l.longitude); val mine = stops + wishes.mapNotNull { it.place }; val around = found.toList(); val no = prefs.getStringSet("seenno", null).orEmpty()
        viewModelScope.launch {
            val (p, r) = withContext(Dispatchers.Default) { Arrival.place(at, mine, around) to Arrival.region(at) }
            if (p != null && seenOf(p) == null && p.id !in no) { wishOf(p)?.let { w -> storeWishes(wishes.map { if (it.id == w.id) w.copy(done = true) else it }) }; see(p, note = "📍 Sei qui: ${p.name}. Segnato tra i posti visti."); return@launch }
            val a = album ?: return@launch
            if (r != null && r.id !in a.regions && r.id !in seenRegions) { storeSeen(seen, seenRegions + (r.id to true)); recount("🚩 ${r.name}: regione segnata tra quelle viste.") { storeSeen(seen, seenRegions + (r.id to false)); recount() } }
        }
    }

    fun spread(): Spread.Result? = trip?.let { Spread.of(it, beds, wishes, pace.stops, tickets) }

    /** Apre un giorno del viaggio con le sue prenotazioni e i desideri assegnati, e calcola orari e mezzi. */
    fun openDay(d: Spread.Day) {
        chooseDay(d.date)
        val bed = d.bed ?: Nights.lodging(beds, d.date.minusDays(1))
        if (bed != null && !(here.gps && d.date == LocalDate.now(ZONE)) && Geo.km(here.pos, bed.pos) > 60) chooseHere(Spot(bed.name, bed.pos))
        if (plan != null || stops.isNotEmpty()) return
        val l = (d.fixed.filter { it.kind != WishKind.ARRIVO } + d.wishes).mapNotNull { it.place }
        if (l.isEmpty() && !landing()) return
        stops += l; saveDay(); if (online) computeDay(reorder = true)
    }

    /** Testo o file arrivato da fuori: una copia del viaggio, una mail di conferma o un luogo di Google Maps. */
    fun receive(text: String) {
        readError = null
        if (Tip.isTip(text)) { reading = null; tip = Tip.read(text); if (tip == null) readError = "Il luogo che ti hanno mandato non si legge: fattelo rimandare." else showImport = false; return }
        if (Invite.isInvite(text)) { reading = null; invite = Invite.read(text); if (invite == null) readError = "Questo invito non si legge. Fattelo rimandare, e controlla di avere l'ultima versione dell'app." else showImport = false; return }
        if (SharedTour.isTour(text)) { reading = null; gift = SharedTour.read(text); if (gift == null) readError = "Il giro che ti hanno mandato non si legge: fattelo rimandare." else showImport = false; return }
        if (Backup.isBackup(text)) { reading = null; pendingBackup = Backup.read(text); if (pendingBackup == null) readError = "La copia del viaggio è rovinata: non posso usarla." else showImport = false; return }
        val raw = Mime.looksRaw(text); val mail = if (text.length < 60) null else Bookings.text(text, trip, home = home, dest = tripCodes())
        if (mail != null && take(mail)) return
        if (raw) { readError = mail?.problems?.firstOrNull() ?: "In questa mail non riconosco una prenotazione. Aggiungila a mano."; return }
        val map = MapsList.find(text)
        if (map != null && text.length < 1500) return openMapsLink(text, map)
        readError = if (text.isBlank()) "Non ho trovato testo da leggere." else "Qui non riconosco una prenotazione. Se è un luogo, condividilo da Google Maps."
    }

    // --- Google Maps
    /** Liste trovate nel file scaricato da Google: l'utente sceglie quali importare. */
    var mapLists by mutableStateOf<Map<String, List<MapsList.Entry>>>(emptyMap())
    fun importList(l: List<MapsList.Entry>) { mapLists = emptyMap(); startReview(MapsList.draft(l)) }

    private fun openMapsLink(text: String, link: String) {
        readJob?.cancel(); reading = "Apro il link di Google Maps…"
        readJob = viewModelScope.launch {
            try {
                val url = if (MapsList.follow(link)) http.follow(link) else link
                val e = if (MapsList.isList(url)) null else MapsList.shared(text, url)
                reading = null
                if (MapsList.isList(url)) readError = "Questo è il link di una lista intera e Google non lo fa leggere alle altre app. Scarica le tue liste da Google (qui sotto, \"Liste di Google Maps\") oppure condividi un luogo per volta."
                else if (e == null) readError = "Da questo link non ricavo il luogo. Aprilo in Google Maps, tocca il luogo e condividilo da lì."
                else startReview(MapsList.draft(listOf(e)))
            } catch (e: IOException) { readError = e.message } finally { reading = null }
        }
    }

    private fun fileName(uri: android.net.Uri): String = try { getApplication<Application>().contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null } } catch (_: RuntimeException) { null } ?: "Lista"
    /** Le liste di Google Maps in un file CSV, in un GeoJSON o in tutto l'archivio di Takeout. */
    private fun readLists(uri: android.net.Uri): Map<String, List<MapsList.Entry>> {
        val out = LinkedHashMap<String, List<MapsList.Entry>>(); val limit = 8 * 1024 * 1024
        fun java.io.InputStream.text(): String? { val o = java.io.ByteArrayOutputStream(); val b = ByteArray(65536); while (true) { val n = read(b); if (n < 0) return o.toString("UTF-8"); o.write(b, 0, n); if (o.size() > limit) return null } }
        fun add(name: String, s: String?) { val l = s?.let { (if (it.trimStart().startsWith("{")) MapsList.geojson(it) else MapsList.csv(it)) }; if (!l.isNullOrEmpty()) out[MapsList.title(name)] = l }
        (getApplication<Application>().contentResolver.openInputStream(uri) ?: return out).buffered().use { s ->
            s.mark(4); val zip = s.read() == 0x50 && s.read() == 0x4b; s.reset()
            if (!zip) { add(fileName(uri), s.text()); return out }
            val z = java.util.zip.ZipInputStream(s); var n = 0
            while (n < 200) { val e = z.nextEntry ?: break; val f = e.name.lowercase(); if (e.isDirectory || !(f.endsWith(".csv") || f.endsWith(".json") && Regex("saved|salvat|luoghi").containsMatchIn(f))) continue; n++; add(e.name, z.text()) }
        }
        return out
    }

    /** Il file arriva da un'altra app: può essere rovinato, o l'app che lo dà può rispondere male. Allora vale come non letto, e questa non si chiude. */
    private suspend fun <T> outside(read: () -> T): T? = withContext(Dispatchers.IO) { try { read() } catch (_: IOException) { null } catch (_: JSONException) { null } catch (_: RuntimeException) { null } }

    fun openFile(uri: android.net.Uri) {
        readJob?.cancel(); readError = null
        readJob = viewModelScope.launch {
            reading = "Leggo il file…"
            // PDF e file wallet sono biglietti, qualunque strada abbiano fatto per arrivare qui.
            val head = outside { getApplication<Application>().contentResolver.openInputStream(uri)?.use { s -> ByteArray(4).also { s.read(it) }.toString(Charsets.ISO_8859_1) } }
            if (head == "%PDF" || fileName(uri).endsWith(".pkpass", true) || getApplication<Application>().contentResolver.getType(uri) == "application/vnd.apple.pkpass") { reading = null; showImport = false; return@launch openTickets(listOf(uri)) }
            val lists = outside { readLists(uri) }.orEmpty()
            if (lists.isNotEmpty()) { reading = null; if (lists.size == 1) startReview(MapsList.draft(lists.values.first())) else mapLists = lists; return@launch }
            val text = outside { readFile(uri) }
            reading = null
            if (text == null) readError = "Non riesco a leggere questo file. Vanno bene le liste di Google Maps (.csv o .zip), una mail salvata o un biglietto in PDF." else receive(text)
        }
    }
    private fun readFile(uri: android.net.Uri): String? {
        val limit = 25 * 1024 * 1024
        fun java.io.InputStream.capped(): ByteArray? { val out = java.io.ByteArrayOutputStream(); val b = ByteArray(65536); while (true) { val n = read(b); if (n < 0) return out.toByteArray(); out.write(b, 0, n); if (out.size() > limit) return null } }
        val input = (getApplication<Application>().contentResolver.openInputStream(uri) ?: return null).buffered()
        input.use { s ->
            s.mark(4); val zip = s.read() == 0x50 && s.read() == 0x4b; s.reset()
            if (!zip) return s.capped()?.let { b -> if (Sealed.closed(b)) Sealed.open(b) else b }?.toString(Charsets.UTF_8)
            // Un archivio che non contiene liste di Google Maps non serve.
            return null
        }
    }

    // --- Casella di posta
    /** Indirizzo collegato: c'è solo se l'utente ha scelto di ricordarlo. */
    var mailUser by mutableStateOf(prefs.getString("mail_user", null)?.takeIf { mailSecret.load() != null }); private set
    @Volatile private var imap: Imap? = null

    fun forgetMail() { stopReading(); prefs.edit().remove("mail_user").remove("mail_host").remove("mail_pass").apply(); mailUser = null }
    fun stopReading() { readJob?.cancel(); reading = null; imap?.let { b -> kotlin.concurrent.thread { b.close() } } }
    fun searchSavedMail() { val u = mailUser ?: return; val p = mailSecret.load(); val h = prefs.getString("mail_host", null); if (p == null || h == null) forgetMail() else searchMail(u, p, h, true) }

    /** Entra nella casella in sola lettura, legge le conferme sul telefono e le mostra da controllare. */
    fun searchMail(user: String, password: String, host: String, remember: Boolean) {
        stopReading(); readError = null
        readJob = viewModelScope.launch {
            val me = coroutineContext[Job]; reading = "Mi collego a $host…"
            try {
                // Google mostra la password per le app a gruppi di quattro lettere, ma gli spazi non ne fanno parte.
                val pass = if (host == "imap.gmail.com") password.filterNot { it.isWhitespace() } else password
                val mails = withContext(Dispatchers.IO) {
                    try {
                        // Per iCloud il nome utente è di solito la parte prima della chiocciola.
                        val names = if (host == "imap.mail.me.com") listOf(user.substringBefore('@'), user) else listOf(user)
                        fun enter(name: String): Imap { val b = Imap.open(host); imap = b; try { ensureActive(); b.login(name, pass); return b } catch (e: Exception) { b.close(); throw e } }
                        val b = try { enter(names[0]) } catch (e: MailException) { if (names.size < 2 || !e.refused) throw e else enter(names[1]) }
                        b.use {
                            if (remember && isActive) { mailSecret.save(pass); prefs.edit().putString("mail_user", user).putString("mail_host", host).apply() }
                            launch(Dispatchers.Main) { reading = "Cerco le conferme nella posta…"; if (remember) mailUser = user }
                            it.bookings(LocalDate.now().minusMonths(13), mailPlaces()) { n, all -> ensureActive(); launch(Dispatchers.Main) { if (reading != null) reading = "Leggo le conferme… $n di $all" } }
                        }
                    } catch (e: IOException) { ensureActive(); throw Imap.explain(e, host) }
                }
                found(mails, user)
            } catch (e: MailException) { readError = e.message } finally { if (readJob === me) { imap = null; reading = null } }
        }
    }
    private suspend fun found(mails: List<Mail>, user: String) {
        val d = withContext(Dispatchers.Default) { Bookings.read(mails, trip, user, home = home, dest = tripCodes()) }
        if (!take(d)) readError = (listOf(if (mails.isEmpty()) "Non ho trovato conferme di prenotazione in questa casella." else "Ho letto ${mails.size} mail, ma non contengono prenotazioni che so riconoscere.") + d.problems).joinToString("\n")
    }
    /** Hotel e voci vanno nella pagina di controllo, i treni fra i biglietti da controllare. Falso se non c'era nulla. */
    private fun take(d: Draft): Boolean {
        val (fly, rides) = d.tickets.partition { it.kind == TicketKind.VOLO }; val rest = d.hotels.isNotEmpty() || d.items.isNotEmpty()
        if (rides.isNotEmpty()) addDrafts(rides)
        if (rest) startReview(d.copy(tickets = fly)) else if (rides.isNotEmpty()) { reading = null; showImport = false; if (!showAdd) showTickets = true }
        return rest || rides.isNotEmpty()
    }

    /** La finestra di Google aperta adesso chiede di leggere la posta, non di salvare i viaggi. */
    private var mailAsked = false
    /** Cerca con l'accesso Google già fatto. Il permesso di leggere la posta si chiede solo qui, la prima volta. */
    fun searchGoogleMail() { val u = cloudUser ?: return; googleMail { enter(u, GoogleLogin.MAIL) } }
    private fun googleMail(first: suspend () -> GoogleLogin.Answer) {
        stopReading(); readError = null
        if (!online) { readError = "Senza internet non posso leggere la posta."; return }
        readJob = viewModelScope.launch {
            val me = coroutineContext[Job]; reading = "Chiedo il permesso a Google…"
            try {
                var a = first()
                for (n in 1..2) {
                    val token = a.token; if (token == null) { mailAsked = true; googleAsk = a.ask; return@launch }
                    try {
                        reading = "Cerco le conferme nella posta…"
                        val box = if (trial != null) GmailBox(token, trial) else GmailBox(token)
                        found(box.bookings(LocalDate.now().minusMonths(13), mailPlaces()) { i, all -> viewModelScope.launch { if (readJob === me && reading != null) reading = "Leggo le conferme… $i di $all" } }, cloudUser.orEmpty()); return@launch
                    } catch (_: DriveDenied) { if (trial == null) google.forget(token); if (n == 2) throw MailException("Google non ha dato il permesso di leggere la posta. Riprova."); a = enter(cloudUser, GoogleLogin.MAIL) }
                }
            } catch (e: MailException) { readError = e.message } catch (e: SyncException) { readError = e.message } finally { if (readJob === me) reading = null }
        }
    }
    /** Nomi del paese e delle città del viaggio: fanno trovare prima le mail giuste. */
    private fun mailPlaces(): List<String> = (tripCodes() - home).flatMap { c -> listOf(Land.name(c), java.util.Locale("", c).getDisplayCountry(java.util.Locale.ENGLISH)) + (Curated.cities + Curated.world + Curated.italy).filter { Land.of(it.second).code == c }.map { it.first.substringBefore(',') } }.distinct()

    fun startReview(d: Draft) {
        if (d.empty) { readError = "Il file non contiene alloggi, prenotazioni o luoghi."; return }
        readJob?.cancel(); readError = null; reading = null
        review = Review(d, d.hotels.map { h -> Row(h, h.pos?.let { Finder.Hit(it, "", true) } ?: knownBed(h)?.let { Finder.Hit(it.pos, "Posizione già salvata", true) }, knownBed(h) == null) }, d.items.map { i -> Row(i, savedItem(i)?.place?.let { Finder.Hit(it.pos, "Posizione già salvata", true) } ?: i.pos?.let { Finder.Hit(it, "", true) }, !known(i)) }, d.trip != null, true)
        readJob = viewModelScope.launch {
            finder.begin(tripCodes().singleOrNull(), lodgings.firstOrNull()?.pos)
            // Un luogo per volta: i servizi sono gratuiti e condivisi.
            d.hotels.forEachIndexed { n, h -> if (h.pos == null && h.name.isNotBlank() && knownBed(h) == null) { val f = lookup { finder.find(h.name, "", h.localAddress.ifBlank { h.address }, "", food = false, hotel = true) }; review = review?.let { r -> r.copy(hotels = r.hotels.mapIndexed { k, x -> if (k == n && x.hit == null) x.copy(hit = f) else x }) } } }
            d.items.forEachIndexed { n, i -> if (i.pos == null && !known(i)) { val f = lookup { finder.find(i.name, i.localName, i.address, i.area, food = i.cat.food || i.cat == Cat.SHOPPING, zone = MapsList.zone(i.link)) }; review = review?.let { r -> r.copy(items = r.items.mapIndexed { k, x -> if (k == n && x.hit == null) x.copy(hit = f) else x }) } } }
            review = review?.copy(busy = false)
        }
    }
    /** Un hotel corretto a mano mentre lo si controlla: con un altro nome o indirizzo si cerca di nuovo dov'è. */
    fun changeBed(n: Int, h: Draft.Hotel) {
        val r = review ?: return; val old = r.hotels[n]; val again = old.hit == null || h.name != old.item.name || h.address != old.item.address
        fun put(hit: Finder.Hit?) { review = review?.let { c -> c.copy(hotels = c.hotels.mapIndexed { k, x -> if (k == n) x.copy(item = h, hit = hit, on = true) else x }) } }
        put(if (again) null else old.hit); if (!again || h.name.isBlank()) return
        viewModelScope.launch { val f = lookup { finder.find(h.name, "", h.localAddress.ifBlank { h.address }, "", food = false, hotel = true) }; if (f != null && review?.hotels?.getOrNull(n)?.let { it.item == h && it.hit == null } == true) put(f) }
    }
    private suspend fun lookup(f: suspend () -> Finder.Hit?): Finder.Hit? = try { f() } catch (_: IOException) { null } catch (_: JSONException) { null }
    private fun known(i: Draft.Item) = savedItem(i) != null
    private fun savedItem(i: Draft.Item): Wish? = wishes.firstOrNull { w -> (i.link.isNotBlank() && w.link == i.link && w.place != null) || (w.kind == i.kind && Match.score(i.name, w.name) >= .9 && (i.kind == WishKind.DESIDERIO || Draft.wish(i, null, "").let { n -> w.date == n.date && (n.time == null || w.time == n.time) })) }
    /** L'alloggio è già salvato con lo stesso nome e le stesse notti. */
    fun knownBed(h: Draft.Hotel) = lodgings.firstOrNull { it.checkIn != null && it.checkIn == h.checkIn && it.checkOut == h.checkOut && Match.score(h.name, it.name) >= .75 }
    /** La prenotazione salvata che questa sostituisce, per esempio dopo un cambio d'orario. */
    fun replacedBy(i: Draft.Item): Wish? = if (known(i)) null else Draft.wish(i, null, "").let { n -> wishes.firstOrNull { Bookings.replaces(n, it) } }
    fun alreadySaved(i: Draft.Item) = known(i)
    fun changeReview(r: Review) { if (review != null) review = r }
    fun cancelReview() { readJob?.cancel(); review = null }

    fun confirmReview() {
        val r = review ?: return; readJob?.cancel()
        var beds = lodgings
        val new = mutableListOf<Lodging>()
        for (h in r.hotels) {
            if (!h.on || h.hit == null || h.item.name.isBlank()) continue; val i = h.item
            // Stesse notti o stesso nome: si aggiorna l'alloggio invece di doppiarlo.
            // Due soggiorni separati nello stesso hotel restano due.
            val old = beds.firstOrNull { b -> i.checkIn != null && b.checkIn == i.checkIn && b.checkOut == i.checkOut }
                ?: beds.firstOrNull { b -> Match.score(i.name, b.name) >= .8 && Geo.km(b.pos, h.hit.pos) < .5 && (i.checkIn == null || b.checkIn == null || Bookings.sameCode(i.booking, b.booking) || (i.checkIn < b.checkOut && b.checkIn < i.checkOut)) }
            val l = Lodging(old?.id ?: newId(), i.name, h.hit.pos, i.checkIn ?: old?.checkIn, i.checkOut ?: old?.checkOut, listOf(i.localAddress.ifBlank { if (Land.of(h.hit.pos).japan) "" else i.address }, i.phone).filter { it.isNotBlank() }.joinToString("\n").ifBlank { old?.taxiNote.orEmpty() }, booking = i.booking.ifBlank { old?.booking.orEmpty() })
            beds = beds.filter { it.id != l.id } + l; new += l
        }
        if (new.isNotEmpty()) storeLodgings(beds)
        if (r.useTrip) r.draft.trip?.let(::saveTrip)
        var list = wishes; var added = 0; val fresh = mutableSetOf<Wish>()
        // Un volo con entrambi gli aeroporti diventa un biglietto, che mette da solo arrivo e partenza nelle giornate.
        val fly = r.items.filter { it.on }.flatMap { x -> flightsOf(x.item, r.draft.tickets) }.distinct()
        for (x in r.items) {
            if (!x.on) continue; val i = x.item
            if (flightsOf(i, r.draft.tickets).isNotEmpty()) { added++; continue }
            val old = if (i.link.isBlank()) null else list.firstOrNull { it.link == i.link && it.place == null }
            val stale = Draft.wish(i, null, "").let { n -> list.firstOrNull { w -> w !in fresh && Bookings.replaces(n, w) } }
            val id = stale?.id ?: newId()
            val place = x.hit?.let { Place("wish/$id", i.name, i.localName, if (i.kind == WishKind.ARRIVO || i.kind == WishKind.PARTENZA) Cat.SERVIZI else i.cat, it.pos) }
            if (old != null && place != null) list = list.filter { it.id != old.id }
            val w = Draft.wish(i, place ?: stale?.place, id).let { n -> if (n.time == null && stale != null && stale.date == n.date) n.copy(time = stale.time, minutes = n.minutes ?: stale.minutes) else n }
            list = list.filter { it.id != id } + w; fresh += w; added++
        }
        storeWishes(list); if (fly.isNotEmpty()) addTickets(fly); keepWorld()
        // Chi è senza posizione non va perso in silenzio: resta qui finché non si sceglie dov'è o si toglie la spunta.
        val left = r.hotels.filter { it.on && it.hit == null }
        review = if (left.isEmpty()) null else r.copy(hotels = left, items = emptyList(), useTrip = false, busy = false)
        if (left.isEmpty()) { showImport = false; if (!showAdd && !showPilot) showJourney = true }
        message = listOfNotNull(new.size.takeIf { it > 0 }?.let { if (it == 1) "1 alloggio" else "$it alloggi" }, added.takeIf { it > 0 }?.let { if (it == 1) "1 voce" else "$it voci" }).joinToString(" e ").let { done -> if (left.isEmpty()) done.ifBlank { "Nulla" } + " nel viaggio." else (if (done.isBlank()) "" else "$done nel viaggio. ") + if (left.size == 1) "Per l'altro hotel scegli la posizione." else "Per gli altri ${left.size} hotel scegli la posizione." }
        viewModelScope.launch { new.forEach { fillJapanese(it) } }
        completeWishes()
    }

    /** Orari, sito e foto per i luoghi importati, che nascono solo con nome e posizione. */
    private fun completeWishes() = viewModelScope.launch {
        val todo = wishes.mapNotNull { it.place }.filter { it.hours == null && it.wikidata == null && it.website == null && it.cat != Cat.SERVIZI && it.id.startsWith("wish/") }
        if (todo.isEmpty() || !online) return@launch
        val full = try { places.complete(todo) } catch (_: IOException) { return@launch } catch (_: JSONException) { return@launch }
        if (full.isNotEmpty()) storeWishes(wishes.map { w -> full[w.place?.id]?.let { w.copy(place = it) } ?: w })
    }

    // ---------------------------------------------------------------- biglietti
    /** In ordine di data anche se sono appena tornati da Google o da una copia, dove l'ordine è un altro. */
    private fun loadTickets(): List<Ticket> = try { Ticket.sort(Ticket.list(prefs.getString(key("tickets"), null))) } catch (_: RuntimeException) { emptyList() } catch (_: JSONException) { emptyList() }
    var tickets by mutableStateOf(loadTickets()); private set
    var showTickets by mutableStateOf(false)
    var ticketScan by mutableStateOf(false)
    /** Il biglietto che si sta scrivendo a mano. */
    var ticketEdit by mutableStateOf<Ticket?>(null)
    /** La spiegazione dei pulsanti si propone una volta sola. */
    var helpSeen by mutableStateOf(prefs.getString("aiuto", null) == "2.1.3"); private set
    fun seeHelp() { helpSeen = true; prefs.edit().putString("aiuto", "2.1.3").apply() }
    /** Il biglietto aperto a tutto schermo. */
    var shownTicket by mutableStateOf<String?>(null)
    /** Letti da una foto o da un file, da controllare prima di salvarli. */
    var ticketDrafts by mutableStateOf<List<Ticket>>(emptyList()); private set
    /** Voli trovati in più di una foto tra quelle appena lette. */
    var ticketTwice by mutableStateOf<Set<String>>(emptySet()); private set
    /** Il biglietto già salvato che questo aggiornerà. */
    fun savedAs(t: Ticket): Ticket? = tickets.firstOrNull { it.id == t.id || it.same(t) }
    /** Due biglietti che sembravano doppioni e non lo sono. */
    fun keepBoth(a: Ticket, b: Ticket) = storeTickets(tickets.map { if (it.id == a.id) it.copy(apart = it.apart + b.id) else it })
    var ticketReading by mutableStateOf(false); private set
    var ticketError by mutableStateOf<String?>(null)
    private val reader by lazy { TicketReader(getApplication(), home) }
    private var ticketJob: Job? = null
    /** Andata e ritorno si decidono guardando insieme i voli da controllare e quelli già salvati. */
    private fun setDrafts(l: List<Ticket>) {
        val ids = l.map { it.id }.toSet(); val kept = tickets.filter { it.id !in ids }
        ticketDrafts = Journey.arrange(kept + l, home, tripCodes(), kept.map { it.id }.toSet()).filter { it.id in ids }
    }
    /** La stessa foto caricata due volte resta una. */
    private fun addDrafts(l: List<Ticket>) {
        var all = ticketDrafts; if (all.isEmpty()) ticketTwice = emptySet()
        for (t in l) { val old = all.firstOrNull { it.id == t.id || it.same(t) }; if (old != null && old.id != t.id && old.files != t.files) ticketTwice = ticketTwice + t.number.ifBlank { t.title }; all = if (old == null) all + t else all.map { if (it.id == old.id) t.merge(old).copy(doubt = t.doubt) else it } }
        setDrafts(all)
    }
    fun changeDraft(t: Ticket) = setDrafts(ticketDrafts.map { if (it.id == t.id) t.copy(doubt = emptySet()) else it })
    /** Un'immagine in cui non si è riconosciuto niente non diventa un biglietto da sola. */
    fun ready(t: Ticket) = if (t.kind == TicketKind.VOLO || t.kind == TicketKind.TRENO) t.fromText.isNotBlank() && t.toText.isNotBlank() else t.name.isNotBlank()
    fun saveDrafts() { val l = ticketDrafts.filter(::ready); if (l.isEmpty()) return; addTickets(l)
        // Un codice senza dati resta in attesa: adesso il suo biglietto può essere fra quelli appena salvati.
        val left = ticketDrafts.filter { !ready(it) && it.pass && lacking(it).isNotEmpty() }; val done = ticketDrafts - left.toSet(); ticketDrafts = left; clean(done) }
    fun dropDrafts() { val l = ticketDrafts; ticketDrafts = emptyList(); clean(l) }
    /** Via i file di biglietti salvati o scartati che non servono più: le foto restano solo finché c'è qualcosa da controllare. */
    private fun clean(l: List<Ticket>) {
        val used = (tickets + ticketDrafts).flatMap { it.files }.toSet(); TicketFiles.remove(getApplication(), l.flatMap { it.files }.filter { it !in used })
        // Mentre si legge, una foto appena arrivata non è ancora nell'elenco.
        if (!ticketReading) TicketFiles.dropPhotos(getApplication(), used)
    }
    fun newTicket(k: TicketKind) = Ticket(newId(), k, if (k == TicketKind.VOLO && tickets.none { it.kind == k && it.way == Way.ANDATA }) Way.ANDATA else if (k == TicketKind.VOLO && tickets.none { it.kind == k && it.way == Way.RITORNO }) Way.RITORNO else Way.INTERNO)

    private fun storeTickets(l: List<Ticket>) {
        val kept = l.flatMap { it.files }.toSet(); val gone = tickets.flatMap { it.files }.filter { it !in kept }
        val old = tickets.map { it.id }.toSet()
        tickets = Ticket.sort(Journey.arrange(CheckIn.remindNew(l, old, checkAll).map { it.copy(doubt = emptySet()) }, home, tripCodes(), old)); prefs.edit().putString(key("tickets"), Ticket.json(tickets)).apply()
        TicketFiles.remove(getApplication(), gone)
        // Atterraggio e decollo entrano da soli nelle giornate e prendono il posto di quelli letti dalla posta.
        val fly = Ticket.wishes(tickets); val list = Ticket.settle(wishes, tickets)
        if (list != wishes) storeWishes(list) else alarms()
        prefs.edit().putBoolean(key("ingressi"), true).apply(); findEntries()
        // Con andata e ritorno la durata del viaggio si sa già.
        if (trip == null) {
            val a = fly.firstOrNull { it.kind == WishKind.ARRIVO }?.date; val b = tickets.firstOrNull { it.kind == TicketKind.VOLO && it.way == Way.RITORNO }?.date
            if (a != null && b != null && b > a && b < a.plusDays(180)) saveTrip(Trip(a, b))
        }
        val out = tickets.filter { it.kind == TicketKind.VOLO && it.way == Way.ANDATA }.maxByOrNull { it.arrDate ?: it.date ?: LocalDate.MIN }; val back = tickets.filter { it.kind == TicketKind.VOLO && it.way == Way.RITORNO }.mapNotNull { it.date }.minOrNull()
        if (active.dest.isBlank()) out?.end?.let { changeBox(active.copy(dest = it.cc)) }
        val a = out?.arrDate ?: out?.date
        if (trip == null && a != null && back != null && back > a && ChronoUnit.DAYS.between(a, back) <= 180) { saveTrip(Trip(a, back)); message = "Date del viaggio prese dai voli." }
    }
    private val seeker = Finder(transit)
    private var entryJob: Job? = null
    private val sought = HashSet<String>()
    /** Cerca dove sono gli ingressi appena aggiunti. Se non è sicura l'app non indovina: il luogo si indica da "Tutti i giorni". */
    private fun findEntries() {
        if (!told || !online || entryJob?.isActive == true || wishes.none(::lost)) return
        val box = active.id
        entryJob = viewModelScope.launch {
            var found = false
            while (active.id == box) {
                val w = wishes.firstOrNull(::lost) ?: break; val t = tickets.firstOrNull { it.wishId == w.id }; sought += w.id + w.name; if (t == null) continue
                val near = (stay(w.date!!) ?: stay(w.date.minusDays(1)))?.pos; seeker.begin(near?.let { Land.of(it).code } ?: tripCodes().singleOrNull(), near)
                val spot = (if (t.evening) listOf(t.from, t.name) else listOf(t.name, t.from)).filter { it.length >= 3 }.distinct()
                    .firstNotNullOfOrNull { q -> lookup { seeker.find(q, "", q.takeIf { s -> s.any(Char::isDigit) }.orEmpty(), "", food = false) }?.takeIf { it.sure && (near == null || Geo.km(it.pos, near) < Whole.NEAR_KM) } }
                if (spot == null) { if (!online) { sought -= w.id + w.name; break }; continue }
                if (active.id != box || wishes.none { it.id == w.id && it.place == null }) continue
                val p = Place("wish/${w.id}", w.name, "", Cat.ATTRAZIONE, spot.pos); storeWishes(wishes.map { if (it.id == w.id) it.copy(place = p) else it }); found = true
                // Il programma già fatto di quel giorno non lo sapeva: le tappe restano, gli orari si rifanno.
                if (w.date == day) { if (plan != null) changed() } else prefs.getString(key("plan/${w.date}"), null)?.let { prefs.edit().putString(key("plan/${w.date}"), SavedDays.loose(it)).apply() }
            }
            if (found) completeWishes()
        }
    }
    private fun lost(w: Wish) = w.id.startsWith(Ticket.ENTRY) && w.place == null && w.date != null && w.date >= LocalDate.now(ZONE).minusDays(1) && w.id + w.name !in sought
    /** Porta dalle piste alla stazione i voli salvati prima della 2.8. Dove il tragitto era solo stimato le tappe restano e gli orari si rifanno. */
    private fun dock() {
        val moved = Ticket.docked(wishes, tickets); if (moved.isEmpty()) return
        val was = wishes.filter { it.id in moved }; storeWishes(wishes.map { w -> moved[w.id]?.let { w.copy(place = it) } ?: w })
        for (w in was) {
            val d = w.date?.takeIf { it >= LocalDate.now(ZONE) } ?: continue; val old = w.place!!.pos
            if (savedDay(d)?.plan?.items.orEmpty().none { it is DayItem.Travel && it.trip.estimated && (Geo.km(it.fromPos, old) < .3 || Geo.km(it.toPos, old) < .3) }) continue
            if (d == day) changed() else prefs.getString(key("plan/$d"), null)?.let { prefs.edit().putString(key("plan/$d"), SavedDays.loose(it)).apply() }
        }
    }
    /** Gli ingressi salvati prima della 2.8 non erano nelle giornate: ci entrano una volta sola. */
    private fun admit() {
        dock()
        if (!prefs.getBoolean(key("ingressi"), false)) { prefs.edit().putBoolean(key("ingressi"), true).apply(); val l = Ticket.settle(wishes, tickets); if (l != wishes) storeWishes(l) }
        findEntries()
    }
    /** Un biglietto già presente si completa, non si doppia. */
    fun addTickets(l: List<Ticket>) {
        val gone = Journey.outdated(tickets, l); var all = tickets - gone.toSet()
        for (t in l.map { Journey.renew(it.bare(), gone) }) { val old = all.firstOrNull { it.id == t.id || it.same(t) }; all = if (old == null) all + t else all.map { if (it.id == old.id) t.merge(old) else it } }
        storeTickets(all)
    }
    fun saveTicket(t: Ticket) { if (tickets.any { it.id == t.id }) storeTickets(tickets.map { if (it.id == t.id) t else it }) else addTickets(listOf(t)); dropDraft(t) }
    fun remindCheckIn(t: Ticket, on: Boolean) { if (tickets.any { it.id == t.id }) storeTickets(tickets.map { if (it.id == t.id) it.copy(remind = on) else it }) }
    fun removeTicket(t: Ticket) = storeTickets(tickets.filter { it.id != t.id })
    /** Tolto dall'elenco da controllare, salvato o no: la sua foto sparisce. */
    fun dropDraft(t: Ticket) { ticketDrafts = ticketDrafts.filter { it.id != t.id }; clean(listOf(t)) }

    fun openTickets(uris: List<android.net.Uri>) {
        ticketJob?.cancel(); ticketError = null
        ticketJob = viewModelScope.launch {
            ticketReading = true
            val out = mutableListOf<Ticket>(); val beds = mutableListOf<Draft.Hotel>(); var failed = 0
            try {
                for (u in uris.take(20)) { val r = reader.read(u); if (r == null) failed++ else { out += r.tickets; beds += r.beds } }
            } finally { ticketReading = false }
            if (beds.isNotEmpty()) startReview(stays(StayText.join(beds), (tickets + out).filter { it.kind == TicketKind.VOLO && it.date != null && it.date >= LocalDate.now(ZONE) }))
            if (out.isNotEmpty()) { addDrafts(out); showImport = false; if (!showAdd) showTickets = true }
            if (failed > 0) { ticketError = if (failed == 1) "Un file non si apre: può essere protetto da password o in un formato che non conosco. Prova con uno screenshot." else "$failed file non si aprono. Prova con degli screenshot."; showImport = false; if (!showAdd) showTickets = true }
        }
    }
    /** Gli hotel letti dagli screenshot, con ciò che non torna detto prima di salvare. */
    private fun stays(l: List<Draft.Hotel>, fly: List<Ticket>): Draft {
        val t = trip; val p = mutableListOf<String>(); val dated = l.filter { it.checkIn != null && it.checkOut != null }
        if (t != null) dated.filter { it.checkOut!! < t.start || it.checkIn!! > t.end }.forEach { p += "${it.name.ifBlank { "Un hotel" }}: le notti sono fuori dalle date del tuo viaggio. Controlla il giorno." }
        dated.zipWithNext { a, b -> if (b.checkIn!! < a.checkOut!!) p += "${a.name.ifBlank { "Un hotel" }} e ${b.name.ifBlank { "un altro" }} hanno notti in comune: tieni solo quello giusto." }
        // Il viaggio comincia quando si atterra e finisce quando si riparte, anche se manca ancora qualche notte.
        val a = (dated.map { it.checkIn!! } + fly.mapNotNull { it.arrDate ?: it.date }).takeIf { dated.isNotEmpty() }?.min(); val b = (dated.map { it.checkOut!! } + fly.mapNotNull { it.date }).takeIf { dated.isNotEmpty() }?.max()
        return Draft(if (t == null && a != null && b != null && ChronoUnit.DAYS.between(a, b) <= 180) Trip(a, b) else null, l, problems = p)
    }
    fun readCode(c: Barcodes.Code) { if (Invite.isInvite(c.text)) return receive(c.text); val t = codeFor; if (t != null) give(t, reader.of(c)) else addDrafts(reader.of(c)) }

    /** Il biglietto a cui si sta aggiungendo il codice. */
    var codeFor by mutableStateOf<Ticket?>(null); private set
    var codeError by mutableStateOf<String?>(null); private set
    /** Un codice che sembra di un altro biglietto: decide l'utente. */
    class Clash(val ticket: Ticket, val found: Ticket, val why: String)
    var clash by mutableStateOf<Clash?>(null); private set
    /** I biglietti che aspettano il codice, tutti oppure solo quelli a cui [t] può appartenere. */
    fun lacking(t: Ticket?): List<Ticket> { val now = LocalDate.now(ZONE); return tickets.filter { !it.pass && !it.over(now) && (t == null || it.against(t) == null) } }
    /** I biglietti di un giorno che non sono già tra le sue prenotazioni. */
    fun ridesOf(d: LocalDate) = tickets.filter { it.date == d && it.kind != TicketKind.VOLO && it.booked(wishes) == null }
    fun ticketOf(w: Wish): Ticket? = if (!Ticket.own(w.id)) null else tickets.firstOrNull { it.wishId == w.id }
    fun askCode(t: Ticket) { codeError = null; codeFor = t }
    fun closeCode() { if (codeFor != null) ticketJob?.cancel(); codeFor = null; codeError = null }
    fun attach(t: Ticket, u: android.net.Uri) {
        ticketJob?.cancel(); codeError = null
        ticketJob = viewModelScope.launch {
            ticketReading = true
            val r = try { reader.read(u) } finally { ticketReading = false }
            val l = r?.tickets.orEmpty(); give(t, l.filter { it.pass }); clean(l.filter { !it.pass })
        }
    }
    private fun give(t: Ticket, l: List<Ticket>) {
        val now = tickets.firstOrNull { it.id == t.id } ?: return closeCode()
        if (l.isEmpty()) { codeError = "Qui non trovo un codice. Scegli uno screenshot in cui si vede tutto intero, oppure inquadralo con la fotocamera."; return }
        val best = l.firstOrNull { now.against(it) == null } ?: l[0]; val why = now.against(best)
        // Nella stessa immagine può esserci anche il biglietto di un altro o di un'altra tratta: si controlla a parte.
        val rest = l.filter { it !== best && ready(it) && (it.barcode != best.barcode || it.kind == TicketKind.VOLO) }
        if (why != null) clash = Clash(now, best, why) else putCode(now, best)
        if (rest.isNotEmpty() && why == null) { shownTicket = null; addDrafts(rest) }
    }
    fun dropClash() { val c = clash ?: return; clash = null; clean(listOf(c.found)) }
    fun putCode(t: Ticket, found: Ticket) {
        clash = null; codeFor = null; codeError = null
        storeTickets(tickets.map { if (it.id == t.id) it.coded(found).bare() else it }); ticketDrafts = ticketDrafts.filter { it.id != found.id }; clean(listOf(found))
        message = "Codice aggiunto a ${t.title}."
    }

    /** I biglietti che coprono già questa voce letta dalla posta. */
    private fun flightsOf(i: Draft.Item, all: List<Ticket>): List<Ticket> {
        if (i.cat != Cat.SERVIZI || all.isEmpty()) return emptyList()
        val w = Ticket.wishes(all).firstOrNull { w -> w.kind == i.kind && w.place?.pos == i.pos && (w.kind != WishKind.ARRIVO || w.date == i.date) } ?: return emptyList()
        val t = all.first { it.wishId == w.id }
        return if (t.way == Way.INTERNO) listOfNotNull(t.takeIf { it.date == i.date && it.time == i.time }) else all.filter { it.way == t.way }
    }

    // ---------------------------------------------------------------- trasporti
    fun setFrom(s: Spot?) { tFrom = s; resetTrip() }
    fun setTo(s: Spot?) { leaveTicket(); tTo = s; resetTrip() }
    fun swap() { leaveTicket(); val a = tFrom ?: here; tFrom = tTo; tTo = a; resetTrip() }
    private fun leaveTicket() { if (tFixed) { tFixed = false; tWhen = null; tArrive = false } }
    fun chooseWhen(z: ZonedDateTime?, arrive: Boolean) { tFixed = false; tWhen = z; tArrive = arrive && z != null; if (tripSearched) searchTrip() }
    private fun resetTrip() { tripJob?.cancel(); ideasJob?.cancel(); vias = emptyList(); trips = emptyList(); direct = null; ideas = emptyList(); tripSearched = false; tripError = null; tripLoading = false; ideasLoading = false; noBuses = null; tripAt = null }
    /** Un tragitto già pronto, per esempio per essere in aeroporto a una certa ora. Se l'ora è passata si parte adesso. */
    fun goTo(from: Spot?, to: Spot, at: ZonedDateTime, arrive: Boolean) { val ok = at.toInstant() > Instant.now(); tFrom = from; tTo = to; tWhen = at.takeIf { ok }; tArrive = arrive && ok; tFixed = ok; resetTrip(); searchTrip() }
    fun goTo(s: Spot) { tFrom = null; tTo = s; tWhen = null; tArrive = false; tFixed = false; resetTrip(); searchTrip() }

    fun addVia(stop: Stop, minutes: Int) {
        val from = (tFrom ?: here).pos
        val id = stop.id
        if (id == null) {
            viewModelScope.launch {
                val s = try { transit.stationAt(stop.pos) } catch (e: IOException) { message = e.message; return@launch }
                if (s?.id == null) message = "Non trovo la stazione di ${stop.name} negli orari." else addVia(s, minutes)
            }
            return
        }
        vias = (vias.filter { it.stopId != id } + Via(id, stop.name, stop.pos, minutes)).takeLast(2).sortedBy { Geo.km(from, it.pos) }
        searchTrip()
    }
    fun addVia(f: Found, minutes: Int) = addVia(Stop(f.name, f.stopId, f.pos, null, null), minutes)
    fun removeVia(v: Via) { vias = vias - v; searchTrip() }

    fun searchTrip() {
        val to = tTo ?: return
        tripJob?.cancel()
        // Un giorno scelto ieri e ormai passato non deve restare: si riparte da adesso.
        tWhen?.let { if (it.toLocalDate() < LocalDate.now(it.zone)) { tWhen = null; tArrive = false; tFixed = false } }
        tripRound++; noBuses = null
        tripJob = viewModelScope.launch {
            tripLoading = true; tripError = null; tripSearched = true
            if (tFrom == null) renew()
            val from = tFrom ?: here
            val at = tWhen?.toInstant() ?: Instant.now()
            try {
                val res = transit.board(from.pos, to.pos, at, tArrive, vias, tWhen == null)
                trips = res; tripAt = Instant.now()
                if (vias.isEmpty()) {
                    direct = if (tArrive) res.firstOrNull() else Transit.best(res, at)
                    suggest(res, from.pos, to.pos)
                }
            } catch (e: IOException) { tripError = if (online) e.message else "Senza internet non posso cercare nuovi percorsi. In Programma trovi quelli già salvati."; trips = emptyList() }
            tripLoading = false
            // Senza fermate note l'elenco non è completo, e va detto.
            if (tripError == null && trips.none(Rides::byRoad) && Geo.km(from.pos, to.pos) in 2.0..80.0) noBuses = try {
                if (!transit.busesNear(to.pos)) "all'arrivo" else if (!transit.busesNear(from.pos)) "alla partenza" else null
            } catch (_: IOException) { null } catch (_: JSONException) { null }
        }
    }

    /** Rilegge ritardi e binari di ciò che è sullo schermo, senza far sparire l'elenco. */
    fun refreshTrip() {
        val to = tTo ?: return; val from = tFrom ?: here
        if (tripLoading || tripUpdating || !tripSearched || tripError != null || !online) return
        tripUpdating = true
        tripJob = viewModelScope.launch {
            try {
                val res = transit.board(from.pos, to.pos, tWhen?.toInstant() ?: Instant.now(), tArrive, vias, true)
                if (res.isNotEmpty()) { trips = res; tripAt = Instant.now() }
            } catch (_: IOException) {} finally { tripUpdating = false }
        }
    }

    /** Da quale uscita passare in ogni pezzo a piedi di un tragitto. Si chiede solo per quello che si sta guardando; se non si sa, non si dice niente. */
    suspend fun gates(t: Itinerary): Map<Int, Gates.Choice> {
        val doors = Gates.doors(t); if (doors.isEmpty() || !online) return emptyMap()
        val all = try { places.gates(doors.map { it.station.pos }.distinct()) } catch (_: IOException) { return emptyMap() } catch (_: JSONException) { return emptyMap() }
        return doors.mapNotNull { d -> Gates.pick(d, all)?.let { d.leg to it } }.toMap()
    }

    /** Cerca cosa c'è vicino alle fermate intermedie dei treni trovati. */
    private fun suggest(res: List<Itinerary>, from: LatLon, to: LatLon) {
        ideasJob?.cancel(); ideas = emptyList(); ideasLoading = false
        if (Geo.km(from, to) < 25) return
        val total = Geo.km(from, to)
        val margin = (total * 0.1).coerceIn(8.0, 40.0)
        val classics = Curated.along(from, to).map { Stop(it.name, null, it.pos, null, null) }
        val passing = res.flatMap { i -> i.rides.filter { it.mode != "BUS" && it.minutes >= 12 && !it.isEstimate }.flatMap { it.stops + it.to } }
            .filter { it.id != null && Geo.km(it.pos, from) > margin && Geo.km(it.pos, to) > margin }
            .distinctBy { it.name.lowercase() }.filter { s -> classics.none { Geo.km(it.pos, s.pos) < 1.6 } }
        val rest = passing.let { l -> val step = maxOf(1, l.size / maxOf(1, 14 - classics.size)); l.filterIndexed { i, _ -> i % step == 0 } }
        val stops = (classics + rest).take(16)
        if (stops.isEmpty()) return
        ideasJob = viewModelScope.launch {
            ideasLoading = true
            val sights = try { places.nearStops(stops.map { it.pos }) } catch (_: IOException) { emptyList() }
            ideas = stops.mapNotNull { s ->
                val c = Curated.near(s.pos)
                val near = sights.filter { p -> Geo.km(p.pos, s.pos) < 2.2 && stops.minBy { Geo.km(it.pos, p.pos) } == s }.sortedByDescending { it.fame }.filter { it.fame >= 5 }.take(3)
                if (c == null && near.isEmpty()) null else StopIdea(s, c, near, c?.minutes ?: 90)
            }.sortedByDescending { (if (it.curated != null) 1000 else 0) + it.sights.sumOf { p -> p.fame } }
                .distinctBy { it.curated?.name ?: it.stop.name }.take(8).sortedBy { Geo.km(from, it.stop.pos) }
            ideasLoading = false
        }
    }


    override fun onCleared() { network.unregisterNetworkCallback(watcher) }
}