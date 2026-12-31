package it.viaggio.giappone.net

import it.viaggio.giappone.core.*
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/** Programmi dei giorni come stanno sul telefono: li usano l'app e gli avvisi, che funzionano anche ad app chiusa. */
object SavedDays {
    fun items(plan: DayPlan?): JSONArray = JSONArray(plan?.items.orEmpty().map { i ->
        when (i) {
            is DayItem.Travel -> JSONObject().put("t", "m").put("fn", i.from).put("fa", i.fromPos.lat).put("fo", i.fromPos.lon)
                .put("tn", i.to).put("ta", i.toPos.lat).put("to", i.toPos.lon).put("trip", Transit.toJson(i.trip))
            is DayItem.Visit -> JSONObject().put("t", "v").put("p", i.place.toJson()).put("s", i.start.toString()).put("e", i.end.toString()).put("w", JSONArray(i.warnings))
            is DayItem.Meal -> JSONObject().put("t", "p").put("s", i.start.toString()).put("e", i.end.toString()).put("n", i.near).put("a", i.pos.lat).put("o", i.pos.lon)
        }
    })

    fun plan(o: JSONObject): DayPlan? {
        fun strings(k: String) = o.optJSONArray(k)?.let { a -> (0 until a.length()).map { a.getString(it) } }.orEmpty()
        val items = o.optJSONArray("items").objects().map { i ->
            fun t(k: String) = Instant.parse(i.getString(k))
            when (i.getString("t")) {
                "m" -> DayItem.Travel(i.getString("fn"), LatLon(i.getDouble("fa"), i.getDouble("fo")), i.getString("tn"), LatLon(i.getDouble("ta"), i.getDouble("to")), Transit.parseItinerary(i.getJSONObject("trip")))
                "v" -> DayItem.Visit(Place.fromJson(i.getJSONObject("p")), t("s"), t("e"), i.getJSONArray("w").let { w -> (0 until w.length()).map { w.getString(it) } })
                else -> DayItem.Meal(t("s"), t("e"), i.getString("n"), LatLon(i.getDouble("a"), i.getDouble("o")))
            }
        }
        return if (items.isEmpty()) null else DayPlan(items, strings("notes"), strings("skipped"), try { ZoneId.of(o.optString("zone")) } catch (_: java.time.DateTimeException) { items.firstNotNullOfOrNull { (it as? DayItem.Visit)?.place?.pos }?.zone ?: ZONE })
    }

    fun read(json: String?): SavedDay? = try {
        json?.let { val o = JSONObject(it); SavedDay(plan(o), o.optJSONArray("stops").objects().map { s -> s.getString("id") }.toSet(), o.optBoolean("stale")) }
    } catch (_: RuntimeException) { null } catch (_: JSONException) { null }

    /** Il giorno da riaprire, con il suo testo: l'ultimo guardato, [last], oppure oggi se quello è passato o non si legge. Oggi arriva con ciò che è già pronto. */
    fun reopen(last: String?, today: LocalDate, saved: (LocalDate) -> String?): Pair<LocalDate, String?> {
        val d = try { last?.let { LocalDate.parse(JSONObject(it).getString("day")) } } catch (_: RuntimeException) { null } catch (_: JSONException) { null }
        return if (d != null && d >= today) d to last else today to saved(today)
    }

    /** Gli orari non valgono più, le tappe sì. */
    fun loose(json: String): String = try { JSONObject(json).put("stale", true).toString() } catch (_: JSONException) { json }
    /** Di un viaggio concluso restano le tappe: orari e percorsi non servono più e occupano molto spazio. */
    fun slim(json: String): String = try { JSONObject(json).apply { put("items", JSONArray()); put("notes", JSONArray()); put("skipped", JSONArray()); put("stale", true) }.toString() } catch (_: JSONException) { json }

    /** Tutti gli avvisi futuri ricavati da ciò che è salvato sul telefono. Un dato rovinato non ferma gli altri. */
    fun notices(all: Map<String, *>, now: Instant, phone: ZoneId): List<Notice> {
        fun <T> safe(empty: T, block: () -> T): T = try { block() } catch (_: RuntimeException) { empty } catch (_: JSONException) { empty }
        val zone = (Land.read(all["land"] as? String) ?: Land.now).zone
        val out = mutableListOf<Notice>()
        val boxes = Box.list(all["trips"] as? String, all.keys).filter { it.closed == null }
        if (all["alerts"] == true) for (b in boxes) {
            val pre = b.id
            val wishes = safe(emptyList()) { Wish.list(all["${pre}wishes"] as? String) }; val tickets = safe(emptyList()) { Ticket.list(all["${pre}tickets"] as? String) }
            val today = now.atZone(zone).toLocalDate()
            // Oggi e i tre giorni dopo: ogni avviso e ogni apertura dell'app ripetono il calcolo.
            for (n in -1L..3L) { val d = today.plusDays(n); out += safe(emptyList()) { Notices.of(d, Today.steps(d, read(all["${pre}plan/$d"] as? String), wishes, zone, tickets), zone, Notices.lead(all["al_lead"])) } }
        }
        // Il check-in si annuncia solo per i voli scelti, anche con gli altri avvisi spenti.
        for (b in boxes) { val l = safe(emptyList()) { Ticket.list(all["${b.id}tickets"] as? String) }; out += l.filter { it.remind }.mapNotNull { t -> safe(null) { CheckIn.notice(t, l, phone) } } }
        // Le vendite riguardano solo i viaggi in Giappone, anche quando se ne sta guardando un altro.
        for (b in boxes.filter { it.japan(all) }) out += safe(emptyList()) {
            val picks = Pick.map(all["book"] as? String)
            if (picks.values.none { it.remind }) emptyList() else {
                val trip = Trip.of(all["${b.id}trip"] as? String)
                Advance.notices(Advance.items(trip, Lodging.list(all["${b.id}lodgings"] as? String), Wish.list(all["${b.id}wishes"] as? String), picks, now), phone)
            }
        }
        return out.distinctBy { it.id to it.at }.sortedBy { it.at }
    }
}