package it.viaggio.giappone.core

import java.time.LocalDate
import java.time.LocalTime

/**
 * Gli impegni che occupano tutta la giornata: un parco a tema, una gita di un giorno, o ciò che l'utente ha segnato così.
 * Quel giorno è bloccato: non si propone altro, si calcolano solo i mezzi per andare e tornare.
 */
object Whole {
    /** Da qui in su una prenotazione riempie il giorno. */
    const val LONG = 300
    /** La durata scritta quando l'utente segna "Occupa tutta la giornata", e quando dice che non è così. */
    const val ALL = 480
    const val SHORT = 180
    /** Un ingresso serale non blocca la giornata. */
    private val evening = LocalTime.of(15, 0)

    class Day(val name: String, val wish: Wish?, val ticket: Ticket?) {
        val id get() = wish?.place?.id ?: ("tutto/" + (wish?.id ?: ticket!!.id))
        val time get() = wish?.time ?: ticket?.time
        val where get() = ticket?.from.orEmpty()
    }

    private val parks = Regex("(?i)parco (a tema|tematico|acquatico|((di|dei) )?divertiment)|theme park|amusement park|water ?park|a[cq]?qua ?park|disney ?land|disney ?sea|disney (world|resort)|walt disney studios|universal(['’]s)? (studios|orlando|islands|epic)|\\busj\\b|magic kingdom|\\bepcot\\b|ghibli park|parco ghibli|gardaland|mirabilandia|rainbow magicland|leolandia|cinecitt[aà] world|zoomarine|port ?aventura|europa[- ]park|efteling|phantasialand|parc ast[eé]rix|futuroscope|puy du fou|siam park|alton towers|thorpe park|legoland|everland|lotte world|fuji[- ]?q|nagashima spa ?land|six flags|busch gardens|sea ?world|ocean park|dollywood|cedar point|ディズニーランド|ディズニーシー|ユニバーサル・?スタジオ|ジブリパーク|富士急ハイランド")
    private val tours = Regex("(?i)full[- ]day|giornata intera|intera giornata|tutto il giorno|\\bday (tour|trip)\\b|日帰り")
    /** "Disneyland Hotel", "Universal CityWalk" e simili hanno il nome del parco, ma non sono il parco. */
    private val aside = Regex("(?i)hotel|resort hotel|ristorante|restaurant|\\bcena\\b|\\bpranzo\\b|dinner|parcheggio|parking|navetta|shuttle|\\bbus\\b|\\btreno\\b|\\btrain\\b|city ?walk|ikspiari|\\bstore\\b|ホテル")
    fun park(s: String) = parks.containsMatchIn(s) && !aside.containsMatchIn(s)
    /** I luna park di città e i parchi in miniatura: ci si sta qualche ora, non tutto il giorno. */
    private val little = Regex("(?i)luna ?park|luneur|\\btivoli\\b|prater\\b|tibidabo|coney island|\\bpier\\b|acclimatation|gr[öo]na lund|linnanm[äa]ki|\\bbakken\\b|dyrehavsbakken|hanayashiki|花やしき|\\btoei\\b|太秦|kidzania|dome city|cosmo ?world|idroscalo|funfair|miniatur|discovery cent(er|re)|jungfrau park")
    fun little(name: String) = little.containsMatchIn(name)
    private fun day(s: String) = park(s) || tours.containsMatchIn(s)

    fun of(w: Wish): Boolean = w.kind == WishKind.PRENOTAZIONE && w.date != null && !w.id.startsWith("volo/") && (w.time == null || w.time < evening) &&
        (w.minutes?.let { it >= LONG } ?: (day(w.name) || w.place?.let { it.cat.visitMin >= LONG || it.fullDay } == true))
    fun of(t: Ticket): Boolean = (t.kind == TicketKind.EVENTO || t.kind == TicketKind.ALTRO) && t.date != null && (t.time == null || t.time < evening) && (t.whole ?: (day(t.name) || t.name.isBlank() && park(t.from)))

