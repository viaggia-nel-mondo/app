package it.viaggio.giappone.core

/** La sigla e il colore di una linea, come sui cartelli: "M3" su giallo, "27" su marrone. */
object Lines {
    /** Dove la compagnia non pubblica un suo colore ce n'è uno per tipo di mezzo. */
    private fun usual(mode: String) = when (mode) {
        "SUBWAY" -> 0x1F3F8F; "TRAM" -> 0x9A4A12; "BUS", "COACH", "BUS_EST" -> 0x2B5C8A; "FERRY", "FERRY_EST" -> 0x0F6C7A; "HIGHSPEED_RAIL" -> 0xA3221B
        "FUNICULAR", "AERIAL_LIFT", "CABLE_CAR" -> 0x6B4E9B; else -> 0x4B5563
    }
    /** Il bianco vuol dire "nessun colore": così lo scrive chi non lo ha indicato. */
    private fun official(hex: String): Int? = hex.removePrefix("#").takeIf { it.length == 6 }?.toIntOrNull(16)?.takeIf { it != 0xFFFFFF }
    fun color(l: Leg): Int = official(l.color) ?: usual(l.mode)
    fun hex(l: Leg): String = "#%06X".format(color(l))
    private fun light(rgb: Int): Double {
        fun f(v: Int) = (v / 255.0).let { if (it <= .03928) it / 12.92 else Math.pow((it + .055) / 1.055, 2.4) }
        return .2126 * f(rgb shr 16 and 255) + .7152 * f(rgb shr 8 and 255) + .0722 * f(rgb and 255)
    }
    /** Quanto due colori si staccano: da 1, uguali, a 21, bianco e nero. */
    fun contrast(a: Int, b: Int): Double { val x = light(a); val y = light(b); return (maxOf(x, y) + .05) / (minOf(x, y) + .05) }
    /** Vero se sopra ci si legge meglio in bianco. */
    fun whiteInk(rgb: Int) = contrast(rgb, 0xFFFFFF) >= 3.0

    private val kind = Regex("^(?:Metro|Tram|Bus|Autobus|Traghetto|Alta velocità|Treno) (?=\\S)")
    /** Ciò che sta scritto sul mezzo: "M4", "27", "Ginza Line". */
    fun badge(l: Leg): String = l.line.replace(kind, "").ifBlank { l.line }

    /** Chi ci abita dice "la rossa" e "la gialla", e i cartelli hanno quel colore. Solo per le metropolitane e, in Giappone, per i treni di città: hanno colori ufficiali. */
    fun shade(l: Leg): String? = if (l.mode != "SUBWAY" && !(l.mode.endsWith("RAIL") && l.mode != "HIGHSPEED_RAIL" && Geo.inJapan(l.from.pos))) null else official(l.color)?.let(::name)
    fun name(rgb: Int): String? {
        val r = (rgb shr 16 and 255) / 255.0; val g = (rgb shr 8 and 255) / 255.0; val b = (rgb and 255) / 255.0; val v = maxOf(r, g, b); val d = v - minOf(r, g, b); val s = if (v == 0.0) 0.0 else d / v
        if (v < .2) return "nera"; if (s < .14) return if (v > .9) null else "grigia"
        val h = (60 * when (v) { r -> (g - b) / d; g -> 2 + (b - r) / d; else -> 4 + (r - g) / d } + 360) % 360
        return when {
            h < 14 || h >= 346 -> if (s < .5 && v > .8) "rosa" else "rossa"
            h < 45 -> if (v < .72) "marrone" else if (h >= 36 && s < .55) "oro" else "arancione"
            h < 70 -> "gialla"
            h < 175 -> "verde"
            h < 202 -> "azzurra"
            h < 255 -> if (v > .85 && s < .6) "azzurra" else "blu"
            h < 290 -> "viola"
            h < 330 -> if (s < .5) "lilla" else if (h < 312) "viola" else "magenta"
            else -> if (s >= .65) "magenta" else "rosa"
        }
    }
}