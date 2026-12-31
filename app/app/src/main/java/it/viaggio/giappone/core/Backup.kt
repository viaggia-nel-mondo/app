package it.viaggio.giappone.core

import java.time.Instant
import java.time.LocalDate
import java.util.Base64
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/** Copia di tutti i viaggi in un file, con i file per Google Wallet ma senza foto. Non contiene chiave API, password della posta, posizione attuale né mappe. */
class Backup(val trips: List<Copy>, val made: Instant?, val seen: List<SeenPlace> = emptyList(), val regions: Map<String, Boolean> = emptyMap()) {
    class Copy(val box: Box, val values: Map<String, String>, val images: Map<String, ByteArray>, val trip: Trip?, val lodgings: Int, val wishes: Int, val days: Int, val tickets: Int) {
        val name get() = box.name; val dest get() = box.dest
        private val bare get() = trip == null && lodgings + wishes + days + tickets == 0 && Box.extra.all { values[it].orEmpty().length <= 2 }
        val empty get() = bare && box.town == null && !Pilot.Memo.of(values[Pilot.KEY]).told
        /** Un viaggio già sul telefono con gli stessi identici dati non serve doppio. */
        fun same(all: Map<String, *>, b: Box) = listOf("trip", "lodgings", "wishes", "tickets").all { (all[b.id + it] as? String).orEmpty().ifEmpty { "[]" } == values[it].orEmpty().ifEmpty { "[]" } } &&
            // Una copia di prima della 2.7.1 non le ha: non per questo è un altro viaggio.
            Box.extra.all { k -> values[k].orEmpty().length <= 2 || all[b.id + k] == values[k] } &&
            // Con la sola meta contano la città e le risposte date al pilota.
            (!bare || b.dest == box.dest && b.town == box.town)
        val spends get() = Expense.list(values["spend"]).size
    }
    val values get() = trips.first().values
    val trip get() = trips.first().trip
    val lodgings get() = trips.sumOf { it.lodgings }
    val wishes get() = trips.sumOf { it.wishes }
    val days get() = trips.sumOf { it.days }
    val tickets get() = trips.sumOf { it.tickets }

    companion object {
        private const val MARK = "viaggio-giappone-copia"
        private val fixed = setOf("trip", "lodgings", "wishes", "dayplan", "book", "tickets", Pilot.KEY) + Box.extra
        private fun wanted(k: String) = k in fixed || k.startsWith("plan/")

        /** [file] legge un file salvato; se non c'è più, la copia si fa lo stesso. */
        fun write(all: Map<String, *>, now: Instant, boxes: List<Box> = listOf(Box("")), file: (String) -> ByteArray? = { null }): String = JSONObject().put("tipo", MARK).put("formato", 2).put("creata", now.toString())
            .put("visti", JSONArray(SeenPlace.json(Album.places(all[SeenPlace.KEY] as? String)))).put("regioni", JSONObject(SeenPlace.json(Album.byHand(all[SeenPlace.REGIONS] as? String))))
            .put("viaggi", JSONArray(boxes.map { b ->
                val data = JSONObject(); all.forEach { (k, v) -> if (v is String && k.startsWith(b.id)) k.substring(b.id.length).let { if (wanted(it)) data.put(it, if (it == "tickets") Ticket.dropPhotos(v) ?: v else v) } }
                // Le scelte sugli ingressi del Giappone sono una sola lista per tutta l'app.
                if (b.id.isNotEmpty() && b.japan(all)) (all["book"] as? String)?.let { data.put("book", it) }
                val images = JSONObject()
                val tickets = try { Ticket.list(all["${b.id}tickets"] as? String) } catch (_: RuntimeException) { emptyList() } catch (_: JSONException) { emptyList() }
                tickets.flatMap { it.files }.forEach { n -> file(n)?.let { images.put(n, Base64.getEncoder().encodeToString(it)) } }
                JSONObject().put("nome", b.name).put("paese", b.dest).putOpt("chiuso", b.closed?.toString()).putOpt("citta", b.town?.toJson()).put("dati", data).put("immagini", images)
            })).toString(1)

        fun isBackup(text: String) = "\"$MARK\"" in text.take(400) || "\"$MARK\"" in text.takeLast(400)

        /** Il file viene da fuori: si tiene solo ciò che si riesce a leggere per intero. Nullo se è rovinato o non è una copia. */
        fun read(text: String): Backup? = try {
            val o = JSONObject(text.trim().removePrefix("\uFEFF")); val f = o.getInt("formato")
            if (o.optString("tipo") != MARK || f !in 1..2) null else {
                val l = if (f == 1) listOf(copy(JSONObject().put("paese", "JP").put("dati", o.getJSONObject("dati")))) else o.getJSONArray("viaggi").objects().take(40).map(::copy)
                if (l.isEmpty()) null else Backup(l, o.str("creata")?.let(Instant::parse), SeenPlace.list(o.optJSONArray("visti")?.toString()), SeenPlace.regions(o.optJSONObject("regioni")?.toString()))
            }
        } catch (_: JSONException) { null } catch (_: RuntimeException) { null }

        private fun copy(o: JSONObject): Copy {
            val d = o.getJSONObject("dati"); val out = HashMap<String, String>()
            d.keys().forEach { k -> if (wanted(k)) out[k] = d.getString(k) }
            val trip = Trip.of(out["trip"])
            val beds = Lodging.list(out["lodgings"])
            // I link salvati possono essere solo post di Instagram o luoghi di Google Maps, come nell'importazione.
            val wishes = Wish.list(out["wishes"]).map { w -> w.copy(link = Import.savedLink(w.link)) }
            if (wishes.isNotEmpty()) out["wishes"] = JSONArray(wishes.map { it.toJson() }).toString()
            val images = o.optJSONObject("immagini")
            val tickets = Ticket.list(out["tickets"])
            if (tickets.isNotEmpty()) out["tickets"] = Ticket.json(tickets)
            Person.list(out["people"]); Expense.list(out["spend"]); Cover.list(out["safe"]); Skip.list(out[Skip.KEY])
            out.filterKeys { it.startsWith("plan/") }.forEach { (k, v) -> require(JSONObject(v).getString("day") == LocalDate.parse(k.substring(5)).toString()) }
            out["book"]?.let { out["book"] = Pick.json(Pick.map(it)) }
            out["dayplan"]?.let { LocalDate.parse(JSONObject(it).getString("day")) }
            val pics = tickets.flatMap { it.files }.distinct().mapNotNull { n -> images?.str(n)?.let { n to Base64.getDecoder().decode(it) } }.toMap()
            val box = Box("", o.optString("nome").take(60), o.optString("paese").take(2).filter { it in 'A'..'Z' }, o.str("chiuso")?.let(LocalDate::parse), City.of(o.optJSONObject("citta")))
            return Copy(box, out, pics, trip, beds.size, wishes.size, out.keys.count { it.startsWith("plan/") }, tickets.size)
        }
    }
}
