package it.viaggio.giappone.net

import it.viaggio.giappone.core.*
import java.io.IOException
import kotlinx.coroutines.delay
import org.json.JSONException

/** Dà una posizione ai nomi importati. [Hit.sure] è falso quando il risultato somiglia poco: allora decide l'utente. */
class Finder(private val transit: Transit) {
    data class Hit(val pos: LatLon, val label: String, val sure: Boolean)
    private val areas = HashMap<String, LatLon?>()
    private var last = 0L
    private var budget = 0
    private var refused = 0
    /** Paese del viaggio, se si sa: evita gli omonimi dall'altra parte del mondo. */
    private var cc: String? = null
    private var around: LatLon? = null
    /** La via dell'indirizzo, quando la mappa non conosce il numero civico. Se è lunga torna a pezzi. */
    private var roads = emptyList<Found>()
    /** L'indirizzo di questo posto non si è potuto controllare bene: si è fatto con la riserva, o senza. */
    private var unread = false

    /** Da chiamare a ogni importazione: lascia comunque ai percorsi buona parte delle ricerche giornaliere. */
    fun begin(country: String?, centre: LatLon?) { if (country != cc) areas.clear(); cc = country; around = centre; budget = 250; refused = 0 }

    /** Con decine di luoghi in fila Wikipedia rifiuta le richieste ravvicinate: si va piano, e dopo due rifiuti si fa senza. */
    private suspend fun wiki(q: String): List<Found> {
        if (refused >= 2) return emptyList()
        delay((last + 1500 - System.currentTimeMillis()).coerceIn(0, 1500))
        return try { transit.landmarks(q, cc) } catch (_: IOException) { refused++; emptyList() } finally { last = System.currentTimeMillis() }
    }
    private suspend fun map(q: String, near: LatLon?): List<Found> = if (budget-- <= 0) emptyList() else quiet { transit.search(q, near ?: around, cc = cc) }

    private suspend fun area(name: String): LatLon? {
        if (name.isBlank()) return null
        if (cc == null || cc == "JP") Curated.cities.firstOrNull { it.first.equals(name.trim(), true) }?.let { return it.second }
        (Curated.world + Curated.italy).firstOrNull { it.first.equals(name.trim(), true) && (cc == null || Land.of(it.second).code == cc) }?.let { return it.second }
        Curated.stopovers.firstOrNull { it.name.equals(name.trim(), true) }?.let { return it.pos }
        return areas.getOrPut(name.lowercase()) { (map(name, null).ifEmpty { wiki(name) }).firstOrNull { Match.score(name, it.name) >= .6 }?.pos }
    }
    private suspend fun quiet(f: suspend () -> List<Found>): List<Found> = try { f() } catch (_: IOException) { emptyList() }

    /** [zone]: zona approssimativa già nota, per esempio da un link di Google Maps. Conta più del paese del viaggio. */
    suspend fun find(name: String, localName: String, address: String, area: String, food: Boolean, hotel: Boolean = false, zone: LatLon? = null): Hit? {
        // Trovato solo per nome, senza poter guardare l'indirizzo che c'era: meglio farlo confermare.
        if (zone == null) return seek(name, localName, address, area, food, hotel, null)?.let { if (unread && hotel) it.copy(sure = false) else it }
        val trip = cc; cc = null
        return try { seek(name, localName, address, "", food, hotel, zone) ?: Hit(zone, "in questa zona", false) } finally { cc = trip }
    }

