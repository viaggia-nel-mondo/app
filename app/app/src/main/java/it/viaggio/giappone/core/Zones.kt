package it.viaggio.giappone.core

import kotlin.math.ceil

/** Zone dove si gira soprattutto in autobus e i cui orari non sono tra i dati aperti. */
data class BusZone(val name: String, val center: LatLon, val km: Double, val hint: String) {
    operator fun contains(p: LatLon) = Geo.km(center, p) <= km
}

object Zones {
    val bus = listOf(
        BusZone("Kyoto", LatLon(35.010, 135.757), 9.0, "A Kyoto gli autobus urbani servono molti templi ma i loro orari non sono tra i dati aperti."),
        BusZone("Nara", LatLon(34.685, 135.830), 4.0, "A Nara i bus tra stazione e parco non sono tra i dati aperti; a piedi è comunque una bella passeggiata."),
        BusZone("Kanazawa", LatLon(36.565, 136.655), 5.0, "A Kanazawa si gira con i bus turistici ad anello, non presenti tra i dati aperti."),
        BusZone("Nikko", LatLon(36.755, 139.590), 14.0, "A Nikko i bus per santuari e lago Chuzenji non sono tra i dati aperti."),
        BusZone("Hakone", LatLon(35.235, 139.050), 9.0, "A Hakone bus, funivia e battello non sono tra i dati aperti; valuta l'Hakone Free Pass."),
    )
    fun shared(a: LatLon, b: LatLon) = bus.firstOrNull { a in it && b in it }
    fun touching(a: LatLon, b: LatLon) = bus.firstOrNull { a in it || b in it }

    /** Autobus urbano: attesa e cammino, poi una media lenta da traffico cittadino. */
    fun busMinutes(a: LatLon, b: LatLon) = ceil(15 + Geo.km(a, b) * 1.3 / 15 * 60).toInt()

    private val island = LatLon(34.290, 132.322)
    fun onMiyajima(p: LatLon) = Geo.km(island, p) < 2.6
    val miyajimaguchi = LatLon(34.3119, 132.3031)
    val miyajimaPier = LatLon(34.3020, 132.3220)
}