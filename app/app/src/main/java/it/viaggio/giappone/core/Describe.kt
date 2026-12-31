package it.viaggio.giappone.core

import java.util.Locale

/**
 * Molti luoghi hanno la descrizione solo in inglese: "Shinto shrine in Tokyo, Japan". Le forme più comuni si dicono in italiano,
 * le altre restano com'erano: meglio l'inglese giusto di una traduzione inventata.
 */
object Describe {
    private val words: Map<String, String> = """
        railway station=stazione ferroviaria|train station=stazione ferroviaria|metro station=stazione della metropolitana|subway station=stazione della metropolitana|rapid transit station=stazione della metropolitana
        tram station=fermata del tram|tram stop=fermata del tram|railway station and metro station=stazione di treni e metropolitana|airport=aeroporto|pier=molo|port=porto|harbor=porto|harbour=porto|ferry terminal=terminal dei traghetti
        building=edificio|historic building=edificio storico|historical building=edificio storico|public building=edificio pubblico|government building=edificio pubblico|office building=palazzo di uffici|residential building=palazzo residenziale|apartment building=palazzo residenziale
        building complex=complesso di edifici|buildings complex=complesso di edifici|residential complex=complesso residenziale|mixed-use development=complesso di negozi e uffici|skyscraper=grattacielo|office skyscraper=grattacielo di uffici|residential skyscraper=grattacielo residenziale
        neighborhood=quartiere|neighbourhood=quartiere|district=quartiere|quarter=quartiere|ward=quartiere|historic district=quartiere storico|shopping district=zona dello shopping|geisha district=quartiere delle geisha|kagai=quartiere delle geisha|area=zona
        street=via|thoroughfare=via|shopping street=via dello shopping|road=strada|major road=strada principale|avenue=viale|boulevard=viale|square=piazza|plaza=piazza|public square=piazza|garden square=piazza con giardino|intersection=incrocio|crossing=incrocio
        park=parco|public park=parco|city park=parco|urban park=parco|national park=parco nazionale|garden=giardino|japanese garden=giardino giapponese|botanical garden=giardino botanico|botanic garden=giardino botanico|botanical gardens=giardino botanico|gardens=giardini|zoo=zoo|aquarium=acquario|public aquarium=acquario
        amusement park=parco divertimenti|theme park=parco a tema|ferris wheel=ruota panoramica|planetarium=planetario
        museum=museo|art museum=museo d'arte|museum of art=museo d'arte|history museum=museo di storia|science museum=museo della scienza|sports museum=museo dello sport|maritime museum=museo marittimo|memorial museum=museo commemorativo|national museum=museo nazionale|railway museum=museo dei treni|historic house museum=casa museo
        art gallery=galleria d'arte|gallery=galleria d'arte|library=biblioteca|public library=biblioteca pubblica|cultural center=centro culturale|cultural centre=centro culturale|convention center=centro congressi|convention centre=centro congressi|exhibition hall=spazio per mostre
        church=chiesa|church building=chiesa|catholic church=chiesa cattolica|roman catholic church=chiesa cattolica|anglican church=chiesa anglicana|cathedral=cattedrale|basilica=basilica|chapel=cappella|monastery=monastero|mosque=moschea|synagogue=sinagoga|madrasa=scuola coranica
        temple=tempio|buddhist temple=tempio buddista|buddhist sub-temple=tempio buddista|buddhist temple complex=tempio buddista|zen temple=tempio zen|zen buddhist temple=tempio zen|hindu temple=tempio induista|chinese temple=tempio cinese|shrine=santuario|shinto shrine=santuario shintoista|pagoda=pagoda
        castle=castello|japanese castle=castello giapponese|palace=palazzo|royal palace=palazzo reale|mansion=villa|villa=villa|house=casa|historic house=casa storica|townhouse=palazzina|official residence=residenza ufficiale|state guest house=residenza per ospiti di Stato|tea house=casa da tè
        theatre=teatro|theater=teatro|broadway theater=teatro di Broadway|broadway theatre=teatro di Broadway|west end theatre=teatro del West End|opera house=teatro dell'opera|kabuki theatre=teatro kabuki|kabuki theater=teatro kabuki|concert hall=sala da concerti|music venue=locale di musica dal vivo|jazz club=locale jazz|nightclub=discoteca|cinema=cinema|movie theater=cinema
        arena=palazzetto|indoor arena=palazzetto|sports arena=palazzetto|stadium=stadio|football stadium=stadio di calcio|baseball stadium=stadio di baseball|sports venue=impianto sportivo
        hotel=hotel|luxury hotel=hotel di lusso|restaurant=ristorante|pub=pub|bar=bar|cafe=caffè|café=caffè|coffeehouse=caffè|shopping mall=centro commerciale|shopping center=centro commerciale|shopping centre=centro commerciale|shopping complex=centro commerciale|department store=grandi magazzini|market=mercato|marketplace=mercato|fish market=mercato del pesce|flea market=mercatino dell'usato|bookshop=libreria|bookstore=libreria
        bridge=ponte|road bridge=ponte|pedestrian bridge=ponte pedonale|footbridge=ponte pedonale|suspension bridge=ponte sospeso|tunnel=tunnel|tower=torre|observation tower=torre panoramica|clock tower=torre dell'orologio|observation deck=terrazza panoramica|viewpoint=punto panoramico|lighthouse=faro|gate=porta|city gate=porta della città|fountain=fontana
        statue=statua|sculpture=scultura|memorial=memoriale|war memorial=memoriale di guerra|monument=monumento|cemetery=cimitero|mausoleum=mausoleo|tomb=tomba|kofun=tumulo funerario antico|archaeological site=sito archeologico|historic site=sito storico|cultural property=bene culturale|ruins=rovine
        river=fiume|canal=canale|lake=lago|pond=laghetto|waterfall=cascata|mountain=montagna|hill=collina|island=isola|artificial island=isola artificiale|beach=spiaggia|hot spring=sorgente termale|public baths=bagni pubblici|public bath=bagno pubblico
        village=villaggio|town=cittadina|university=università|private university=università|public university=università|school=scuola|hospital=ospedale|courthouse=tribunale|prison=prigione
    """.trimIndent().lines().flatMap { it.split('|') }.associate { it.substringBefore('=') to it.substringAfter('=') }

