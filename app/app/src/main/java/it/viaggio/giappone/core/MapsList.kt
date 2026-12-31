package it.viaggio.giappone.core

import java.net.URI
import java.net.URLDecoder
import org.json.JSONException
import org.json.JSONObject

/**
 * Luoghi salvati su Google Maps. Google permette di scaricarli (Google Takeout, voce "Salvati"): un file CSV per lista,
 * con nome, nota e link ma senza coordinate. Le liste condivise con un link invece non hanno un accesso ufficiale.
 */
object MapsList {
    data class Entry(val name: String, val note: String = "", val address: String = "", val link: String = "", val pos: LatLon? = null)
    const val MAX = 150
    private val short = setOf("maps.app.goo.gl", "goo.gl", "g.co")

    private fun host(url: String) = try { URI(url.substringBefore('?').replace(" ", "%20").replace("[", "%5B").replace("]", "%5D").replace("|", "%7C").replace("\"", "%22")).host?.lowercase() } catch (_: java.net.URISyntaxException) { null }
    private fun google(h: String?) = h != null && Regex("(?:[a-z0-9-]+\\.)*google\\.(?:com|[a-z]{2}|com?\\.[a-z]{2})").matches(h)
    /** Link brevi e pagine di consenso: per sapere cosa contengono vanno seguiti. */
    fun follow(url: String): Boolean { val h = host(url); return url.startsWith("https://") && (h in short || h?.startsWith("consent.google.") == true || google(h) && "cid=" in url) }
    fun isMaps(url: String): Boolean { val h = host(url) ?: return false; return url.startsWith("https://") && (h == "maps.app.goo.gl" || h == "goo.gl" && "/maps" in url || google(h) && (h.startsWith("maps.") || "/maps" in url)) }
    /** Il link di Google Maps dentro un testo condiviso. */
    fun find(text: String): String? = Regex("https://[^\\s<>\"]+").findAll(text).map { it.value.trimEnd('.', ',', ')') }.firstOrNull(::isMaps)
    /** La zona del luogo, ricavata dal suo identificativo nel link. Imprecisa: vedi [Cell]. */
    fun zone(url: String): LatLon? = Regex("(0x[0-9a-fA-F]{8,16}):0x[0-9a-fA-F]+").find(url)?.let { Cell.of(it.groupValues[1]) }
    /** Una lista intera e non un luogo solo. */
    fun isList(url: String): Boolean = "/placelists/" in url || Regex("!11m\\d+!2s[\\w-]{10,}").containsMatchIn(decode(url))

    private fun decode(s: String) = try { URLDecoder.decode(s, "UTF-8") } catch (_: IllegalArgumentException) { s }
    private fun clean(s: String, max: Int) = s.replace(Regex("[\\p{Cntrl}\\s]+"), " ").trim().take(max)

    /** Dove porta la pagina di consenso ai cookie di Google. */
    fun target(url: String): String = if (host(url)?.startsWith("consent.google.") == true) Regex("[?&]continue=([^&]+)").find(url)?.let { decode(it.groupValues[1]) }?.takeIf { it.startsWith("https://") } ?: url else url

    /** Nome, indirizzo e posizione, per quanto il link ne dice. */
    fun place(url: String): Entry? {
        val u = target(url); if (!isMaps(u)) return null
        val path = Regex("/maps/(?:place|search)/([^/@?]+)").find(u)?.let { clean(decode(it.groupValues[1]), 200) }
        val q = Regex("[?&](?:q|query)=([^&]+)").find(u)?.let { clean(decode(it.groupValues[1]), 200) }
        val at = Coordinates.find(decode(u).replace("+", ""))
        // "35.01,135.67" non è un nome: è un punto messo a mano sulla mappa.
        val text = (path ?: q)?.takeIf { Coordinates.find(it) == null && it.any(Char::isLetter) }
        if (text == null && at == null) return null
        return Entry(text?.substringBefore(',')?.trim().orEmpty().take(120), "", text?.substringAfter(',', "")?.trim().orEmpty(), u.take(300), at)
    }

    /** Un luogo condiviso dall'app di Google Maps: nome, indirizzo e link su righe diverse. */
    fun shared(text: String, url: String): Entry? {
        val seen = place(url); val lines = text.lines().map { clean(it, 200) }.filter { it.isNotEmpty() && "https://" !in it }
        val name = lines.firstOrNull()?.take(120) ?: seen?.name.orEmpty(); if (name.isEmpty() && seen?.pos == null) return null
        return Entry(name.ifEmpty { "Punto su Google Maps" }, "", lines.getOrNull(1) ?: seen?.address.orEmpty(), (seen?.link ?: url).take(300), seen?.pos)
    }

