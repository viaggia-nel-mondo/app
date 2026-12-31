package it.viaggio.giappone.core

/** Soste intermedie collaudate vicino alle stazioni principali. */
data class Stopover(val name: String, val pos: LatLon, val why: String, val minutes: Int)

object Curated {
    val stopovers = listOf(
        Stopover("Yokohama", LatLon(35.4660, 139.6223), "Lungomare Minato Mirai e la Chinatown più grande del Paese", 180),
        Stopover("Kamakura", LatLon(35.3190, 139.5505), "Santuario Tsurugaoka Hachimangu e Grande Buddha", 240),
        Stopover("Odawara", LatLon(35.2562, 139.1553), "Castello a circa 10 minuti a piedi; da qui si sale ad Hakone", 90),
        Stopover("Atami", LatLon(35.1038, 139.0777), "Cittadina termale sul mare: onsen e passeggiata", 120),
        Stopover("Mishima", LatLon(35.1263, 138.9111), "Santuario Mishima Taisha e, col sereno, vista sul Fuji", 120),
        Stopover("Shizuoka", LatLon(34.9716, 138.3890), "Parco del castello Sunpu e terra del tè verde", 90),
        Stopover("Nagoya", LatLon(35.1709, 136.8815), "Castello di Nagoya e santuario Atsuta", 180),
        Stopover("Maibara", LatLon(35.3146, 136.2897), "Cambio per Hikone, castello originale con vista sul lago Biwa", 150),
        Stopover("Uji", LatLon(34.8906, 135.8008), "Tempio Byodo-in e case da tè, tra Kyoto e Nara", 150),
        Stopover("Inari", LatLon(34.9671, 135.7715), "I mille torii di Fushimi Inari, davanti alla stazione", 120),
        Stopover("Nara", LatLon(34.6809, 135.8190), "Parco dei cervi e il Buddha del Todai-ji", 240),
        Stopover("Shin-Kobe", LatLon(34.7066, 135.1955), "Cascate Nunobiki a pochi minuti a piedi dalla stazione", 90),
        Stopover("Himeji", LatLon(34.8266, 134.6907), "Il castello più bello del Giappone, circa 20 minuti a piedi", 180),
        Stopover("Okayama", LatLon(34.6664, 133.9180), "Giardino Korakuen e castello nero", 150),
        Stopover("Kurashiki", LatLon(34.6020, 133.7658), "Quartiere storico Bikan lungo il canale", 150),
        Stopover("Onomichi", LatLon(34.4046, 133.1934), "Sentiero dei templi sopra il mare interno", 180),
        Stopover("Hiroshima", LatLon(34.3978, 132.4752), "Parco e museo della Pace", 210),
        Stopover("Karuizawa", LatLon(36.3428, 138.6350), "Località di montagna, boschi e passeggiate", 150),
        Stopover("Nagano", LatLon(36.6431, 138.1886), "Tempio Zenko-ji", 150),
        Stopover("Matsumoto", LatLon(36.2309, 137.9645), "Castello originale nero, circa 15 minuti a piedi", 150),
        Stopover("Kanazawa", LatLon(36.5780, 136.6480), "Giardino Kenrokuen e quartiere delle geishe Higashi Chaya", 240),
        Stopover("Takayama", LatLon(36.1412, 137.2510), "Centro storico Sanmachi con case in legno", 180),
        Stopover("Utsunomiya", LatLon(36.5594, 139.8985), "Cambio per Nikko; città dei gyoza", 90),
        Stopover("Sendai", LatLon(38.2601, 140.8821), "Mausoleo Zuihoden; cambio per Matsushima", 180),
        Stopover("Bergamo", LatLon(45.6907, 9.6750), "Città Alta dentro le mura veneziane, si sale in funicolare", 180),
        Stopover("Brescia", LatLon(45.5326, 10.2130), "Museo di Santa Giulia e resti del foro romano", 180),
        Stopover("Verona", LatLon(45.4290, 10.9825), "Arena e centro storico", 180),
        Stopover("Pavia", LatLon(45.1890, 9.1447), "Castello Visconteo e ponte coperto sul Ticino", 150),
        Stopover("Parma", LatLon(44.8100, 10.3282), "Duomo, battistero e palazzo della Pilotta", 150),
        Stopover("Bologna", LatLon(44.5058, 11.3430), "Portici, Piazza Maggiore e le due torri", 180),
    )

    fun near(p: LatLon) = stopovers.filter { Geo.km(it.pos, p) < 1.6 }.minByOrNull { Geo.km(it.pos, p) }

