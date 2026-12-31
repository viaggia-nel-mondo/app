package it.viaggio.giappone.net

import it.viaggio.giappone.core.*
import java.io.File
import java.io.IOException
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/** Ultime corse verso un alloggio, calcolate quando c'era rete. */
data class SavedReturn(val night: LocalDate, val lodging: String, val bed: LatLon, val fromName: String, val from: LatLon, val by: LocalTime?, val at: Instant, val rides: List<Itinerary>) {
    fun toJson(): JSONObject = JSONObject().put("n", night.toString()).put("l", lodging).put("ba", bed.lat).put("bo", bed.lon).put("f", fromName).put("fa", from.lat).put("fo", from.lon)
        .putOpt("by", by?.toString()).put("at", at.toString()).put("r", JSONArray(rides.map { Transit.toJson(it) }))

    companion object {
        fun fromJson(o: JSONObject) = SavedReturn(
            LocalDate.parse(o.getString("n")), o.getString("l"), LatLon(o.getDouble("ba"), o.getDouble("bo")), o.getString("f"), LatLon(o.getDouble("fa"), o.getDouble("fo")),
            o.str("by")?.let(LocalTime::parse), Instant.parse(o.getString("at")), o.optJSONArray("r").objects().map { Transit.parseItinerary(it) },
        )
        /** Il rientro salvato per la stessa notte, lo stesso letto e la stessa ora, dal punto più vicino a dove si è. */
        fun pick(all: List<SavedReturn>, night: LocalDate, bed: Lodging, from: LatLon, by: LocalTime?): SavedReturn? =
            all.filter { it.night == night && it.lodging == bed.id && Geo.km(it.bed, bed.pos) < 0.05 && it.by == by && it.rides.isNotEmpty() }.minByOrNull { Geo.km(it.from, from) }
    }
}

/** Dati di viaggio che restano sul telefono e si leggono senza rete. */
class OfflineStore(private val dir: File) {
    private val lock = Mutex()
    init { dir.mkdirs() }

    suspend fun erase(): Boolean = withContext(Dispatchers.IO) { lock.withLock { dir.deleteRecursively() } }

    suspend fun addPlaces(list: List<Place>) {
        if (list.isEmpty()) return
        val now = list.map { it.id }.toSet()
        change("luoghi.json") { old -> trim(list.map { it.toJson() } + old.filter { it.optString("id") !in now }) }
    }
    /** Si tengono i più recenti. In centro a Tokyo i locali sono centinaia per volta: da soli caccerebbero via i luoghi da vedere, che servono a proporre subito un'alternativa. */
    private fun trim(l: List<JSONObject>): List<JSONObject> {
        if (l.size <= MAX) return l
        val (food, seen) = l.partition { it.optString("cat").let { c -> c == Cat.CIBO.name || c == Cat.BAR.name } }; val some = seen.take(maxOf(MAX * 3 / 4, MAX - food.size)); return some + food.take(MAX - some.size)
    }
    suspend fun places(near: LatLon, radiusM: Int, cats: Set<Cat>): List<Place> = read("luoghi.json").mapNotNull { try { Place.fromJson(it) } catch (_: RuntimeException) { null } catch (_: JSONException) { null } }
        .filter { it.cat in cats && Geo.km(near, it.pos) * 1000 <= radiusM }

    suspend fun addReturn(r: SavedReturn) {
        val yesterday = LocalDate.now(ZONE).minusDays(2).toString()
        change("rientri.json") { old ->
            (listOf(r.toJson()) + old.filter { o ->
                o.optString("n") >= yesterday && !(o.optString("n") == r.night.toString() && o.optString("l") == r.lodging && o.str("by") == r.by?.toString() && Geo.km(LatLon(o.optDouble("fa"), o.optDouble("fo")), r.from) < 0.1)
            }).take(60)
        }
    }
    /** Toglie i rientri il cui punto di partenza ha un nome che comincia così. */
    suspend fun dropReturns(name: String) = change("rientri.json") { old -> old.filterNot { it.optString("f").startsWith(name) } }
    suspend fun returns(): List<SavedReturn> = read("rientri.json").mapNotNull { try { SavedReturn.fromJson(it) } catch (_: RuntimeException) { null } catch (_: JSONException) { null } }

    private suspend fun read(name: String): List<JSONObject> = withContext(Dispatchers.IO) { lock.withLock { load(name) } }
    private suspend fun change(name: String, edit: (List<JSONObject>) -> List<JSONObject>) = withContext(Dispatchers.IO) {
        lock.withLock {
            try {
                File(dir, name).replace(JSONArray(edit(load(name))).toString().toByteArray())
            } catch (_: IOException) { /* memoria piena: restano i dati di prima */ }
        }
    }
    private companion object { const val MAX = 4000 }
    private fun load(name: String): List<JSONObject> = try { File(dir, name).takeIf { it.exists() }?.let { JSONArray(it.readText()).objects() }.orEmpty() } catch (_: JSONException) { emptyList() } catch (_: IOException) { emptyList() }
}