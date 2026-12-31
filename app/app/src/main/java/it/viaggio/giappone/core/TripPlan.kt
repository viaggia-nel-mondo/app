package it.viaggio.giappone.core

import java.time.LocalDate
import org.json.JSONArray
import org.json.JSONObject

/** Chi viaggia: cambia quanto durano le visite e cosa si propone più volentieri. */
enum class Party(val label: String, val hint: String, val visits: Double, val fewer: Int, private val extra: Map<Cat, Int>) {
    UNO("1 persona", "Visite un po' più brevi: da soli ci si muove più in fretta.", 0.9, 0, emptyMap()),
    DUE("2 persone", "Più panorami e giardini da vedere insieme.", 1.0, 0, mapOf(Cat.PANORAMA to 10, Cat.PARCO to 6)),
    GRUPPO("3 o più", "Visite un po' più lunghe e più luoghi famosi.", 1.1, 0, mapOf(Cat.ATTRAZIONE to 8)),
    BAMBINI("Con bambini", "Una tappa in meno al giorno, più parchi e zoo, meno musei.", 1.15, 1, mapOf(Cat.FAMIGLIA to 25, Cat.PARCO to 10, Cat.MUSEO to -8));
    fun bonus(c: Cat) = extra[c] ?: 0
}

/** Gusti e persone di un viaggio. Senza scelte l'app propone un misto. */
data class Taste(val party: Party? = null, val likes: Set<Cat> = emptySet(), val outings: Boolean = true, /** Un negozio particolare al giorno, vicino alle altre tappe. */ val niche: Boolean = false) {
    fun bonus(c: Cat) = (if (c in likes) 22 else 0) + (party?.bonus(c) ?: 0)
    /** Negozi e bagni si propongono solo a chi li ha scelti. */
    fun wants(c: Cat) = c.sight || c in likes
    /** I parchi a tema costano una giornata: si propongono solo a chi li ha scelti o viaggia con bambini. */
    fun wants(p: Place) = if (Niche.has(p)) niche else wants(p.cat) && (!p.fullDay || parks)
    val parks: Boolean get() = Cat.FAMIGLIA in likes || party == Party.BAMBINI
    val cats: Set<Cat> get() = choices.filter(::wants).toSet()
    /** L'ultimo pezzo c'è solo se serve: così il testo di chi non lo usa resta quello delle versioni vecchie. */
    fun text() = "${party?.name.orEmpty()};${likes.sorted().joinToString(",") { it.name }};${if (outings) 1 else 0}${if (niche) ";1" else ""}"

    companion object {
        val choices = Cat.entries.filter { it.sight || it == Cat.SHOPPING || it == Cat.ONSEN }
        /** Una voce che non si riconosce (di una versione più nuova) si ignora. */
        fun of(s: String?): Taste = s?.split(";")?.let { p ->
            Taste(Party.entries.firstOrNull { it.name == p[0] }, p.getOrNull(1).orEmpty().split(",").mapNotNull { n -> choices.firstOrNull { it.name == n } }.toSet(), p.getOrNull(2) != "0", p.getOrNull(3) == "1")
        } ?: Taste()
    }
}

/** Un luogo che in questo viaggio non si vuole: l'app non lo propone più da sola. Resta sulla mappa e si può sempre aggiungere a mano. */
data class Skip(val id: String, val name: String) {
    fun hits(p: Place) = id == p.wikidata || id == p.id || name.equals(p.name, true)
    companion object {
        const val KEY = "skip"
        private const val MAX = 100
        fun of(p: Place) = Skip(p.wikidata ?: p.id, p.name)
        fun list(json: String?): List<Skip> = json?.let { JSONArray(it).objects().map { o -> Skip(o.getString("id"), o.getString("n").take(120)) } }.orEmpty()
        fun json(l: List<Skip>): String = JSONArray(l.takeLast(MAX).map { JSONObject().put("id", it.id).put("n", it.name) }).toString()
    }
}

