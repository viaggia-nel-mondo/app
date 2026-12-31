package it.viaggio.giappone.core

import java.time.LocalDate
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/** Un posto dove si è stati. Vale per tutti i viaggi e resta anche se il viaggio si elimina. */
data class SeenPlace(val id: String, val name: String, val pos: LatLon, val cat: Cat? = null, val day: LocalDate? = null) {
    fun toJson(): JSONObject = JSONObject().put("id", id).put("n", name).put("a", pos.lat).put("o", pos.lon).putOpt("c", cat?.name).putOpt("d", day?.toString())
    /** "Fushimi Inari" segnato a mano e "Fushimi Inari Taisha" riconosciuto lì accanto sono lo stesso posto. */
    fun same(p: Place) = id == p.id || Geo.km(pos, p.pos) < .15 && maxOf(Match.score(name, p.name), Match.score(p.name, name)) >= .75

    companion object {
        const val KEY = "seen"; const val REGIONS = "seenreg"
        fun of(p: Place, day: LocalDate?) = SeenPlace(p.id, p.name, p.pos, p.cat, day)
        fun list(json: String?): List<SeenPlace> = json?.let { JSONArray(it).objects().map { o ->
            val at = LatLon(o.getDouble("a"), o.getDouble("o")); require(at.lat in -90.0..90.0 && at.lon in -180.0..180.0)
            SeenPlace(o.getString("id"), o.getString("n").take(120), at, o.str("c")?.let(Cat::valueOf), o.str("d")?.let(LocalDate::parse))
        } }.orEmpty()
        fun json(l: List<SeenPlace>): String = JSONArray(l.map { it.toJson() }).toString()
        /** Le regioni segnate a mano: vero se aggiunta, falso se tolta nonostante un posto visto. */
        fun regions(json: String?): Map<String, Boolean> = json?.let { s -> JSONObject(s).let { o -> o.keys().asSequence().associateWith { k -> o.getJSONObject(k).getBoolean("x") } } }.orEmpty()
        fun json(m: Map<String, Boolean>): String = JSONObject().apply { m.toSortedMap().forEach { (k, v) -> put(k, JSONObject().put("x", v)) } }.toString()
    }
}

/** Tre gradini per medaglia: bronzo, argento, oro. */
class Medal(val emoji: String, val name: String, val unit: (Int) -> String, val have: Int, val steps: List<Int>, private val said: ((Int, Int?) -> String)? = null) {
    val level = steps.count { have >= it }
    val next: Int? = steps.getOrNull(level)
    val rank: String? = ranks.getOrNull(level - 1)
    val goal: String get() = said?.invoke(have, next)?.let { it + if (next != null) " per ${toward[level]}" else "" } ?: next?.let { "$have su ${unit(it)} per ${toward[level]}" } ?: unit(have)
    /** Quanto manca al gradino che viene, da 0 a 1. */
    val progress: Float = next?.let { have.toFloat() / it } ?: 1f
    companion object { private val ranks = listOf("Bronzo", "Argento", "Oro"); private val toward = listOf("il bronzo", "l'argento", "l'oro") }
}

/** "il 6%", "l'8%": davanti a otto, undici e ottanta l'articolo si apostrofa. */
fun percent(n: Int, il: String = "il ", l: String = "l'") = (if (n == 1 || n == 8 || n == 11 || n in 80..89) l else il) + "$n%"

/** Tutto quello che si ricava dai posti visti. */
class Album private constructor(val places: List<SeenPlace>, val regionOf: Map<String, Region?>, val regions: Set<String>, val countries: List<Country>) {
    class Country(val cc: String, val seen: Set<String>, val total: Int) {
        val name get() = Land.name(cc)
        val part = if (total == 0) 0f else seen.size.toFloat() / total
        /** Una regione su 95 non è lo zero per cento. */
        val percent = if (seen.isEmpty()) 0 else (part * 100).toInt().coerceAtLeast(1)
        val text get() = "${seen.size} ${Atlas.word(cc, seen.size)} su $total"
    }