    /** L'impegno che blocca il giorno [d]. Se c'è sia la prenotazione sia il biglietto vale la prenotazione, che di solito sa dov'è. */
    fun day(d: LocalDate, wishes: List<Wish>, tickets: List<Ticket>): Day? =
        wishes.filter { it.date == d && of(it) }.let { l -> l.firstOrNull { it.place != null } ?: l.firstOrNull() }?.let { w -> Day(w.name, w, tickets.firstOrNull { it.date == d && of(it) }) }
            ?: tickets.firstOrNull { it.date == d && of(it) }?.let { Day(it.title, null, it) }

    private class Known(name: String, val lat: Double, val lon: Double) { val name = Regex("(?i)$name"); val pos get() = LatLon(lat, lon) }
    /** I parchi più noti, dalle voci di Wikipedia: così i mezzi si calcolano anche se sul biglietto c'è solo il nome. Prima i nomi più precisi. */
    private val known = listOf(
        Known("disney ?sea|ディズニーシー", 35.6267, 139.8881), Known("disney ?(land|resort)|ディズニーランド", 35.6328, 139.8806), Known("disney ?land|disney resort", 48.8726, 2.7767), Known("disney ?land", 33.8100, -117.9200), Known("disney ?land", 22.3133, 114.0433), Known("disney ?land|disney resort", 31.1440, 121.6570),
        Known("epcot", 28.3710, -81.5500), Known("magic kingdom|disney world", 28.4186, -81.5811), Known("universal|usj|ユニバーサル", 34.6647, 135.4331), Known("universal", 34.1365, -118.3561), Known("universal", 28.4752, -81.4670), Known("universal", 1.2540, 103.8240),
        Known("ghibli|ジブリ", 35.1725, 137.0898), Known("fuji[- ]?q|富士急", 35.4870, 138.7800), Known("gardaland", 45.4544, 10.7139), Known("mirabilandia", 44.3372, 12.2633), Known("port ?aventura", 41.0877, 1.1577), Known("europa[- ]park", 48.2683, 7.7208),
        Known("efteling", 51.6503, 5.0481), Known("phantasialand", 50.8000, 6.8794), Known("ast[eé]rix", 49.1344, 2.5703), Known("everland", 37.2939, 127.2028), Known("lotte world", 37.5100, 127.1000),
    )
    const val NEAR_KM = 150.0
    /** Dov'è il parco, se è tra quelli noti e abbastanza vicino a dove si dorme: di Disneyland ce n'è più d'una. */
    fun known(name: String, near: LatLon): LatLon? = known.filter { it.name.containsMatchIn(name) && Geo.km(it.pos, near) < NEAR_KM }.minByOrNull { k -> known.indexOf(k) }?.pos

    /** Quanto ci si resta: fino a sera, tolto il rientro, ma si esce in tempo per una prenotazione successiva. [wanted]: la durata già scritta. */
    fun minutes(r: DayRequest, p: Place, others: List<Place>, wanted: Int?): Int {
        val start = r.fixed[p.id] ?: (r.start.toSecondOfDay() / 60 + Geo.estimateMinutes(r.from, p.pos))
        val next = others.filter { it.id != p.id }.mapNotNull { o -> r.fixed[o.id]?.takeIf { it > start }?.let { it - Geo.estimateMinutes(p.pos, o.pos) - 15 } }.minOrNull()
        val end = r.end.toSecondOfDay() / 60 - (r.back?.let { Geo.estimateMinutes(p.pos, it) } ?: 0)
        val stay = wanted?.takeIf { it != ALL } ?: maxOf(PARK_MIN, end - start)
        return (if (next == null) stay else minOf(stay, next - start)).coerceAtLeast(120) / 5 * 5
    }
}

