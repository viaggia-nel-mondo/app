package it.viaggio.giappone.core

import java.time.DateTimeException
import java.time.ZoneId
import java.util.Locale
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.pow

/** Un paese con il fuso del punto da cui è stato ricavato: negli Stati Uniti il codice è uno, i fusi no. */
data class Land(val code: String, val zone: ZoneId) {
    val label: String get() = name(code)
    val flag: String get() = flag(code)
    val japan get() = code == "JP"
    val italy get() = code == "IT"
    /** Lingue in cui chiedere i nomi: dove si scrive con altre lettere l'inglese si legge, i caratteri locali no. */
    val language get() = if (code == "IT") "it" else if (code == "JP") "en" else "it,en"
    /** Una riga da tenere nelle preferenze. */
    fun save() = "$code|${zone.id}"

    companion object {
        val GIAPPONE = Land("JP", ZoneId.of("Asia/Tokyo"))
        val ITALIA = Land("IT", ZoneId.of("Europe/Rome"))
        /** Dove si sta usando l'app: decide il fuso di "oggi" e "adesso". */
        @Volatile var now = ITALIA
        fun of(p: LatLon): Land = World.at(p)
        /** Comprende i valori scritti dalle versioni fino alla 1.8. */
        fun read(s: String?): Land? = when (s) {
            null -> null; "GIAPPONE" -> GIAPPONE; "ITALIA" -> ITALIA
            else -> try { s.split('|').let { Land(it[0], ZoneId.of(it[1])) } } catch (_: DateTimeException) { null } catch (_: IndexOutOfBoundsException) { null }
        }
        fun name(code: String): String = Locale("", code).getDisplayCountry(Locale.ITALIAN).ifBlank { code }
        fun flag(code: String): String = if (code.length != 2) "🌍" else code.uppercase().map { String(Character.toChars(0x1F1E6 + (it - 'A'))) }.joinToString("")
    }
}
val ZONE: ZoneId get() = Land.now.zone
/** Fuso orario di un punto. */
val LatLon.zone: ZoneId get() = Land.of(this).zone

/**
 * Un aeroporto, dal più noto al meno noto. Sigle e nomi vengono da Wikidata e OurAirports (pubblico dominio). Il punto, da OpenStreetMap,
 * è la stazione o il terminal e non la pista: da lì si cercano i mezzi. La tabella la preparano gli script tools\aeroporti-*.ps1.
 * [local], [words] e [alone] servono a riconoscerlo nel testo delle mail: ci sono solo per il Giappone.
 * [also]: il nome inglese della città. [small]: piccolo o senza voli di linea. [closed]: chiuso, serve solo a capire in che paese si è.
 */
