package it.viaggio.giappone.core

/** Le frasi da mostrare in grande. Stanno dentro l'app, quindi funzionano senza rete. */
object Phrases {
    enum class Group(val label: String) { RISTORANTE("Al ristorante"), TAXI("In taxi"), STRADA("Per orientarsi"), AIUTO("Se serve aiuto"), CORTESIA("Gentilezze") }
    /** Stesso ordine del file. Le prime cinque e l'ultima servono alla carta delle allergie. */
    enum class Key(val group: Group?) {
        ALLERGIA(null), POCO(null), CONTIENE(null), CONSIGLIO(null), NONMANGIO(null),
        TAVOLO(Group.RISTORANTE), MENU(Group.RISTORANTE), CONTO(Group.RISTORANTE), ACQUA(Group.RISTORANTE), PICCANTE(Group.RISTORANTE), CARTA(Group.RISTORANTE), ASPORTO(Group.RISTORANTE),
        TAXI(Group.TAXI), FERMA(Group.TAXI), BAGNO(Group.STRADA), STAZIONE(Group.STRADA), MAPPA(Group.STRADA), TRENO(Group.STRADA), INGLESE(Group.STRADA), SCRIVI(Group.STRADA), BAGAGLI(Group.STRADA),
        MEDICO(Group.AIUTO), AMBULANZA(Group.AIUTO), POLIZIA(Group.AIUTO), PASSAPORTO(Group.AIUTO), FARMACIA(Group.AIUTO), GRAZIE(Group.CORTESIA), SCUSI(Group.CORTESIA),
        /** Dice a chi legge la carta che il testo è tradotto con l'intelligenza artificiale. */
        AVVISO(null),
    }
    /** I 14 allergeni che in Europa vanno dichiarati, poi ciò che molti non mangiano per scelta. */
    enum class Avoid(val allergen: Boolean = true) {
        GLUTINE, CROSTACEI, UOVA, PESCE, ARACHIDI, SOIA, LATTE, GUSCIO, SEDANO, SENAPE, SESAMO, SOLFITI, LUPINI, MOLLUSCHI, CARNE(false), MAIALE(false), MANZO(false), ALCOL(false), SARACENO,
    }
    class Lang(val code: String, val name: String, val own: String, val countries: List<String>, private val phrases: List<String>, private val foods: List<String>) {
        operator fun get(k: Key) = phrases[k.ordinal]
        operator fun get(a: Avoid) = foods[a.ordinal]
        val complete get() = phrases.size == Key.entries.size && foods.size == Avoid.entries.size && (phrases + foods).none { it.isBlank() }
        /** Etichetta per il telefono: senza, i caratteri cinesi e giapponesi si disegnano nel modo sbagliato. */
        val tag get() = when (code) { "zh" -> "zh-CN"; "zht" -> "zh-TW"; else -> code }
    }
    val all: List<Lang> by lazy { read(Phrases::class.java.getResourceAsStream("/frasi.txt")!!.use { it.readBytes().toString(Charsets.UTF_8) }) }
    val italian get() = all.first { it.code == "it" }
    val english get() = all.first { it.code == "en" }
    val foreign get() = all.filter { it.code != "it" }

    fun read(text: String): List<Lang> {
        val out = mutableListOf<Lang>(); var head: List<String>? = null; var p: List<String>? = null
        text.lineSequence().map { it.trim() }.filter { it.isNotEmpty() && it[0] != '#' }.forEach { l ->
            val f = l.split('|')
            when (f[0]) { "L" -> head = f; "P" -> p = f.drop(1); "A" -> head!!.let { h -> out += Lang(h[1], h[2], h[3], h[4].split(',').filter { it.isNotEmpty() }, p!!, f.drop(1)) }; else -> error(l) }
        }
        return out
    }
    /** La lingua del paese; nulla se qui non c'è, e allora si usa l'inglese dicendolo. */
    fun of(country: String): Lang? = foreign.firstOrNull { country in it.countries }
}