/** La città di un alloggio, da mostrare in grande nelle giornate. I nomi trovati in rete si ricordano sul telefono. */
object Towns {
    /** Le parole con cui l'archivio delle mappe indica un luogo abitato: "place_6" o "place_capital_8" per le città grandi, "town" e "village" per le altre. Un'isola vale come meta. */
    fun settled(kind: String) = kind in setOf("city", "town", "village", "municipality", "island") || (Regex("place_(?:capital_)?(\\d+)").matchEntire(kind)?.groupValues?.get(1)?.toInt() ?: 99) <= 12
    fun region(kind: String) = kind in setOf("state", "region", "province", "county", "archipelago")

    const val KEY = "towns"
    private const val MAX = 200
    private class Town(val pos: LatLon, val name: String)
    @Volatile private var learned: List<Town> = emptyList()
    /** Le metropoli sono larghe: un hotel a Shinjuku o a Brooklyn è comunque a Tokyo o a New York. */
    private val wide = mapOf("Tokyo" to 17.0, "Londra" to 16.0, "New York" to 14.0, "Los Angeles" to 20.0, "Seul" to 13.0, "Istanbul" to 14.0, "Bangkok" to 14.0, "Singapore" to 18.0, "Dubai" to 14.0, "Città del Messico" to 13.0, "Rio de Janeiro" to 13.0, "Roma" to 11.0, "Kyoto" to 8.0, "Osaka" to 8.0, "Bali, Ubud" to 4.0, "Venezia" to 4.0, "Hakone" to 6.0, "Nikko" to 6.0)
    private val big by lazy { (Curated.world + Curated.italy + Curated.cities).distinctBy { it.first } }
    // Le soste dello Shinkansen portano il nome della stazione: qui serve quello della città.
    private val names = mapOf("Bali, Ubud" to "Ubud", "Shin-Kobe" to "Kobe")

    fun of(p: LatLon): String? = big.filter { Geo.km(it.second, p) < (wide[it.first] ?: 7.0) }.minByOrNull { Geo.km(it.second, p) }?.first?.let { names[it] ?: it }
        ?: learned.filter { Geo.km(it.pos, p) < 1.5 }.minByOrNull { Geo.km(it.pos, p) }?.name
        ?: Curated.stopovers.filter { Geo.km(it.pos, p) < 4 }.minByOrNull { Geo.km(it.pos, p) }?.name?.let { names[it] ?: it }