class Airport(
    val code: String, val name: String, val city: String, val cc: String, val pos: LatLon, val zone: ZoneId, val local: String = "", val words: String = "", val alone: Boolean = false,
    val also: String = "", val small: Boolean = false, val closed: Boolean = false,
) {
    val main get() = !small && !closed
    /** Vero se in un testo già passato da [plain] c'è anche la città: tre lettere da sole possono essere una parola qualunque. */
    internal fun told(text: String) = listOf(plain(city), plain(also)).any { it.length > 3 && Regex("\\b" + Regex.escape(it) + "\\b").containsMatchIn(text) }
    val area get() = city
    val label get() = "$city ($code)"

    companion object {
        private fun jp(code: String, name: String, local: String, city: String, pos: LatLon, words: String, alone: Boolean = false) = Airport(code, name, city, "JP", pos, Land.GIAPPONE.zone, local, words, alone)
        val japan = listOf(
            jp("HND", "Aeroporto di Tokyo Haneda", "東京国際空港（羽田空港）", "Tokyo", LatLon(35.5498, 139.7861), "Haneda|羽田", true),
            jp("NRT", "Aeroporto di Tokyo Narita", "成田国際空港", "Tokyo", LatLon(35.7651, 140.3859), "Narita|成田", true),
            jp("KIX", "Aeroporto di Osaka Kansai", "関西国際空港", "Osaka", LatLon(34.4358, 135.2435), "Kansai|関西国際", true),
            jp("ITM", "Aeroporto di Osaka-Itami", "大阪国際空港", "Osaka", LatLon(34.7946, 135.4493), "Itami|伊丹", true),
            jp("UKB", "Aeroporto di Kobe", "神戸空港", "Kobe", LatLon(34.6373, 135.2291), "Kobe"),
            jp("NGO", "Aeroporto di Nagoya Centrair", "中部国際空港", "Nagoya", LatLon(34.8599, 136.8162), "Centrair|Chubu", true),
            jp("CTS", "Aeroporto di Sapporo New Chitose", "新千歳空港", "Sapporo", LatLon(42.7878, 141.6809), "Chitose", true),
            jp("FUK", "Aeroporto di Fukuoka", "福岡空港", "Fukuoka", LatLon(33.5973, 130.4482), "Fukuoka"),
            jp("OKA", "Aeroporto di Okinawa Naha", "那覇空港", "Okinawa", LatLon(26.2065, 127.6522), "Naha"),
            jp("HIJ", "Aeroporto di Hiroshima", "広島空港", "Hiroshima", LatLon(34.4398, 132.9186), "Hiroshima"),
            jp("KMQ", "Aeroporto di Komatsu", "小松空港", "Kanazawa", LatLon(36.4019, 136.4135), "Komatsu"),
            jp("SDJ", "Aeroporto di Sendai", "仙台空港", "Sendai", LatLon(38.1372, 140.9290), "Sendai"),
            jp("KOJ", "Aeroporto di Kagoshima", "鹿児島空港", "Kagoshima", LatLon(31.8012, 130.7162), "Kagoshima"),
        )
        /** La parte da togliere al nome quando la città non c'è. */
        private val kindOf = Regex("(?i)^(?:nuovo )?aeroporto(?: internazionale)?(?: (?:di|del|della|dello|dei|de)\\b| dell['’])?|\\s*(?:international|regional|municipal)?\\s*airport$")
        /** Tutto il mondo; per il Giappone valgono i nomi scritti a mano qui sopra. */
        val all: List<Airport> by lazy {
            val own = japan.associateBy { it.code }
            val text = Airport::class.java.getResourceAsStream("/aeroporti.txt")?.use { it.readBytes().toString(Charsets.UTF_8) }.orEmpty()
            val list = text.lineSequence().mapNotNull { l ->
                val f = l.split('|'); if (f.size < 7) return@mapNotNull null
                val town = f[2].split('/'); val kind = f.getOrNull(7)
                own[f[0]] ?: try { Airport(f[0], f[1], town[0].ifBlank { f[1].replace(kindOf, "").trim().ifBlank { f[1] } }, f[3], LatLon(f[4].toDouble(), f[5].toDouble()), ZoneId.of(f[6]), also = town.getOrElse(1) { "" }, small = kind == "m", closed = kind == "x") } catch (_: DateTimeException) { null }
            }.toList()
            list + japan.filter { j -> list.none { it.code == j.code } }
        }
        private val byCode by lazy { all.associateBy { it.code } }
        fun of(code: String?): Airport? = byCode[code?.trim()?.uppercase()]

        private val place = Regex("(?i)airport|aeroporto|arpt|空港|terminal")
        private val known by lazy { japan.map { Triple(it, Regex("\\b${it.code}\\b"), Regex("(?i)${it.words}")) } }
        fun findJapan(line: String): Airport? = known.firstOrNull { it.second.containsMatchIn(line) }?.first ?: known.firstOrNull { (a, _, w) -> (a.alone || place.containsMatchIn(line)) && w.containsMatchIn(line) }?.first
        // "Doha (DOH-Hamad)", "(MXP)", oppure la sigla da sola: tre lettere in mezzo a una frase possono essere qualunque cosa.
        private val sign = Regex("\\(([A-Z]{3})\\b|^([A-Z]{3})$|^([A-Z]{3})\\s*[-–,:]|\\bIATA\\b.*\\b([A-Z]{3})$|[-–,]\\s*([A-Z]{3})$")
        /** L'aeroporto scritto in una riga di una mail o di una carta d'imbarco. */
        fun find(line: String): Airport? = findJapan(line) ?: sign.findAll(line.trim()).firstNotNullOfOrNull { m -> m.groupValues.drop(1).firstOrNull { it.isNotEmpty() }?.let(::of)?.takeIf { it.main || it.told(plain(line)) } }

        internal fun plain(s: String) = java.text.Normalizer.normalize(s, java.text.Normalizer.Form.NFKD).replace(Regex("[\\u0300-\\u036f]"), "").lowercase()
        private class Key(val air: Airport, val city: String, val name: String, val also: String)
        private val index by lazy { all.map { Key(it, plain(it.city), plain(it.name), plain(it.also)) } }
        /** Per la casella di ricerca: sigla esatta, poi città, poi nome. A parità vince il più noto; uno chiuso esce solo scrivendo la sua sigla. */
        fun search(q: String, max: Int = 6): List<Airport> {
            val t = plain(q.trim()); if (t.length < 2) return emptyList()
            val word = Regex("\\b" + Regex.escape(t))
            return index.mapNotNull { k -> val r = if (k.air.code.lowercase() == t) 0 else if (k.air.closed) return@mapNotNull null else if (k.city == t || k.also == t) 1 else if (k.city.startsWith(t) || k.also.startsWith(t)) 2 else if (word.containsMatchIn(k.name) || word.containsMatchIn(k.city) || word.containsMatchIn(k.also)) 3 else return@mapNotNull null; k.air to r }
                .sortedBy { it.second }.take(max).map { it.first }
        }
    }
}