    val medals: List<Medal> = run {
        fun cat(c: Cat) = places.count { it.cat == c }
        fun n(one: String, many: String) = { x: Int -> if (x == 1) "1 $one" else "$x $many" }
        val busy = places.mapNotNull { it.day }.groupingBy { it }.eachCount().values.maxOrNull() ?: 0
        // Un paese grande quanto una città non vale come paese completato.
        val best = countries.filter { it.total >= 5 }.maxOfOrNull { it.percent } ?: 0
        listOf(
            Medal("🧭", "Esploratore", n("posto", "posti"), places.size, listOf(1, 20, 100)),
            Medal("🚩", "Giro delle regioni", n("regione", "regioni"), regions.size, listOf(3, 10, 40)),
            Medal("🌍", "Giramondo", n("paese", "paesi"), countries.size, listOf(2, 6, 20)),
            Medal("🏆", "Paese completo", { "$it%" }, best, listOf(25, 50, 100)) { x, to -> if (to == null) "Un paese visto tutto" else "Il più visto è ${percent(x, "al ", "all'")}: $to%" },
            Medal("⛩️", "Templi e chiese", n("visitato", "visitati"), cat(Cat.TEMPIO), listOf(3, 10, 30)),
            Medal("🏛️", "Musei", n("museo", "musei"), cat(Cat.MUSEO), listOf(2, 8, 25)),
            Medal("🌳", "Parchi", n("parco", "parchi"), cat(Cat.PARCO), listOf(2, 8, 25)),
            Medal("🌇", "Panorami", n("panorama", "panorami"), cat(Cat.PANORAMA), listOf(2, 6, 15)),
            Medal("🍜", "Buongustaio", n("locale", "locali"), cat(Cat.CIBO) + cat(Cat.BAR), listOf(3, 10, 30)),
            Medal("👟", "Giornata piena", { "$it posti in un giorno" }, busy, listOf(3, 5, 8)),
        )
    }
    val won get() = medals.sumOf { it.level }

    companion object {
        fun of(places: List<SeenPlace>, byHand: Map<String, Boolean>): Album {
            val at = places.associate { it.id to Atlas.land(it.pos) }
            val on = (at.values.mapNotNull { it?.id } + byHand.filterValues { it }.keys.filter { Atlas.find(it) != null }).toSet() - byHand.filterValues { !it }.keys
            val l = on.groupBy { Atlas.find(it)!!.cc }.map { (cc, ids) -> Country(cc, ids.toSet(), Atlas.of(cc).size) }.sortedWith(compareByDescending<Country> { it.seen.size }.thenBy { it.name })
            return Album(places, at, on, l)
        }
        /** Un valore rovinato non deve impedire l'apertura dell'app. */
        fun places(json: String?): List<SeenPlace> = try { SeenPlace.list(json) } catch (_: JSONException) { emptyList() } catch (_: RuntimeException) { emptyList() }
        fun byHand(json: String?): Map<String, Boolean> = try { SeenPlace.regions(json) } catch (_: JSONException) { emptyMap() } catch (_: RuntimeException) { emptyMap() }
    }
}

/** Riconosce che si è davvero in un posto: fermi, con una posizione precisa e abbastanza vicini. */
object Arrival {
    private const val MINE_KM = .12
    /** Un luogo solo trovato sulla mappa conta se è conosciuto e ci si è sopra: in città ce n'è uno a ogni angolo. */
    private const val AROUND_KM = .08
    private const val AIRPORT_KM = 4.0
    fun still(accuracy: Float, speed: Float?) = accuracy in 0f..60f && (speed == null || speed < 2.5f)

    fun place(at: LatLon, mine: List<Place>, around: List<Place>): Place? =
        mine.filter { it.cat != Cat.SERVIZI && Geo.km(at, it.pos) <= MINE_KM }.minByOrNull { Geo.km(at, it.pos) } ?:
            // Il più noto, non il più vicino: chi è al cancello sta visitando il santuario. Un'"attrazione" generica di cui non si sa nulla non conta.
            around.filter { it.cat.sight && (it.fame > 0 || it.wikidata != null || it.cat != Cat.ATTRAZIONE) && Geo.km(at, it.pos) <= AROUND_KM }.maxWithOrNull(compareBy<Place> { it.fame }.thenBy { it.cat != Cat.ATTRAZIONE }.thenByDescending { Geo.km(at, it.pos) })

    /** Uno scalo non è una visita: dentro un aeroporto la regione non conta. */
    fun region(at: LatLon): Region? = if (Airport.all.any { it.main && Geo.km(it.pos, at) < AIRPORT_KM }) null else Atlas.at(at)
}
