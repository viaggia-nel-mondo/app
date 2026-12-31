package it.viaggio.giappone.core

/**
 * I luoghi da visitare più noti del mondo: più di 26.000 voci di Wikidata con almeno otto edizioni di Wikipedia, preparate una volta sola (28/12/2026, con tools\classi.ps1, famosi.ps1, famosi-verifica.ps1 e famosi-scrivi.ps1).
 * I parchi divertimento ci sono anche se meno noti, perché quasi mai sono in città e le mappe intorno non li mostrano (29/12/2026, tools\famosi-parchi.ps1).
 * Wikidata (CC0) dice che cosa sono e quanto sono note, OpenStreetMap (ODbL) quali ci sono davvero e quali sono attrazioni: per Wikidata il Tower Bridge è un ponte e Machu Picchu è "cessato".
 * Stanno dentro l'app perché chiederle ogni volta costava da dieci secondi a un minuto nelle grandi città, e senza risposta l'itinerario proponeva luoghi qualsiasi.
 */
object Fame {
    /** Un genere per ogni bit di [Spot.kinds], nell'ordine di famosi-scrivi.ps1. Vale il primo: uno zoo con dentro un museo è uno zoo. */
    private val kinds = listOf(
        Cat.FAMIGLIA, Cat.FAMIGLIA, Cat.FAMIGLIA, Cat.TEMPIO, Cat.MUSEO, Cat.PANORAMA, Cat.ATTRAZIONE, Cat.ATTRAZIONE,
        Cat.ATTRAZIONE, Cat.ATTRAZIONE, Cat.SHOPPING, Cat.PARCO, Cat.PARCO, Cat.ATTRAZIONE,
    )
    private const val PARK = 1 shl 2
    private const val RUINS = 1 shl 9

    /** [fame]: in quante edizioni di Wikipedia compare. [photo]: il nome del file su Wikimedia Commons. */
    class Spot(val id: String, val fame: Int, val pos: LatLon, val kinds: Int, val name: String = "", val desc: String = "", val photo: String? = null) {
        val cat: Cat get() = Fame.kinds[kinds.countTrailingZeroBits()]
        /** Ha a che fare con degli scavi. */
        val dug: Boolean get() = kinds and RUINS != 0
    }
    /** Le tre piramidi di Giza, o i templi dello stesso foro, sono una visita sola: scavi a due passi il cui nome comincia allo stesso modo. */
    fun oneVisit(a: Spot, aName: String, b: Spot, bName: String): Boolean {
        fun stem(s: String) = s.trim().substringBefore(' ').lowercase().take(6)
        return a.dug && b.dug && stem(aName).length >= 4 && stem(aName) == stem(bName) && Geo.km(a.pos, b.pos) < 1
    }

    /** I luoghi entro [km] da [c], dal più noto; oltre, fino a [beyond], solo quelli famosissimi. L'elenco si scorre ogni volta e non resta in memoria: ci mette meno di un decimo di secondo. */
    fun near(c: LatLon, km: Double, beyond: Double = km): List<Spot> = Fame::class.java.getResourceAsStream("/famosi.txt")!!.bufferedReader().useLines { all ->
        all.mapNotNull { l ->
            val a = l.indexOf('\t', l.indexOf('\t') + 1); if (a < 0 || Math.abs(l.substring(a + 1, l.indexOf('\t', a + 1)).toDouble() - c.lat) > beyond / 110) return@mapNotNull null
            val f = l.split('\t'); val pos = LatLon(f[2].toDouble(), f[3].toDouble()); val fame = f[1].toInt(); val d = Geo.km(c, pos)
            if (d <= km || d <= beyond && fame >= GREAT) Spot("Q${f[0]}", fame, pos, f[4].toInt(), f[5], f[6], f[7].ifEmpty { null }) else null
        }.toList()
    }
    /** I parchi divertimento e acquatici entro [km] da [c], dal più noto. */
    fun parks(c: LatLon, km: Double): List<Spot> = near(c, km).filter { it.kinds and PARK != 0 }
    /** Chi si chiama così, in qualunque parte del mondo, dal più noto: "Louvre" è il museo, poi la sua piramide. */
    fun named(name: String, max: Int = 5): List<Spot> {
        val words = name.split(' ').filter { it.length >= 3 }.sortedByDescending { it.length }
        fun look(ok: (String) -> Boolean) = Fame::class.java.getResourceAsStream("/famosi.txt")!!.bufferedReader().useLines { all ->
            all.filter(ok).map { it.split('\t') }.filter { Seek.match(name, it[5]) >= .99 }.map { f -> Spot("Q${f[0]}", f[1].toInt(), LatLon(f[2].toDouble(), f[3].toDouble()), f[4].toInt(), f[5], f[6], f[7].ifEmpty { null }) }.toList()
        }
        // Prima solo le righe con quella parola scritta proprio così: confrontare i nomi uno per uno costa molto di più.
        return (words.firstOrNull()?.let { w -> look { it.contains(w, ignoreCase = true) } }.orEmpty().ifEmpty { look { true } }).sortedByDescending { it.fame }.take(max)
    }
    /** Da qui in su vale il viaggio anche se è fuori città: Versailles ne ha 110, le Piramidi 127. */
    private const val GREAT = 45
}