    /** I nomi che in italiano sono diversi da quelli inglesi. */
    private val italian = mapOf("Cologne" to "Colonia", "Munich" to "Monaco di Baviera", "Nuremberg" to "Norimberga", "Dresden" to "Dresda", "Leipzig" to "Lipsia", "Hamburg" to "Amburgo", "Frankfurt" to "Francoforte", "Frankfurt am Main" to "Francoforte", "Stuttgart" to "Stoccarda", "Mainz" to "Magonza",
        "Seville" to "Siviglia", "Zaragoza" to "Saragozza", "Cordoba" to "Cordova", "Marseille" to "Marsiglia", "Lyon" to "Lione", "Nice" to "Nizza", "Strasbourg" to "Strasburgo", "Toulouse" to "Tolosa", "Avignon" to "Avignone", "Antwerp" to "Anversa", "Brussels" to "Bruxelles", "City of Brussels" to "Bruxelles", "Ghent" to "Gand", "The Hague" to "L'Aia",
        "Edinburgh" to "Edimburgo", "City of Edinburgh" to "Edimburgo", "Dublin" to "Dublino", "Copenhagen" to "Copenaghen", "Stockholm" to "Stoccolma", "Warsaw" to "Varsavia", "Krakow" to "Cracovia", "Kraków" to "Cracovia", "Bucharest" to "Bucarest", "Belgrade" to "Belgrado", "Zagreb" to "Zagabria", "Ljubljana" to "Lubiana", "Thessaloniki" to "Salonicco", "Rhodes" to "Rodi", "Corfu" to "Corfù",
        "Zurich" to "Zurigo", "Zürich" to "Zurigo", "Geneva" to "Ginevra", "Bern" to "Berna", "Basel" to "Basilea", "Lucerne" to "Lucerna", "Salzburg" to "Salisburgo", "Porto" to "Porto", "Beijing" to "Pechino", "Guangzhou" to "Canton", "Taipei City" to "Taipei", "Ho Chi Minh City" to "Ho Chi Minh", "Hanoi" to "Hanoi", "Jakarta" to "Giacarta", "Mumbai" to "Mumbai", "New Delhi" to "Nuova Delhi",
        "Havana" to "L'Avana", "Cape Town" to "Città del Capo", "Cairo" to "Il Cairo", "Alexandria" to "Alessandria d'Egitto", "Tunis" to "Tunisi", "Algiers" to "Algeri", "Jerusalem" to "Gerusalemme", "Mecca" to "La Mecca", "Marrakesh" to "Marrakech", "Milan" to "Milano", "Rome" to "Roma", "Florence" to "Firenze", "Venice" to "Venezia", "Naples" to "Napoli", "Turin" to "Torino", "Genoa" to "Genova", "Padua" to "Padova", "Mantua" to "Mantova", "Syracuse" to "Siracusa")
    /** Le grandi città come le scrivono gli hotel, in inglese o nella loro lingua: negli elenchi stanno con il nome italiano. */
    private val abroad = mapOf("london" to "Londra", "paris" to "Parigi", "barcelona" to "Barcellona", "lisbon" to "Lisbona", "lisboa" to "Lisbona", "berlin" to "Berlino", "wien" to "Vienna", "prague" to "Praga", "praha" to "Praga", "athens" to "Atene", "seoul" to "Seul", "new york city" to "New York", "mexico city" to "Città del Messico", "ciudad de méxico" to "Città del Messico", "ubud" to "Bali, Ubud")
    fun italian(name: String): String = abroad[name.trim().lowercase()] ?: italian[name.trim()] ?: name.trim()

    private val regions = mapOf("Lombardy" to "Lombardia", "Tuscany" to "Toscana", "Piedmont" to "Piemonte", "Apulia" to "Puglia", "Sicily" to "Sicilia", "Sardinia" to "Sardegna", "Aosta Valley" to "Valle d'Aosta", "Latium" to "Lazio", "Trentino-South Tyrol" to "Trentino-Alto Adige", "South Tyrol" to "Alto Adige")
    /** Regione e città d'Italia, che le mappe danno in inglese: "Lombardy · Milan". Fuori dall'Italia "Naples" può essere in Florida, e resta com'è. */
    fun area(name: String, cc: String?): String = if (cc != "IT") name else name.trim().replace(Regex("^(?:Province|Metropolitan City) of "), "").let { regions[it] ?: italian[it] ?: it }

    /** Il nome come si legge in italiano; nullo se è scritto con altri caratteri o non dice nulla. */
    fun tidy(name: String?): String? = name?.trim()?.let { italian[it] ?: it.removeSuffix(" City").ifBlank { it } }?.takeIf { s -> s.length in 2..40 && s.any(Char::isLetter) && s.none { it in "|;,\n" || it.code > 0x24F && it.code !in 0x1E00..0x1EFF } }

    @Synchronized fun learn(p: LatLon, name: String?): Boolean {
        val n = tidy(name) ?: return false
        learned = (learned.filter { Geo.km(it.pos, p) >= .3 } + Town(p, n)).takeLast(MAX); return true
    }
    fun save(): String = learned.joinToString(";") { "%.3f,%.3f,%s".format(java.util.Locale.US, it.pos.lat, it.pos.lon, it.name) }
    fun load(s: String?) {
        learned = s.orEmpty().split(';').mapNotNull { e -> val f = e.split(','); if (f.size != 3) null else try { tidy(f[2])?.let { Town(LatLon(f[0].toDouble(), f[1].toDouble()), it) } } catch (_: NumberFormatException) { null } }
    }
}