    private suspend fun seek(name: String, localName: String, address: String, area: String, food: Boolean, hotel: Boolean, zone: LatLon?): Hit? {
        // L'hotel sta nella città del suo indirizzo: uno che si chiama quasi uguale altrove non va proposto.
        val town = if (hotel && zone == null && area.isBlank()) town(address) else null
        val near = zone ?: town ?: area(area)
        // Trovata la via dell'hotel, conta quella: chi si chiama quasi uguale dall'altra parte della città, o in un'altra città, non è lui.
        var street = emptyList<LatLon>()
        fun ok(f: Found) = if (street.isNotEmpty()) street.any { Geo.km(it, f.pos) < 2 } else near == null || Geo.km(near, f.pos) < if (zone != null) 6 else if (town != null) 30 else 80
        // Senza paese né città un nome uguale può essere ovunque: meglio farlo confermare.
        val blind = near == null && cc == null && address.isBlank()
        var best: Pair<Double, Found>? = null; roads = emptyList(); unread = false
        suspend fun tryAll(q: String, sources: List<suspend (String) -> List<Found>>): Hit? {
            for (src in sources) {
                val l = src(q).filter(::ok).map { maxOf(Match.score(name, it.name), if (localName.isBlank()) 0.0 else Match.score(localName, it.name)) to it }
                // A parità di nome vale il luogo, non la fermata che si chiama come lui.
                l.maxWithOrNull(compareBy({ it.first }, { it.second.stopId == null }))?.let { if (best == null || it.first > best!!.first) best = it }
                best?.takeIf { it.first >= .75 }?.let { b ->
                    // Stesso nome in due città lontane e nessun indizio: decide Wikipedia, altrimenti l'utente.
                    val twins = (near == null || zone != null) && l.any { it.first >= b.first && Geo.km(it.second.pos, b.second.pos) > if (zone != null) 1 else 30 }
                    // Il luogo vero ha intorno fermate e posti che portano il suo nome, un omonimo no.
                    if (twins) {
                        val peers = l.filter { it.first >= b.first && it.second.stopId == b.second.stopId.takeIf { b.second.stopId == null } }.map { p -> p.second to l.count { it.first >= .75 && Geo.km(it.second.pos, p.second.pos) < 1 } }.sortedByDescending { it.second }
                        val top = peers.firstOrNull(); val rival = top?.let { x -> peers.firstOrNull { Geo.km(it.first.pos, x.first.pos) > 1 } }
                        if (top != null && top.second >= 3 && top.second > 1 + (rival?.second ?: 0)) return Hit(top.first.pos, "${top.first.name} · ${top.first.detail}", !blind)
                    }
                    // Tra omonimi quello famoso ha una voce su Wikipedia: la Tour Eiffel vera, non la copia in un altro comune.
                    if (twins && !food && !hotel) wiki(name).filter(::ok).filter { Match.score(name, it.name) >= .75 || l.any { m -> m.first >= b.first && Geo.km(m.second.pos, it.pos) < .3 } }.takeIf { it.isNotEmpty() }?.first()?.let { w -> return Hit(w.pos, "${w.name} · ${w.detail}", !blind) }
                    return Hit(b.second.pos, "${b.second.name} · ${b.second.detail}", !blind && !twins)
                }
            }
            return null
        }
        // Un indirizzo in giapponese con il numero civico è il dato più preciso che si possa avere.
        val exact = if (address.any { it.code in 0x3040..0x9fff } && address.any { it.isDigit() }) quiet { transit.address(clean(address)) }.firstOrNull(::ok) else (latin(address) ?: western(address, near ?: around, near != null))?.takeIf(::ok)
        if (hotel) street = roads.filter { ok(it) && onRoad(it, address, town != null) }.map { it.pos }
        val wiki: suspend (String) -> List<Found> = { wiki(it) }
        val map: suspend (String) -> List<Found> = { map(it, street.firstOrNull() ?: near) }
        // La mappa conosce quasi tutto; Wikipedia aiuta con i nomi italiani dei luoghi famosi.
        val sources = if (hotel || food) listOf(map) else listOf(map, wiki)
        if (exact != null) {
            // Per hotel e ristoranti vale il civico; un parco o un tempio grande si trova meglio per nome, purché sia lì vicino.
            val big = if (hotel || food) null else tryAll(name, sources) ?: if (localName.isBlank()) null else tryAll(localName, sources)
            return big?.takeIf { Geo.km(it.pos, exact.pos) < 3 } ?: Hit(exact.pos, exact.name, exact.name.any { it == '番' || it == '号' } || !Geo.inJapan(exact.pos))
        }
        for (q in listOf(name, localName, if (area.isBlank()) "" else "$name $area").filter { it.length >= 2 }.distinct()) tryAll(q, sources)?.let { return it }
        // Il nome non si trova: il quartiere del codice postale è più vicino al vero di un nome che somiglia appena.
        if (hotel && best.let { it == null || it.first < .6 }) quarter(address)?.takeIf(::ok)?.let { return Hit(it.pos, "${it.name}, solo il quartiere", false) }
        // Così anche la via senza il numero: è a pochi passi, e l'utente la conferma.
        roads.firstOrNull(::ok)?.takeIf { (best?.first ?: 0.0) < .6 }?.let { return Hit(it.pos, "${it.name}, senza il numero civico", false) }
        return best?.takeIf { it.first > .3 }?.let { Hit(it.second.pos, "${it.second.name} · ${it.second.detail}", false) }
    }

    /** La città scritta nell'indirizzo, solo se è un pezzo intero: in "Via Roma 5, Milano" conta Milano. */
    internal fun town(address: String): LatLon? {
        val l = address.split(',', '\n').map { it.replace(Regex("\\S*\\d\\S*"), " ").replace(Regex("\\s\\(?[A-Z]{2}\\)?\\s*$"), " ").trim() }.filter { it.length >= 3 }
        val names = (if (cc == null || cc == "JP") Curated.cities else emptyList()) + Curated.world + Curated.italy
        return l.asReversed().firstNotNullOfOrNull { s -> val n = Towns.italian(s); names.firstOrNull { it.first.equals(n, true) && (cc == null || Land.of(it.second).code == cc) }?.second }
    }
    private suspend fun quarter(address: String): Found? {
        val zip = Romaji.zip(address) ?: return null; val q = try { transit.postal(zip) } catch (_: IOException) { null } catch (_: JSONException) { null } ?: return null
        return quiet { transit.address(q) }.firstOrNull() ?: map(q, town(address)).firstOrNull()
    }

