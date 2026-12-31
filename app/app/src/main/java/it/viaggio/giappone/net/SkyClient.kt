package it.viaggio.giappone.net

import it.viaggio.giappone.core.*
import java.io.IOException
import java.util.Locale
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import org.json.JSONException
import org.json.JSONObject

/**
 * Posizioni dai transponder, raccolte da antenne di volontari. adsb.lol (dati ODbL) e, se non risponde, adsb.fi (uso personale, da citare).
 * Escono solo il nominativo del volo o la zona in cui cercarlo.
 */
class SkyClient(private val http: Http) {
    /** [sure] falso: stessa compagnia e stessa rotta, ma con un nominativo diverso dal numero del biglietto. */
    class Found(val plane: Plane, val sure: Boolean, val route: String, val source: String)

    private var lolStop = 0L
    private suspend fun ask(lol: String, fi: String): Pair<List<Plane>, String> {
        if (System.currentTimeMillis() > lolStop) try { return Sky.planes(http.fresh("https://api.adsb.lol/v2/$lol", "adsb.lol")) to "adsb.lol" }
        catch (_: IOException) { lolStop = System.currentTimeMillis() + 10 * 60_000 } catch (_: JSONException) {}
        // adsb.fi accetta una richiesta al secondo.
        delay(1100)
        return try { Sky.planes(http.fresh("https://opendata.adsb.fi/api/$fi", "adsb.fi")) to "adsb.fi" } catch (_: JSONException) { throw ServiceException("Il servizio degli aerei ha risposto in modo incomprensibile.") }
    }

    suspend fun byCallsign(c: String): Pair<Plane?, String> = ask("callsign/$c", "v2/callsign/$c").let { (l, s) -> l.filter { it.callsign == c }.minByOrNull { it.age } to s }

    /** Le sigle della rotta, per esempio "GVA-MUC". Vuoto se non è nell'archivio. */
    suspend fun route(callsign: String): String {
        if (!callsign.matches(Regex("[A-Z]{3}[A-Z0-9]{1,5}"))) return ""
        return try { JSONObject(http.plain("https://vrs-standing-data.adsb.lol/routes/${callsign.take(2)}/$callsign.json", "adsb.lol", 7 * 24 * 60)).optString("_airport_codes_iata") } catch (_: IOException) { "" } catch (_: JSONException) { "" }
    }

    /** [part] è quanta strada dovrebbe aver fatto adesso; nullo quando non si conosce l'orario. */
    suspend fun find(number: String, from: Airport?, to: Airport?, part: Double?): Found? {
        for (c in Sky.callsigns(number)) {
            val (p, s) = byCallsign(c); if (p == null) continue
            if (from == null || to == null || Sky.fits(p.pos, from.pos, to.pos)) return Found(p, true, if (from == null) route(c) else "${from.code}-${to?.code}", s)
        }
        if (from == null || to == null || part == null) return null
        // In Europa molti voli trasmettono un nominativo diverso dal numero: si cerca la stessa compagnia sulla stessa rotta.
        val long = Geo.km(from.pos, to.pos); val line = Sky.path(from.pos, to.pos); val due = Sky.along(line, part)
        val middle = if (long < 800) line[line.size / 2] else due; val miles = (long / 2 / 1.852 + 60).coerceIn(60.0, 250.0).toInt()
        val lon = Sky.beside(middle.lon, 0.0); val at = "lat/%.2f/lon/%.2f/dist/%d".format(Locale.US, middle.lat, lon, miles)
        val (all, s) = ask(at, "v3/$at"); val codes = Sky.prefixes(number)
        val some = all.filter { p -> codes.any { p.callsign.startsWith(it) } && Sky.fits(p.pos, from.pos, to.pos) && Geo.km(p.pos, due) < maxOf(350.0, long * .3) }.sortedBy { Geo.km(it.pos, due) }.take(12)
        return coroutineScope { some.map { p -> async { p to route(p.callsign) } }.awaitAll() }.firstOrNull { Sky.serves(it.second, from.code, to.code) }?.let { Found(it.first, false, it.second, s) }
    }
}