    private val cities = mapOf(
        "New York City" to "New York", "NYC" to "New York", "London" to "Londra", "Paris" to "Parigi", "Barcelona" to "Barcellona", "Lisbon" to "Lisbona", "Berlin" to "Berlino", "Munich" to "Monaco di Baviera", "Prague" to "Praga", "Athens" to "Atene", "Warsaw" to "Varsavia",
        "Brussels" to "Bruxelles", "Zurich" to "Zurigo", "Geneva" to "Ginevra", "Copenhagen" to "Copenaghen", "Stockholm" to "Stoccolma", "Seville" to "Siviglia", "Beijing" to "Pechino", "Rome" to "Roma", "Milan" to "Milano", "Florence" to "Firenze", "Venice" to "Venezia", "Naples" to "Napoli", "Turin" to "Torino",
    )
    private val regions = mapOf(
        "Catalonia" to "Catalogna", "Andalusia" to "Andalusia", "Sicily" to "Sicilia", "Tuscany" to "Toscana", "Bavaria" to "Baviera", "Provence" to "Provenza", "Normandy" to "Normandia", "Brittany" to "Bretagna",
        "Hokkaidō" to "Hokkaidō", "Hokkaido" to "Hokkaido", "California" to "California", "Florida" to "Florida", "Texas" to "Texas",
    )
    /** Il paese si lascia fuori: chi guarda la mappa sa già dov'è. */
    private val countries by lazy {
        Locale.getISOCountries().map { Locale("", it).getDisplayCountry(Locale.ENGLISH).lowercase() }.toSet() - setOf("singapore", "hong kong", "macao", "monaco", "malta", "san marino", "vatican city") +
            setOf("usa", "u.s.", "us", "united states of america", "uk", "england", "scotland", "wales", "northern ireland", "turkey", "south korea", "people's republic of china", "czech republic", "russia", "holland")
    }
    private val inside = Regex("^(?:an? |the )?(former )?(.+?)(?: located| situated)? (?:in|at|on) (?:the )?(.+)$", RegexOption.IGNORE_CASE)
    private val partOf = Regex("^(?:an? |the )?(former )?(.+?) of (?:the )?(.+)$", RegexOption.IGNORE_CASE)
    private val company = Regex("[,.]? *(?:operated by|on the) .*$")
    private val clauses = setOf("that", "which", "who", "dedicated", "built", "with", "and", "for", "by", "from", "used", "founded", "designed", "of", "in", "near", "serving", "operated", "containing")

    fun italian(text: String): String {
        val s = text.trim().trimEnd('.')
        return words[s.lowercase()] ?: say(inside, s, false) ?: say(partOf, s, true) ?: text
    }

    private fun say(form: Regex, s: String, of: Boolean): String? {
        val (ex, what, rest) = form.find(s)?.destructured ?: return null
        // Nelle città giapponesi una "town" è un quartiere.
        val name = if (what.equals("town", true) && "-ku" in rest) "quartiere" else words[what.trim().lowercase()] ?: return null
        if (of && name != "quartiere" && name != "zona") return null
        val all = rest.replace(company, "").split(',').map { it.trim().removePrefix("the ") }.filter { it.isNotEmpty() }
        // "demolished 1791", "about the life of…": la frase dice qualcosa in più, e tradurne metà la farebbe perdere.
        if (all.any { p -> p[0].isLowerCase() || p.any { it.isDigit() || it in "();:\"" } || "'s " in p || p.split(' ').any { it in clauses } }) return null
        val parts = all.takeWhile { it.lowercase() !in countries }.map { cities[it] ?: regions[it] ?: it }.distinct()
        val head = if (ex.isEmpty()) name else "ex $name"; val first = parts.firstOrNull() ?: return head
        fun inner(word: String) = first.takeIf { it.endsWith(" $word", true) }?.dropLast(word.length + 1)
        val area = inner("prefecture")?.let { "nella prefettura di $it" } ?: inner("county")?.let { "nella contea di $it" } ?: inner("province")?.let { "nella provincia di $it" }
        if (area != null) return "$head $area"
        val next = parts.getOrNull(1)?.takeIf { n -> listOf("prefecture", "county", "province", "district", "region").none { n.endsWith(it, true) } }
        val link = if (of) "di" else if (first in regions.values) "in" else if (first[0].lowercaseChar() in "aàáâāä") "ad" else "a"
        return "$head $link " + listOfNotNull(first, next).joinToString(", ")
    }
}