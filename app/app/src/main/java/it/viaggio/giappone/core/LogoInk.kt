package it.viaggio.giappone.core

/**
 * Prepara il logo di una compagnia per stare direttamente sulla scheda, senza targhetta: toglie lo sfondo bianco
 * e, su una scheda scura, schiarisce solo le parti che non si vedrebbero. I colori vivi restano quelli della compagnia.
 * Pixel ARGB non premoltiplicati.
 */
object LogoInk {
    private fun a(p: Int) = p ushr 24; private fun r(p: Int) = p shr 16 and 255; private fun g(p: Int) = p shr 8 and 255; private fun b(p: Int) = p and 255
    private fun argb(a: Int, r: Int, g: Int, b: Int) = (a.coerceIn(0, 255) shl 24) or (r.coerceIn(0, 255) shl 16) or (g.coerceIn(0, 255) shl 8) or b.coerceIn(0, 255)
    private fun white(p: Int) = a(p) > 200 && minOf(r(p), g(p), b(p)) >= 236
    /** Luminosità percepita, da 0 a 1. */
    fun light(p: Int) = (.2126f * r(p) + .7152f * g(p) + .0722f * b(p)) / 255f

    /** Un riquadro pieno col disegno dentro: si vede già da solo, si arrotondano soltanto gli angoli. */
    fun plate(px: IntArray, w: Int, h: Int): Boolean {
        val c = intArrayOf(px[0], px[w - 1], px[(h - 1) * w], px[h * w - 1])
        val full = px.count { a(it) > 200 }.toFloat() / px.size
        val mid = intArrayOf(px[w / 2], px[(h - 1) * w + w / 2], px[h / 2 * w], px[h / 2 * w + w - 1])
        return full > .82f && mid.all { a(it) > 200 && !white(it) } && c.none(::white)
    }

    /** [tint]: scheda colorata, dove i colori della compagnia stonerebbero: il logo diventa bianco, se non ha disegni bianchi dentro. */
    fun make(src: IntArray, w: Int, h: Int, onDark: Boolean, tint: Boolean = false): IntArray {
        if (plate(src, w, h)) return src
        val px = bare(src, w, h); val ink = px.filter { a(it) > 128 }; if (ink.isEmpty()) return px
        // Un disco giallo o bianco con la scritta scura dentro si legge già: schiarire la scritta la cancellerebbe.
        if (ink.count { light(it) > .7f } > ink.size * .6f && ink.any { light(it) < .3f } && px.count { a(it) > 128 } > px.size * .5f) return px
        if (tint && ink.count { light(it) > .82f } < ink.size * .08f) return IntArray(px.size) { (a(px[it]) shl 24) or 0xFFFFFF }
        if (onDark || tint) return IntArray(px.size) { lift(px[it]) }
        // Su una scheda chiara si scurisce soltanto un logo quasi tutto bianco.
        val pale = ink.count { light(it) > .82f && maxOf(r(it), g(it), b(it)) - minOf(r(it), g(it), b(it)) < 40 }.toFloat() / ink.size
        return if (pale > .7f) IntArray(px.size) { sink(px[it]) } else px
    }

    /** Lo sfondo bianco diventa trasparente, con i bordi sfumati. */
    private fun bare(src: IntArray, w: Int, h: Int): IntArray {
        val clear = src.count { a(it) < 40 }.toFloat() / src.size; if (clear > .03f) return src
        val edge = (0 until w).flatMap { listOf(src[it], src[(h - 1) * w + it]) } + (0 until h).flatMap { listOf(src[it * w], src[it * w + w - 1]) }
        if (edge.count(::white) < edge.size * .3f) return src
        val hole = BooleanArray(src.size) { white(src[it]) }
        return IntArray(src.size) { i ->
            val p = src[i]
            if (hole[i]) 0 else {
                val x = i % w; val y = i / w; var near = false
                for (dy in -1..1) for (dx in -1..1) { val u = x + dx; val v = y + dy; if (u in 0 until w && v in 0 until h && hole[v * w + u]) near = true }
                if (!near) p else {
                    val k = (255 - minOf(r(p), g(p), b(p))) / 255f
                    if (k < .02f) 0 else argb((k * a(p)).toInt(), ((r(p) - 255 * (1 - k)) / k).toInt(), ((g(p) - 255 * (1 - k)) / k).toInt(), ((b(p) - 255 * (1 - k)) / k).toInt())
                }
            }
        }
    }

    private fun lift(p: Int): Int {
        if (a(p) == 0) return p
        val y = light(p); val need = ((.42f - y) / .22f).coerceIn(0f, 1f); if (need == 0f) return p
        val hi = maxOf(r(p), g(p), b(p)); val lo = minOf(r(p), g(p), b(p)); val sat = if (hi < 28) 0f else (hi - lo).toFloat() / hi
        // Grigi e neri vanno verso il bianco; i colori restano della loro tinta, solo più chiari. Il rosso vivo si legge già.
        val red = if (hi == r(p) && hi > 150 && sat > .7f) .25f else 1f
        val s = if (hi == 0) 0f else 255f / hi
        val goal = if (sat < .25f || hi == r(p) && hi <= 150) .93f else .60f
        val vr = r(p) * s; val vg = g(p) * s; val vb = b(p) * s; val vy = (.2126f * vr + .7152f * vg + .0722f * vb) / 255f
        val m = if (hi < 28) 1f else ((goal - vy) / (1.0001f - vy)).coerceIn(0f, 1f)
        fun mix(old: Int, v: Float): Int { val t = if (hi < 28) 238f else v + (255 - v) * m; return (old + (t - old) * need * red).toInt() }
        return argb(a(p), mix(r(p), vr), mix(g(p), vg), mix(b(p), vb))
    }

    private fun sink(p: Int): Int { val y = light(p); if (a(p) == 0 || y < .6f) return p; val k = 1 - (y - .6f) / .4f * .85f; return argb(a(p), (r(p) * k).toInt(), (g(p) * k).toInt(), (b(p) * k).toInt()) }
}