/** Un parco a tema riempie la giornata: due ore e il prezzo del biglietto non si combinano. */
val Place.fullDay get() = cat == Cat.FAMIGLIA && !Whole.little(name) && (Whole.park(name) || Whole.park(description.orEmpty()))
const val PARK_MIN = 420
/** Fin dove si va per un parco divertimento, in linea d'aria: Disneyland è a 31 km da Parigi, Gardaland a 22 da Verona. */
const val PARK_KM = 45.0

/** Quando ha senso proporre un parco: dove l'inverno è freddo quasi tutti chiudono, e in uno acquatico si va d'estate, tranne dove fa sempre caldo. Se gli orari parlano dei mesi, decidono loro. */
object Season {
    private val months = Regex("\\b(Jan|Feb|Mar|Apr|May|Jun|Jul|Aug|Sep|Oct|Nov|Dec)\\b")
    private val always = Regex("(?i)disney|universal|efteling")
    private val water = Regex("(?i)parco acquatico|water ?park|a[cq]?qua ?(park|fan|land|splash|world)|acquatic")
    fun open(p: Place, d: LocalDate): Boolean {
        p.hours?.takeIf(months::containsMatchIn)?.let { h -> OpeningHours.intervals(h, d)?.let { return it.isNotEmpty() } }
        // A sud dell'equatore le stagioni sono al contrario.
        val lat = Math.abs(p.pos.lat); val m = if (p.pos.lat < 0) (d.monthValue + 5) % 12 + 1 else d.monthValue
        if (water.containsMatchIn(p.name) || water.containsMatchIn(p.description.orEmpty())) return lat < 29 || m in 6..8
        return lat < 38 || m in 4..10 || always.containsMatchIn(p.name)
    }
}

private val quickName = Regex("(?i)^(ponte|piazza|piazzale|largo|fontana|statua|colonna|obelisco|scalinata|arco|porta|via|viale)\\b|\\b(square|bridge|fountain|statue|column|gate|circus|street|platz|brücke|crossing)$")
private val quickKind = Regex("(?i)^(\\S+\\s+){0,3}?(ponte|piazza|piazzale|fontana|statua|colonna|obelisco|scalinata|arco|porta|via|viale|strada|vicolo|incrocio|square|bridge|fountain|statue|column|obelisk|staircase|arch|gate|street|avenue|alley|crossing)\\b")
/** Un ponte, una piazza o una fontana si vedono in mezz'ora. I più celebri no: lì si sale, si attraversa, ci si ferma. */
val Place.brief get() = (cat == Cat.ATTRAZIONE || cat == Cat.PANORAMA || cat == Cat.PARCO) && fame < 80 && (quickName.containsMatchIn(name) || quickKind.containsMatchIn(description.orEmpty()))
const val BRIEF_MIN = 30

/** Le scelte che riguardano tutto il viaggio, non un giorno solo. */
object TripPlan {
    /** Voci delle mappe che non sono una visita: luoghi di incidenti, quartieri a luci rosse, raccolte per studiosi. */
    private val unfit = Regex("(?i)luci rosse|red[- ]light|bordell|brothel|prostitu|derailment|deragliament|(disastro|incidente) (aereo|ferroviario)|(train|rail|air) (accident|disaster|crash)|^erbario$|^herbarium$")
    /** Toglie ciò che sta dentro un parco a tema, uno zoo o un acquario: una giostra non si visita senza il biglietto del parco. */
    fun sift(l: List<Place>): List<Place> { val gates = l.filter { it.cat == Cat.FAMIGLIA }; return l.filter { p -> !unfit.containsMatchIn(p.name) && !unfit.containsMatchIn(p.description.orEmpty()) }.filter { p -> p.cat != Cat.ATTRAZIONE && p.cat != Cat.SHOPPING || gates.none { g -> Geo.km(g.pos, p.pos) < (if (g.fullDay) .7 else .25) && p.fame < g.fame } } }

    /** Un giorno del viaggio visto da lontano: dove si dorme, e se è senza prenotazioni, desideri o trasferimenti. */
    class Base(val date: LocalDate, val pos: LatLon, val free: Boolean)