    /** Un file di lista di Takeout. Nullo se il testo non lo è. */
    fun csv(text: String): List<Entry>? {
        val rows = rows(text.removePrefix("\uFEFF"))
        // Prima dell'intestazione può esserci la descrizione della lista.
        val at = rows.take(6).indexOfFirst { r -> r.size >= 2 && r.any { it.trim().equals("url", true) } }; if (at < 0) return null
        val head = rows[at].map { it.trim().lowercase() }; val u = head.indexOf("url")
        fun col(vararg n: String) = head.indexOfFirst { it in n }
        val title = col("title", "titolo", "titre", "titel", "título").let { if (it < 0) 0 else it }; val note = col("note", "nota", "notiz", "notas"); val comment = col("comment", "commento", "commentaire", "kommentar", "comentario")
        return rows.drop(at + 1).mapNotNull { r ->
            val link = r.getOrNull(u)?.trim().orEmpty(); if (!isMaps(link)) return@mapNotNull null
            val seen = place(link); val name = clean(r.getOrNull(title).orEmpty(), 120).ifEmpty { seen?.name.orEmpty() }
            if (name.isEmpty() && seen?.pos == null) return@mapNotNull null
            Entry(name.ifEmpty { "Punto su Google Maps" }, listOf(r.getOrNull(note), r.getOrNull(comment)).mapNotNull { it?.let { s -> clean(s, 200) }?.takeIf(String::isNotEmpty) }.distinct().joinToString(" · "), seen?.address.orEmpty(), link.take(300), seen?.pos)
        }.distinctBy { it.link }.take(MAX)
    }

    private fun rows(s: String): List<List<String>> {
        val out = mutableListOf<List<String>>(); var row = mutableListOf<String>(); val cell = StringBuilder(); var quoted = false; var i = 0
        fun endRow() { row += cell.toString(); cell.clear(); if (row.any { it.isNotBlank() }) out += row; row = mutableListOf() }
        while (i < s.length && out.size < 3000) {
            val c = s[i]
            when {
                quoted -> if (c == '"') { if (s.getOrNull(i + 1) == '"') { cell.append('"'); i++ } else quoted = false } else cell.append(c)
                c == '"' && cell.isEmpty() -> quoted = true
                c == ',' -> { row += cell.toString(); cell.clear() }
                c == '\n' -> endRow()
                c != '\r' -> cell.append(c)
            }
            i++
        }
        endRow(); return out
    }

    /** I luoghi speciali ("Saved Places.json"): qui le coordinate ci sono. */
    fun geojson(text: String): List<Entry>? {
        val o = try { JSONObject(text) } catch (_: JSONException) { return null }
        if (o.optString("type") != "FeatureCollection") return null
        return o.optJSONArray("features").objects().mapNotNull { f ->
            val p = f.optJSONObject("properties") ?: return@mapNotNull null; val l = p.optJSONObject("location") ?: p.optJSONObject("Location")
            val g = f.optJSONObject("geometry")?.optJSONArray("coordinates"); val at = if (g == null || g.length() < 2) null else LatLon(g.optDouble(1), g.optDouble(0)).takeIf { it.lat in -90.0..90.0 && it.lon in -180.0..180.0 && (it.lat != 0.0 || it.lon != 0.0) }
            val link = (p.str("google_maps_url") ?: p.str("Google Maps URL")).orEmpty().replace("http://", "https://").takeIf(::isMaps).orEmpty(); val seen = place(link)
            val name = clean(l?.str("name") ?: l?.str("Business Name") ?: p.str("Title") ?: p.str("name") ?: seen?.name.orEmpty(), 120)
            if (name.isEmpty() && at == null) null else Entry(name.ifEmpty { "Punto su Google Maps" }, clean(p.str("Comment") ?: p.str("review_text_published").orEmpty(), 200), clean(l?.str("address") ?: l?.str("Address") ?: seen?.address.orEmpty(), 200), link.take(300), at ?: seen?.pos)
        }.distinctBy { it.name to it.pos }.take(MAX)
    }

    /** Il nome della lista dal nome del file, senza "(1)" e simili. */
    fun title(file: String) = file.substringAfterLast('/').substringBeforeLast('.').replace(Regex("\\s*\\(\\d+\\)$"), "").trim().take(60).ifBlank { "Lista" }

    fun draft(l: List<Entry>): Draft = Draft(null, emptyList(), l.map { Draft.Item(WishKind.DESIDERIO, it.name, "", it.address, "", Cat.ATTRAZIONE, null, null, null, it.note, it.link, it.pos) }, emptyList())
}
