package it.viaggio.giappone.core

import java.time.LocalDate

/**
 * Interprete prudente degli orari OpenStreetMap: copre le forme comuni e risponde null
 * ("non lo so") davanti a tutto il resto, invece di indovinare.
 */
object OpeningHours {
    private val DAYS = listOf("Mo", "Tu", "We", "Th", "Fr", "Sa", "Su")
    private val MONTHS = listOf("Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec")
    private val M = MONTHS.joinToString("|")
    private val monthRx = Regex("^($M)( \\d{1,2}(?![\\d:]))?(?:\\s*-\\s*(?:($M)( \\d{1,2}(?![\\d:]))?|(\\d{1,2}(?![\\d:]))))?\\s*:?\\s*")
    private val dayRx = Regex("^((?:Mo|Tu|We|Th|Fr|Sa|Su|PH)(?:\\s*[-,]\\s*(?:Mo|Tu|We|Th|Fr|Sa|Su|PH))*)\\s*:?\\s*")
    private val timeRx = Regex("^(\\d{1,2}):(\\d{2})\\s*-\\s*(\\d{1,2}):(\\d{2})$")

    /** Intervalli di apertura in minuti dalla mezzanotte; lista vuota = chiuso; null = sconosciuto. */
    fun intervals(spec: String?, date: LocalDate): List<IntRange>? {
        if (spec.isNullOrBlank()) return null
        var result: List<IntRange>? = null
        var anyRule = false
        for (raw in spec.split(";")) {
            var s = raw.replace(Regex("\"[^\"]*\""), "").trim()
            if (s.isEmpty()) continue
            if (s == "24/7") { result = listOf(0..1440); anyRule = true; continue }
            var applies = true
            monthRx.find(s)?.let { m ->
                applies = inMonths(m, date)
                s = s.substring(m.range.last + 1)
            }
            dayRx.find(s)?.let { m ->
                val days = days(m.groupValues[1])
                if (date.dayOfWeek.value - 1 !in days) applies = false
                s = s.substring(m.range.last + 1)
            }
            s = s.trim()
            val times: List<IntRange> = if (s == "off" || s == "closed") emptyList() else {
                if (s.isEmpty()) return null
                s.split(",").map { part ->
                    val t = timeRx.find(part.trim()) ?: return null
                    val (h1, m1, h2, m2) = t.destructured
                    val a = h1.toInt() * 60 + m1.toInt()
                    var b = h2.toInt() * 60 + m2.toInt()
                    if (b <= a) b += 1440
                    a..b
                }
            }
            anyRule = true
            if (applies) result = times
        }
        return if (!anyRule) null else result ?: emptyList()
    }

    private fun days(s: String): Set<Int> {
        val out = mutableSetOf<Int>()
        for (p in s.split(",")) {
            val r = p.split("-").map { it.trim() }
            if (r[0] == "PH") continue
            val a = DAYS.indexOf(r[0])
            val b = if (r.size > 1) DAYS.indexOf(r[1]) else a
            if (b < 0) { out += a; continue }
            var d = a
            while (true) { out += d; if (d == b) break; d = (d + 1) % 7 }
        }
        return out
    }

    private fun inMonths(m: MatchResult, date: LocalDate): Boolean {
        val g = m.groupValues
        val m1 = MONTHS.indexOf(g[1]) + 1
        val d1 = g[2].trim().toIntOrNull()
        val m2 = if (g[3].isNotEmpty()) MONTHS.indexOf(g[3]) + 1 else m1
        val single = g[3].isEmpty() && g[5].isEmpty()
        val d2 = g[4].trim().toIntOrNull() ?: g[5].toIntOrNull() ?: if (single && d1 != null) d1 else 31
        val from = m1 * 100 + (d1 ?: 1)
        val to = m2 * 100 + d2
        val x = date.monthValue * 100 + date.dayOfMonth
        return if (from <= to) x in from..to else x >= from || x <= to
    }

    /** Gli orari che l'app non sa calcolare si mostrano com'erano scritti, ma con le parole in italiano. */
    fun readable(s: String) = words.replace(s) { italian.getValue(it.value.lowercase()) }.replace(Regex(";\\s*"), "; ")
    private val italian = mapOf(
        "mo" to "lun", "tu" to "mar", "we" to "mer", "th" to "gio", "fr" to "ven", "sa" to "sab", "su" to "dom", "ph" to "festivi", "sh" to "vacanze scolastiche", "off" to "chiuso", "closed" to "chiuso", "open" to "aperto",
        "sunrise" to "alba", "sunset" to "tramonto", "dawn" to "alba", "dusk" to "tramonto", "week" to "settimana", "easter" to "Pasqua", "appointment" to "appuntamento", "by" to "su",
        "jan" to "gennaio", "feb" to "febbraio", "mar" to "marzo", "apr" to "aprile", "may" to "maggio", "jun" to "giugno", "jul" to "luglio", "aug" to "agosto", "sep" to "settembre", "oct" to "ottobre", "nov" to "novembre", "dec" to "dicembre",
    )
    private val words = Regex("\\b(" + italian.keys.joinToString("|") + ")\\b", RegexOption.IGNORE_CASE)

    fun text(r: IntRange) = if (r.last - r.first >= 1440) "sempre aperto" else "%02d:%02d–%02d:%02d".format(java.util.Locale.ROOT, r.first / 60, r.first % 60, r.last / 60 % 24, r.last % 60)
}