package it.viaggio.giappone.core

/**
 * I negozi per cui vale la pena fare due passi in più: fumetti, dischi, strumenti, ceramiche, antiquariato.
 * Le mappe libere dicono che cosa vende un negozio, non se è bello: si sceglie per genere, preferendo chi indica orari e sito.
 */
object Niche {
    const val LABEL = "Negozi particolari"
    const val EMOJI = "🎩"
    /** Quanto ci si resta, in minuti. */
    const val MIN = 40
    /** Chi non dice gli orari si visita solo a queste ore: quasi tutti aprono a metà mattina. */
    const val USUAL = "11:00-18:00"

    /** [rare]: da 1 a 3, quanto è difficile trovarne uno così vicino a casa. */
    class Kind(val label: String, val emoji: String, val rare: Int)
    private fun k(label: String, emoji: String, rare: Int) = Kind(label, emoji, rare)
    /** Come si chiamano sulle mappe (chiave "shop"). Contati il 29/12/2026: di anime ce ne sono 900 al mondo, di antiquari 15.000. */
    private val shops: Map<String, Kind> = linkedMapOf(
        "anime" to k("Anime e manga", "🎌", 3), "comics" to k("Fumetti", "💬", 3), "comic" to k("Fumetti", "💬", 3), "collector" to k("Collezionismo", "🏅", 3), "trading_cards" to k("Carte collezionabili", "🃏", 3), "games" to k("Giochi da tavolo e carte", "🎲", 3),
        "model" to k("Modellismo", "🚂", 3), "hobby" to k("Hobby e modellismo", "🧩", 2), "video_games" to k("Videogiochi", "🎮", 2), "music" to k("Dischi e musica", "💿", 2), "musical_instrument" to k("Strumenti musicali", "🎸", 2), "camera" to k("Fotocamere", "📷", 2),
        "pottery" to k("Ceramiche", "🏺", 3), "knives" to k("Coltelli", "🔪", 3), "craft" to k("Artigianato", "🧶", 2), "handicraft" to k("Artigianato", "🧶", 2), "antiques" to k("Antiquariato", "🕰️", 2), "art" to k("Arte", "🎨", 1), "leather" to k("Pelletteria", "👜", 2),
        "tea" to k("Tè", "🍵", 2), "spices" to k("Spezie", "🌶️", 2), "herbalist" to k("Erboristeria", "🌿", 1), "candles" to k("Candele", "🕯️", 2), "fabric" to k("Stoffe", "🧵", 1), "wool" to k("Filati", "🧶", 1), "military_surplus" to k("Abbigliamento militare", "🎖️", 2), "second_hand" to k("Usato e vintage", "🧥", 1),
    )
    /** Le botteghe hanno una chiave loro ("craft"): qui solo quelle dove si entra e si compra. */
    private const val WORKSHOP = "handicraft|pottery|leather|bookbinder|sculptor|embroiderer|basket_maker|musical_instrument|printmaker|atelier"
    private val workshop = k("Bottega artigiana", "🧶", 2)
    private val crafts = WORKSHOP.split('|').toSet()
    private val labels: Map<String, Kind> by lazy { (shops.values + workshop).associateBy { it.label } }

    /** Per la domanda alle mappe. */
    val values: String = shops.keys.joinToString("|")
    val rarest: String = shops.filterValues { it.rare == 3 }.keys.joinToString("|")
    val tags = listOf("[shop~\"^($values)$\"][name]", "[craft~\"^($WORKSHOP)$\"][name]")

    fun of(shop: String?): Kind? = shop?.split(';')?.firstNotNullOfOrNull { shops[it.trim()] }
    fun of(t: Map<String, String>): Kind? = of(t["shop"]) ?: workshop.takeIf { t["craft"] in crafts }
    /** Una catena si trova ovunque: resta fuori, tranne nei generi rari come i manga. */
    fun chain(t: Map<String, String>): Boolean = ("brand:wikidata" in t || "brand" in t) && (of(t)?.rare ?: 0) < 3

    /** Il genere di un luogo già salvato: sta scritto nella sua descrizione. */
    fun kind(p: Place): Kind? = if (p.cat != Cat.SHOPPING) null else p.description?.let { labels[it] }
    fun has(p: Place) = kind(p) != null
    /** Quanto vale la deviazione, in minuti di strada. Chi indica orari e sito dà più garanzie di essere ancora aperto. */
    fun worth(p: Place): Double = (kind(p)?.rare ?: 0) * 8.0 + (if (p.hours != null) 8 else 0) + (if (p.website != null) 4 else 0) + (if (p.wikidata != null) 8 else 0)
}