    /** Soste note a portata di giornata, le più ricche per prime. Non dove si dorme già in un altro momento del viaggio. */
    fun outingsFrom(base: LatLon, beds: List<LatLon>, taken: List<LatLon>): List<Stopover> = Curated.stopovers.filter { s ->
        Geo.km(base, s.pos) in 15.0..90.0 && beds.none { Geo.km(it, s.pos) < 12 } && taken.none { Geo.km(it, s.pos) < 6 }
    }.sortedByDescending { it.minutes - Geo.km(base, it.pos) / 2 }

    /** Nei soggiorni lunghi, ogni tre giorni liberi uno è una gita: così la stessa città non si esaurisce. */
    fun outings(days: List<Base>, beds: List<LatLon>, taken: List<LatLon>): Map<LocalDate, Stopover> {
        val out = LinkedHashMap<LocalDate, Stopover>(); var i = 0
        while (i < days.size) {
            var k = i + 1; while (k < days.size && Geo.km(days[k].pos, days[i].pos) < 3) k++
            val free = days.subList(i, k).filter { it.free }
            if (free.size >= 4) for (n in 2 until free.size step 3) {
                val s = outingsFrom(days[i].pos, beds, taken + out.values.map { it.pos }).firstOrNull() ?: break
                out[free[n].date] = s
            }
            i = k
        }
        return out
    }

    /** Quanto vale un parco partendo da [from]: la notorietà conta più della strada, perché ci si va apposta per tutto il giorno. */
    fun parkWorth(p: Place, from: LatLon) = 20 * kotlin.math.ln(1.0 + p.fame) - .15 * Geo.estimateMinutes(from, p.pos)
    /** Quanti giorni al parco stanno bene in un viaggio con [free] giorni liberi. */
    fun parkDays(free: Int) = maxOf(1, free / 5)

    /**
     * Quando andare al parco, per chi l'ha scelto: i migliori raggiungibili, un giorno intero ciascuno, lasciando almeno un giorno libero per il resto. Di solito un feriale, che ha meno coda.
     * [busy]: giorni già destinati ad altro. [need]: quanti giorni liberi nello stesso posto servono per rinunciare a uno. [parks]: i parchi vicino a un punto. [had]: ciò che è già in programma o prenotato.
     */
    fun parks(days: List<Base>, busy: Set<LocalDate>, need: Int, parks: Map<LatLon, List<Place>>, had: List<Place> = emptyList()): Map<LocalDate, Place> {
        val stays = ArrayList<List<Base>>(); var i = 0
        while (i < days.size) { var k = i + 1; while (k < days.size && Geo.km(days[k].pos, days[i].pos) < 3) k++; stays += days.subList(i, k).filter { it.free && it.date !in busy }; i = k }
        val good = stays.filter { it.size >= need }; val out = LinkedHashMap<LocalDate, Place>(); val used = HashMap<List<Base>, Int>()
        val all = good.flatMap { s -> parks[s[0].pos].orEmpty().filter { it.fullDay }.map { p -> Triple(s, p, parkWorth(p, s[0].pos)) } }.filter { it.third >= 15 }.sortedByDescending { it.third }
        val old = had.filter { it.fullDay }.distinctBy { it.wikidata ?: it.id }
        for ((s, p, _) in all) {
            if (out.size + old.size >= parkDays(good.sumOf { it.size })) break
            if ((out.values + old).any { Match.overlap(it, p) } || (used[s] ?: 0) >= maxOf(1, s.size / 4)) continue
            val d = s.map { it.date }.filter { it !in out && Season.open(p, it) && OpeningHours.intervals(p.hours, it)?.isEmpty() != true }
                .minByOrNull { d -> (if (d.dayOfWeek.value >= 6) 10 else 0) + Math.abs(s.indexOfFirst { it.date == d } - s.size / 2) } ?: continue
            out[d] = p; used[s] = (used[s] ?: 0) + 1
        }
        return out
    }

    /** Quanto allargare la ricerca: più giorni nello stesso posto, più luoghi diversi servono. */
    fun radius(days: Int) = if (days <= 2) 5000 else if (days <= 4) 7000 else 10000
}