    /** Soste note che stanno "di strada": deviazione piccola e non a ridosso di partenza o arrivo. */
    fun along(from: LatLon, to: LatLon): List<Stopover> {
        val total = Geo.km(from, to)
        if (total < 40) return emptyList()
        val margin = (total * 0.1).coerceIn(12.0, 40.0)
        return stopovers.filter { s ->
            val a = Geo.km(from, s.pos); val b = Geo.km(s.pos, to)
            a > margin && b > margin && a + b < total * 1.05 + 6
        }
    }

    /** Suggerimenti da mostrare prima che si scriva qualcosa: quelli del paese in cui si è, se ci sono. */
    fun cities(l: Land) = if (l.italy) italy else if (l.japan) cities else emptyList()
    /** La città servita da un aeroporto, che spesso sta in mezzo al nulla. */
    fun cityNear(p: LatLon): Pair<String, LatLon>? = (world + italy + cities).let { all ->
        val served = Airport.all.minByOrNull { Geo.km(it.pos, p) }?.takeIf { Geo.km(it.pos, p) < 10 }?.city
        all.firstOrNull { it.first == served && Geo.km(it.second, p) < 120 } ?: all.minByOrNull { Geo.km(it.second, p) }?.takeIf { Geo.km(it.second, p) < 80 }
    }
    val world = listOf(
        "Parigi" to LatLon(48.8566, 2.3522), "Londra" to LatLon(51.5079, -0.1281), "Barcellona" to LatLon(41.3870, 2.1701), "Madrid" to LatLon(40.4168, -3.7034), "Lisbona" to LatLon(38.7139, -9.1394),
        "Amsterdam" to LatLon(52.3731, 4.8926), "Berlino" to LatLon(52.5200, 13.4050), "Vienna" to LatLon(48.2084, 16.3731), "Praga" to LatLon(50.0875, 14.4213), "Atene" to LatLon(37.9755, 23.7348), "Istanbul" to LatLon(41.0086, 28.9802),
        "Tokyo" to LatLon(35.6812, 139.7671), "Kyoto" to LatLon(34.9858, 135.7588), "Seul" to LatLon(37.5663, 126.9779), "Bangkok" to LatLon(13.7563, 100.5018), "Singapore" to LatLon(1.2897, 103.8501), "Bali, Ubud" to LatLon(-8.5069, 115.2625), "Hong Kong" to LatLon(22.2940, 114.1690), "Dubai" to LatLon(25.1972, 55.2744),
        "New York" to LatLon(40.7580, -73.9855), "San Francisco" to LatLon(37.7879, -122.4075), "Los Angeles" to LatLon(34.0522, -118.2437), "Città del Messico" to LatLon(19.4326, -99.1332), "Rio de Janeiro" to LatLon(-22.9711, -43.1822), "Buenos Aires" to LatLon(-34.6037, -58.3816),
        "Marrakech" to LatLon(31.6258, -7.9891), "Il Cairo" to LatLon(30.0444, 31.2357), "Città del Capo" to LatLon(-33.9249, 18.4241), "Sydney" to LatLon(-33.8688, 151.2093),
    )
    val italy = listOf(
        "Milano" to LatLon(45.4642, 9.1900), "Roma" to LatLon(41.9010, 12.5018), "Firenze" to LatLon(43.7765, 11.2478), "Venezia" to LatLon(45.4410, 12.3210),
        "Napoli" to LatLon(40.8530, 14.2720), "Torino" to LatLon(45.0622, 7.6785), "Bologna" to LatLon(44.5058, 11.3430), "Verona" to LatLon(45.4290, 10.9825),
        "Bergamo" to LatLon(45.6907, 9.6750), "Como" to LatLon(45.8094, 9.0727),
    )
    val cities = listOf(
        "Tokyo" to LatLon(35.6812, 139.7671), "Kyoto" to LatLon(34.9858, 135.7588), "Osaka" to LatLon(34.7025, 135.4959),
        "Nara" to LatLon(34.6809, 135.8190), "Hiroshima" to LatLon(34.3978, 132.4752), "Kanazawa" to LatLon(36.5780, 136.6480),
        "Hakone" to LatLon(35.2324, 139.1069), "Nikko" to LatLon(36.7471, 139.6190), "Takayama" to LatLon(36.1412, 137.2510),
        "Sapporo" to LatLon(43.0687, 141.3508), "Fukuoka" to LatLon(33.5902, 130.4207), "Naha" to LatLon(26.2124, 127.6792),
    )
}