/**
 * Paese e fuso di un punto, anche senza rete. Conta prima quanto hanno risposto i servizi per un punto vicino,
 * poi gli aeroporti intorno: accanto a un confine può sbagliare, finché non c'è una risposta vera.
 */
object World {
    private class Seen(val pos: LatLon, val land: Land)
    private const val MAX = 400
    private const val NEAR_KM = 4.0
    @Volatile private var seen: List<Seen> = emptyList()

    /** Vero se il punto è nuovo e l'elenco va salvato. */
    @Synchronized fun learn(p: LatLon, code: String?, zone: String?): Boolean {
        if (code == null || code.length != 2 || zone == null) return false
        val z = try { ZoneId.of(zone) } catch (_: DateTimeException) { return false }
        val l = Land(code.uppercase(), z)
        if (seen.any { Geo.km(it.pos, p) < NEAR_KM / 2 && it.land == l }) return false
        seen = (seen.filter { Geo.km(it.pos, p) >= NEAR_KM / 2 } + Seen(p, l)).takeLast(MAX); done.clear()
        return true
    }
    val empty get() = seen.isEmpty()
    fun known(p: LatLon) = seen.any { Geo.km(it.pos, p) < NEAR_KM / 2 }
    fun save(): String = seen.joinToString(";") { "%.3f,%.3f,%s".format(Locale.US, it.pos.lat, it.pos.lon, it.land.save()) }
    fun load(s: String?) {
        seen = s.orEmpty().split(';').mapNotNull { e -> val f = e.split(','); if (f.size != 3) null else try { Land.read(f[2])?.let { Seen(LatLon(f[0].toDouble(), f[1].toDouble()), it) } } catch (_: NumberFormatException) { null } }; done.clear()
    }

    /** I punti già calcolati: lo stesso si chiede a ogni riga da disegnare. */
    private val done = java.util.concurrent.ConcurrentHashMap<LatLon, Land>()
    fun at(p: LatLon): Land = done[p] ?: seen.let { s -> find(p).also { if (done.size > 500) done.clear(); if (s === seen) done[p] = it } }
    private fun find(p: LatLon): Land {
        seen.minByOrNull { Geo.km(it.pos, p) }?.takeIf { Geo.km(it.pos, p) < NEAR_KM }?.let { return it.land }
        // Vicino a un confine l'aeroporto più vicino inganna: Como sta accanto a Lugano.
        if (Curated.italy.any { Geo.km(it.second, p) < NEAR_KM }) return Land.ITALIA
        val near = around(p)
        // Il rettangolo del Giappone tocca Corea e Russia: lì decide l'aeroporto più vicino.
        if (Geo.inJapan(p) && near.firstOrNull()?.first?.cc !in setOf("KR", "KP", "RU")) return Land.GIAPPONE
        if (near.isEmpty()) return Land.now
        val score = near.groupBy { it.first.cc }.map { (c, l) -> c to l.sumOf { 1 / (it.second + 5).pow(1.5) } }.sortedByDescending { it.second }; var cc = score[0].first
        // L'aeroporto di Basilea sta in Francia: con due paesi vicini decide la mappa dei confini, se quel paese lo conosce (Gibilterra no).
        if (score.size > 1 && Atlas.of(cc).isNotEmpty()) Atlas.at(p)?.cc?.let { c -> if (score.any { it.first == c }) cc = c }
        return near.first { it.first.cc == cc }.first.let { Land(it.cc, it.zone) }
    }

    /** I sei aeroporti più vicini con la distanza; prima si scartano quelli lontani senza fare conti pesanti. */
    private fun around(p: LatLon): List<Pair<Airport, Double>> {
        for (deg in listOf(4.0, 15.0, 90.0)) {
            val dx = deg / cos(Math.toRadians(p.lat)).coerceAtLeast(.15)
            val l = Airport.all.filter { a -> abs(a.pos.lat - p.lat) < deg && abs(a.pos.lon - p.lon).let { minOf(it, 360 - it) } < dx }
            if (l.size >= 6 || deg == 90.0) return l.map { it to Geo.km(it.pos, p) }.sortedBy { it.second }.take(6)
        }
        return emptyList()
    }
}