    private fun plain(s: String) = java.text.Normalizer.normalize(s.lowercase(), java.text.Normalizer.Form.NFD).replace(Regex("\\p{M}"), "").replace(Regex("[^\\p{L}\\d]+"), " ").trim()
    /** Lo stesso numero civico. Quelli che fanno parte del nome, come in "Via 4 Novembre 10", non contano. */
    internal fun sameDoor(text: String, road: String, address: String): Boolean {
        fun numbers(s: String) = Regex("(?<![\\p{L}\\d])\\d+[a-z]?\\b").findAll(" ${plain(s)} ".replaceFirst(" ${plain(road)} ", " ")).map { it.value }.toSet()
        return (numbers(text) intersect numbers(address)).isNotEmpty()
    }

    /** Indirizzo fuori dal Giappone: vale solo se il risultato ha lo stesso numero civico. [placed]: [near] è la città dell'indirizzo, non una zona qualsiasi del viaggio. */
    private suspend fun western(a: String, near: LatLon?, placed: Boolean): Found? {
        if (cc == "JP" || a.length < 8 || a.none(Char::isDigit) || Regex("(?i)\\b(?:Japan|Giappone)\\b").containsMatchIn(a) || budget-- <= 0) return null
        val l = try { transit.photon(a, near, cc) } catch (_: IOException) { unread = true; emptyList() }
        // "Strand, London": a volte tornano solo i negozi della via, e anche loro dicono dov'è.
        val all = l + l.filter { it.road.isNotEmpty() }.map { it.copy(name = it.road) }
        roads = all.filter { onRoad(it, a, false) }.ifEmpty { if (near == null) emptyList() else all.filter { onRoad(it, a, true) } }
        val same = l.filter { sameDoor("${it.name} ${it.detail}", it.road, a) }
        (same.firstOrNull { it.road.isNotEmpty() && onRoad(it.copy(name = it.road), a, true) } ?: same.firstOrNull())?.let { return it }
        if (roads.isNotEmpty()) return null
        // Di riserva c'è il servizio dei mezzi. Propone anche le vie che si somigliano, "Argyll" per "Argyle": vale solo quella giusta. Con il numero a volte la via non esce, e allora si richiede senza.
        val bare = a.split(',').map { it.replace(Regex("\\S*\\d\\S*"), " ").trim() }.filter { it.length >= 3 }.let { if (it.size > 2) it.dropLast(1) else it }.joinToString(", ")
        for (q in listOf(a, bare).filter { it.length >= 5 }.distinct()) {
            val s = quiet { transit.addresses(q, near, cc) }.filter { onRoad(it.copy(name = it.road), a, placed) && (!placed || near == null || Geo.km(near, it.pos) < 30) }
            if (s.isEmpty()) continue
            unread = !placed; roads = s.map { it.copy(name = it.road) }
            s.firstOrNull { sameDoor(it.name, it.road, a) }?.let { return it }
        }
        return null
    }
    private val office = Regex("\\b(?:city|county|greater|borough|municipality|metropolitan|province|of|capitale|comune di|provincia di|citta metropolitana di)\\b")
    /** Il nome trovato è proprio la via scritta nell'indirizzo. Senza sapere la città, deve esserci anche quella. */
    internal fun onRoad(f: Found, address: String, placed: Boolean): Boolean {
        val a = " ${plain(address)} "; val n = plain(f.name); if (n.length < 5 || " $n " !in a) return false; if (placed) return true
        // La città si cerca nel resto: in "Via Torino 5, Pinerolo" Torino è solo il nome della via. Vale anche con il nome italiano, "Seville" per "Siviglia".
        val rest = a.replaceFirst(" $n ", " ") + address.split(',').map { it.replace(Regex("\\S*\\d\\S*"), " ").trim() }.mapNotNull { s -> Towns.italian(s).takeIf { it != s } }.joinToString(" ") { plain(it) } + " "
        // Il paese non basta: in Gran Bretagna di Argyle Street ce ne sono tante.
        val land = plain(Land.name(Land.of(f.pos).code))
        return f.detail.split(',', '·').map { plain(it).replace(office, " ").replace(Regex(" +"), " ").trim() }.any { it.length >= 3 && it != land && " $it " in rest }
    }

    /** "2-13-5 Nihombashi-Kayabacho, 103-0025": il codice postale dà il quartiere, il resto è il civico. Vale solo se si trova l'isolato. */
    private suspend fun latin(a: String): Found? {
        val zip = Romaji.zip(a) ?: return null; val block = Romaji.block(a) ?: return null
        val quarter = try { transit.postal(zip) } catch (_: IOException) { null } catch (_: JSONException) { null } ?: return null
        return quiet { transit.address(quarter + block) }.firstOrNull { it.name.any { c -> c == '番' || c == '号' } }
    }

    /** "…梅田1-1-3 大阪駅前第3ビル 33F": piano e palazzo confondono l'archivio degli indirizzi. */
    private fun clean(a: String): String = java.text.Normalizer.normalize(a, java.text.Normalizer.Form.NFKC).replace(Regex("〒?\\d{3}-\\d{4}\\s*"), "").trim().let { s -> Regex("^.*?\\d+(?:[-‐－丁目番地号の]+\\d+)*").find(s.replace(" ", "\u0001").substringBefore("\u0001").takeIf { it.any(Char::isDigit) } ?: s)?.value ?: s }
}