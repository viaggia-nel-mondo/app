package it.viaggio.giappone.core

import java.security.MessageDigest
import java.security.SecureRandom
import java.time.LocalDate
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/*
 * Lo stesso viaggio su più telefoni. Ogni viaggio condiviso ha una sua stanza online: un foglio solo, chiuso con una chiave che sta nell'invito e in nessun altro posto.
 * Le voci e il modo di unirle sono quelli di [Sync], ma la copia nel proprio account è un'altra cosa: qui dentro il viaggio si chiama sempre [Together.UID].
 */

/** L'invito a un viaggio condiviso. [key] apre la stanza: chi ce l'ha vede il viaggio e lo può cambiare, quindi si manda solo a chi viene. */
data class Invite(val key: String, val title: String = "") {
    /** Il contenuto del file da mandare. */
    fun text(): String = JSONObject().put("tipo", MARK).put("formato", 1).put("chiave", key).put("nome", title).toString()
    /** La chiave in una riga sola: sta nel codice da inquadrare e in fondo al messaggio, per chi preferisce copiarlo. */
    val line get() = "VIAGGIO-INVITO:1:$key"
    /** Le parole che lo accompagnano. [file]: c'è anche il file da toccare, altrimenti basta copiare il messaggio. */
    fun message(file: Boolean = true) = "👥 Organizziamo insieme il viaggio «${title.ifBlank { "in due" }}»: quello che cambia uno lo vede anche l'altro.\n\n" +
        (if (file) "Apri il file con l'app Viaggia nel mondo (VNM sotto l'icona), dalla versione 3.0. Se non si apre copia" else "Serve l'app Viaggia nel mondo, dalla versione 3.0. Copia") + " tutto questo messaggio, poi nell'app vai in Impostazioni e tocca «Ho ricevuto un invito».\n\n$line"

    companion object {
        private const val MARK = "viaggio-invito"; const val NAME = 60
        private val one = Regex("VIAGGIO-INVITO:(\\d{1,3}):([0-9a-f]{64})(?![0-9a-f])"); private val good = Regex("[0-9a-f]{64}")
        fun newKey(): String = ByteArray(32).also { SecureRandom().nextBytes(it) }.hex()
        fun isInvite(s: String) = s.length < 100_000 && ("VIAGGIO-INVITO:" in s || "\"$MARK\"" in s && s.trimStart('\uFEFF', ' ', '\n', '\r').startsWith("{"))
        /** Nullo se è rovinato, o scritto da una versione più nuova. */
        fun read(s: String): Invite? {
            one.find(s)?.let { m -> return if (m.groupValues[1] == "1") Invite(m.groupValues[2]) else null }
            return try {
                val o = JSONObject(s.trim().removePrefix("\uFEFF")); val k = o.optString("chiave")
                if (o.optString("tipo") != MARK || o.optInt("formato") != 1 || !good.matches(k)) null else Invite(k, Shared.line(o.optString("nome"), NAME))
            } catch (_: JSONException) { null }
        }
        internal fun fits(k: String) = good.matches(k)
    }
}

/**
 * Un viaggio condiviso, visto da questo telefono. [me]: come si chiama questo telefono nella stanza; [mates]: quanti altri ci sono; [heard]: quando uno di loro ha salvato l'ultima volta;
 * [at]: quando si è guardato l'ultima volta; [end]: se la condivisione è finita ma la stanza non lo sa ancora, perché mancava la rete.
 */
data class Share(val box: String, val key: String, val me: String = Sync.newUid().take(12), val mates: Int = 0, val heard: Long = 0, val at: Long = 0, val end: End = End.NO) {
    /** [ESCO]: solo questo telefono; [CHIUDO]: per tutti. */
    enum class End { NO, ESCO, CHIUDO }
    val on get() = end == End.NO
    val room get() = Lock(key).room

    companion object {
        const val KEY = "insieme"
        fun json(l: List<Share>): String = JSONArray(l.map { JSONObject().put("v", it.box).put("k", it.key).put("io", it.me).put("n", it.mates).put("s", it.heard).put("t", it.at).put("f", it.end.name) }).toString()
        fun list(json: String?): List<Share> = try {
            json?.let { JSONArray(it).objects().map { o -> Share(o.getString("v"), o.getString("k"), o.getString("io"), o.optInt("n"), o.optLong("s"), o.optLong("t"), End.entries.firstOrNull { e -> e.name == o.optString("f") } ?: End.NO) }.filter { s -> Invite.fits(s.key) } }.orEmpty()
        } catch (_: JSONException) { emptyList() }
    }
}

/** Lo spazio comune: un foglio per stanza e, accanto, i pezzi dei file. Chi lo tiene vede solo nomi senza senso e dati chiusi a chiave. */
interface Shelf {
    /** [stamp]: la versione del foglio, da ridare com'è. */
    class Page(val stamp: String, val bytes: ByteArray)
    /** La versione del foglio, senza scaricarlo; nullo se non c'è. */
    fun stamp(room: String): String?
    fun read(room: String): Page?
    /** Scrive solo se nel frattempo non l'ha fatto un altro. [stamp]: la versione che si conosce, nullo se il foglio deve ancora nascere. Dà la versione nuova, o nullo se non era più quella. */
    fun write(room: String, bytes: ByteArray, stamp: String?): String?
    fun drop(room: String)
    fun piece(room: String, name: String): ByteArray?
    fun keep(room: String, name: String, bytes: ByteArray)
    fun forget(room: String, name: String)
    /** Quanto può pesare un foglio, e un pezzo di file. */
    companion object { const val LIMIT = 900_000; const val PIECE = 700_000 }
}

private fun ByteArray.hex() = joinToString("") { (it.toInt() and 255).toString(16).padStart(2, '0') }

/** La serratura di una stanza. Il nome della stanza e quelli dei file nascono dalla chiave, ma da loro alla chiave non si torna. */
internal class Lock(private val key: String) {
    private val vault = Vault(key)
    private fun hash(s: String) = MessageDigest.getInstance("SHA-256").digest(s.toByteArray()).hex().take(32)
    val room = hash("stanza/$key")
    fun file(name: String) = hash("file/$key/$name")
    /** [place]: il nome del foglio o del file, così uno non può passare per un altro. */
    fun close(data: ByteArray, place: String) = vault.close(data, place.toByteArray())
    fun open(b: ByteArray, place: String): ByteArray? = vault.open(b, place.toByteArray())
    fun sheet(p: Shelf.Page): Sheet = Sheet.read(String(open(p.bytes, room) ?: throw SyncException(Sheet.BAD)))
}

/** Che cosa c'è nella stanza: le voci del viaggio, i telefoni collegati con l'ora del loro ultimo salvataggio, i file dei biglietti con il numero di pezzi. */
class Sheet(val voices: Map<String, Rec>, val phones: Map<String, Long> = emptyMap(), val files: Map<String, Int> = emptyMap()) {
    fun text(): String = JSONObject().put("tipo", MARK).put("formato", 1).put("telefoni", JSONObject(phones)).put("file", JSONObject(files)).put("viaggio", Sync.write(voices)).toString()

    companion object {
        private const val MARK = "viaggio-insieme"; internal const val PHONES = 20; private val file = Regex("[a-z0-9-]{8,60}\\.pkpass")
        const val BAD = "I dati del viaggio condiviso non si leggono: non cambio nulla su questo telefono."
        private const val NEWER = "L'altro telefono ha una versione più nuova dell'app: aggiorna anche questo."
        /** L'elenco dei telefoni non cresce senza fine: restano gli ultimi che hanno salvato. */
        internal fun latest(m: Map<String, Long>): Map<String, Long> = if (m.size <= PHONES) m else m.entries.sortedByDescending { it.value }.take(PHONES).associate { it.key to it.value }
        /** Si tiene solo ciò che appartiene a un viaggio condiviso: il resto del telefono non si può toccare da qui. */
        fun read(s: String): Sheet = try {
            val o = JSONObject(s); if (o.optString("tipo") != MARK) throw SyncException(BAD); if (o.getInt("formato") > 1) throw SyncException(NEWER)
            fun names(k: String) = o.optJSONObject(k)?.keys()?.asSequence()?.toList().orEmpty()
            val v = Sync.read(o.getString("viaggio")).filter { (k, r) -> Together.shared(k) && (r.gone || r.v != null) }
            if (v[Together.BOX]?.gone != false) throw SyncException(BAD)
            Sheet(v, latest(names("telefoni").associateWith { o.getJSONObject("telefoni").getLong(it) }),
                names("file").filter(file::matches).associateWith { o.getJSONObject("file").getInt(it) }.filterValues { it in 1..99 })
        } catch (_: JSONException) { throw SyncException(BAD) }
    }
}

/**
 * Com'era la stanza l'ultima volta. [odd]: le voci che questo telefono scrive a modo suo, perché le ricalcola o non le conosce, oppure non ha (nullo).
 * Finché restano così non sono modifiche: senza questo elenco due telefoni che scrivono la stessa cosa in due modi se la rimanderebbero all'infinito.
 */
class Memo(val stamp: String, val sheet: Sheet, val odd: Map<String, String?> = emptyMap()) {
    /** Le voci di adesso, con quelle scritte a modo suo rimesse come sono nella stanza. */
    fun real(here: Map<String, String>): Map<String, String> {
        val out = HashMap(here)
        for ((k, v) in odd) if (here[k] == v) { val r = sheet.voices[k]; if (r == null || r.gone) out.remove(k) else out[k] = r.v!! }
        return out
    }
    fun text(): String = JSONObject().put("versione", stamp).put("foglio", sheet.text()).put("diverse", JSONObject(odd.filterValues { it != null })).put("mancano", JSONArray(odd.filterValues { it == null }.keys)).toString()
    companion object {
        /** Nullo se non si legge più: allora si riparte come chi entra adesso, e non si cancella niente. */
        fun read(s: String): Memo? = try {
            val o = JSONObject(s); val d = o.getJSONObject("diverse"); val m = o.getJSONArray("mancano")
            Memo(o.getString("versione"), Sheet.read(o.getString("foglio")), d.keys().asSequence().associateWith<String, String?> { d.getString(it) } + (0 until m.length()).associate { m.getString(it) to null })
        } catch (_: JSONException) { null } catch (_: SyncException) { null }
    }
}

/**
 * I giri di un viaggio condiviso. Parla con la stanza ma non scrive sul telefono: dà le modifiche, che si applicano solo se nel frattempo niente è cambiato.
 * [home]: il paese di chi usa questo telefono; [remind]: vuole l'avviso del check-in; [fits]: se un giorno arrivato da un altro telefono si legge tutto.
 */
class Together(
    private val shelf: Shelf, private val home: String, private val remind: Boolean,
    private val readFile: (String) -> ByteArray?, private val hasFile: (String) -> Boolean, private val fits: (String) -> Boolean = { true },
) {
    /** [put]: che cosa scrivere sul telefono, nullo per togliere; [stamp] e [sheet]: la stanza com'è adesso; [files]: i file scaricati; [news]: che cosa hanno cambiato gli altri. */
    class Done(val put: Map<String, String?>, val box: Box, val share: Share, val stamp: String, val sheet: Sheet, val files: Map<String, ByteArray>, val news: List<String>)
    /** Un viaggio visto dall'invito, prima di entrare. */
    class Look(val title: String, val trip: Trip?, val phones: Int)

    fun look(key: String): Look? {
        val lock = Lock(key); val s = lock.sheet(shelf.read(lock.room) ?: return null); fun live(k: String) = s.voices[k]?.takeIf { !it.gone }?.v
        return try {
            Look(Box.title(Box.of("", JSONObject(live(BOX)!!)), s.voices.filter { it.key.startsWith("${U}lodgings|") && !it.value.gone }.map { Lodging.fromJson(JSONObject(it.value.v!!)) }), Trip.of(live("${U}trip")), s.phones.size)
        } catch (_: JSONException) { throw SyncException(Sheet.BAD) } catch (_: RuntimeException) { throw SyncException(Sheet.BAD) }
    }

    /** Apre la stanza con il viaggio com'è adesso. */
    fun start(s: Share, all: Map<String, *>, b: Box, now: Long): Done = turn(s, all, b, null, now, true)!!

    /** Entra in una stanza che c'è già; nullo se non c'è più. Se lo stesso viaggio è già fra [mine] si uniscono, altrimenti ne nasce uno nuovo. */
    fun join(s: Share, all: Map<String, *>, mine: List<Box>, now: Long): Done? {
        val lock = Lock(s.key); val page = shelf.read(lock.room) ?: return null
        val (ids, found) = Sync.identify(all, mine, emptyMap(), lock.sheet(page).voices)
        return turn(s, all, if (UID in found) mine.first { ids[it.id] == UID } else null, null, now, false, page)
    }

    /** Un giro: manda ciò che è cambiato qui e prende ciò che hanno cambiato gli altri. Nullo se la stanza non c'è più: qualcuno ha chiuso la condivisione per tutti. */
    fun meet(s: Share, all: Map<String, *>, b: Box, memo: Memo?, now: Long): Done? = turn(s, all, b, memo, now, false)

    /** Vero se nella stanza non è cambiato niente: basta la versione del foglio, senza scaricarlo. */
    fun still(s: Share, memo: Memo) = shelf.stamp(s.room) == memo.stamp

    private fun turn(s: Share, all: Map<String, *>, b: Box?, memo: Memo?, now: Long, create: Boolean, first: Shelf.Page? = null): Done? {
        val lock = Lock(s.key); val old = memo?.sheet; val here = if (b == null) emptyMap() else mine(all, b)
        // Chi entra, o ha perso il registro, non sa che cosa ha cambiato: a parità di voce vale quella della stanza, e non si cancella niente.
        val near = if (b == null) emptyMap() else Sync.advance(old?.voices.orEmpty(), memo?.real(here) ?: here, now, if (old == null && !create) setOf(UID) else emptySet())
        val fresh = create || old != null && near != old.voices
        if (memo != null && !fresh) {
            val t = shelf.stamp(lock.room) ?: return null
            if (t == memo.stamp) return Done(emptyMap(), b!!, s.copy(at = now), t, memo.sheet, emptyMap(), emptyList())
        }
        var page = first
        repeat(TRIES) { n ->
            // Di solito nessun altro ha salvato nel frattempo: la prima volta si scrive senza rileggere.
            val blind = n == 0 && fresh; if (!blind && (n > 0 || page == null)) page = shelf.read(lock.room)
            val p = page; if (p == null && !blind && !create) return null
            val far = (if (blind) old else p?.let(lock::sheet)) ?: Sheet(emptyMap())
            val voices = Sync.prune(Sync.merge(near, far.voices), now)
            // Prima di scrivere si controlla che qui si possa leggere tutto.
            val (put, box) = bring(voices, all, b, memo)
            val want = Sync.files(voices); val files = far.files.filterKeys { it in want }.toMutableMap(); val lack = want.filter { it !in files && hasFile(it) }
            var stamp = if (blind) memo?.stamp else p?.stamp; var sheet = far
            // Chi arriva si aggiunge all'elenco dei telefoni, finché c'è posto.
            val entering = s.me !in far.phones && far.phones.size < Sheet.PHONES
            if (voices != far.voices || entering || lack.isNotEmpty() || files.size < far.files.size) {
                // Prima i file, poi il foglio che li nomina: chi legge a metà non trova nomi senza niente dietro.
                for (f in lack) readFile(f)?.let { data -> val id = lock.file(f); val b = lock.close(data, id); val k = (b.size + Shelf.PIECE - 1) / Shelf.PIECE
                    if (k <= 99) { repeat(k) { shelf.keep(lock.room, "$id-$it", b.copyOfRange(it * Shelf.PIECE, minOf(b.size, (it + 1) * Shelf.PIECE))) }; files[f] = k } }
                sheet = Sheet(voices, Sheet.latest(far.phones + (s.me to now)), files)
                val bytes = lock.close(sheet.text().toByteArray(), lock.room); if (bytes.size > Shelf.LIMIT) throw SyncException(BIG)
                stamp = shelf.write(lock.room, bytes, stamp) ?: return@repeat
                for ((f, k) in far.files) if (f !in files) repeat(k) { shelf.forget(lock.room, "${lock.file(f)}-$it") }
            }
            val got = HashMap<String, ByteArray>(); for (f in want) if (!hasFile(f)) sheet.files[f]?.let { fetch(lock, f, it) }?.let { got[f] = it }
            val others = sheet.phones - s.me
            return Done(put, box, s.copy(box = box.id, mates = others.size, heard = maxOf(s.heard, others.values.maxOrNull() ?: 0), at = now), stamp!!, sheet, got, if (b == null) emptyList() else news(here, mine(with(all, put), box)))
        }
        throw SyncException("Non sono riuscito ad aggiornare il viaggio condiviso. Riprovo tra poco.")
    }
    private fun fetch(lock: Lock, f: String, pieces: Int): ByteArray? {
        val id = lock.file(f); var b = ByteArray(0)
        for (n in 0 until pieces) b += shelf.piece(lock.room, "$id-$n") ?: return null
        return lock.open(b, id)
    }

    /** Toglie questo telefono dalla stanza. Se non resta nessun altro, o se si chiude per tutti ([everyone]), la stanza sparisce con i suoi file. */
    fun leave(s: Share, everyone: Boolean) {
        val lock = Lock(s.key)
        repeat(TRIES) {
            val p = shelf.read(lock.room) ?: return
            val sheet = try { lock.sheet(p) } catch (e: SyncException) { if (everyone) return shelf.drop(lock.room) else throw e }
            val left = sheet.phones - s.me
            if (everyone || left.isEmpty()) { for ((f, k) in sheet.files) repeat(k) { shelf.forget(lock.room, "${lock.file(f)}-$it") }; return shelf.drop(lock.room) }
            if (left.size == sheet.phones.size) return
            if (shelf.write(lock.room, lock.close(Sheet(sheet.voices, left, sheet.files).text().toByteArray(), lock.room), p.stamp) != null) return
        }
        throw SyncException("Non sono riuscito a uscire dal viaggio condiviso. Riprovo tra poco.")
    }

    /** Porta sul telefono le voci della stanza. [b] nullo: qui il viaggio non c'è ancora. Una voce che questa versione non sa leggere resta com'era. */
    private fun bring(voices: Map<String, Rec>, all: Map<String, *>, b: Box?, memo: Memo?): Pair<Map<String, String?>, Box> = try {
        val had = if (b == null) emptyMap() else own(all, b.id) + all.filterKeys { it == b.id + "dayplan" }
        val full = if (b == null) emptyMap() else Sync.collect(had, listOf(b), mapOf(b.id to UID)); val here = full.filterKeys(::shared).mapValues { (k, v) -> plain(k, v) }
        val m = HashMap<String, Rec>(); val odd = memo?.odd.orEmpty()
        for (k in voices.keys + odd.keys) {
            val r = voices[k]
            // Scritta a modo suo da questo telefono, e nella stanza non è cambiata: resta così.
            if (k in odd && r == memo!!.sheet.voices[k] && here[k] == odd[k]) { full[k]?.let { m[k] = Rec(it, r?.t ?: 1) }; continue }
            if (r == null) continue
            if (r.gone) m[k] = r else if (!fits(k, r.v!!)) full[k]?.let { m[k] = Rec(it, r.t) } else m[k] = Rec(dress(k, r.v, full[k]), r.t)
        }
        // Le voci dei voli ogni telefono se le calcola da sé.
        for ((k, v) in full) if (k.startsWith(FLY)) m[k] = Rec(v, 1)
        val c = Sync.apply(m, had, listOfNotNull(b), if (b == null) emptyMap() else mapOf(b.id to UID)); val box = c.boxes.first().copy(closed = b?.closed); val pre = box.id
        val put = HashMap(c.put); fun now(k: String) = if (pre + k in put) put[pre + k] else had[pre + k] as? String
        if (pre + "tickets" in put || pre + "wishes" in put) {
            // Quello che si farebbe salvando un biglietto a mano: andata e ritorno, avviso del check-in, voci nelle giornate.
            val seen = Ticket.list(had[pre + "tickets"] as? String).map { it.id }.toSet(); val raw = Ticket.list(now("tickets")); val codes = (Lodging.list(now("lodgings")).map { Land.of(it.pos).code } + box.dest).filter { it.isNotBlank() }.toSet()
            val l = Ticket.sort(Journey.arrange(CheckIn.remindNew(raw, seen, remind), home, codes, seen)); val w = Wish.list(now("wishes")); val s = Ticket.settle(w, l)
            if (l != raw) put[pre + "tickets"] = Ticket.json(l)
            if (s != w) put[pre + "wishes"] = JSONArray(s.map { it.toJson() }).toString()
        }
        put.filter { (k, v) -> k.substring(pre.length) in lists && items(v) == items(had[k] as? String) }.keys.forEach(put::remove)
        put to box
    } catch (_: JSONException) { throw SyncException(Sheet.BAD) } catch (_: RuntimeException) { throw SyncException(Sheet.BAD) }

    private fun fits(k: String, v: String): Boolean = try {
        when (k.substring(U.length).substringBefore('|')) {
            "trip" -> Trip.of(v) != null; "lodgings" -> { Lodging.fromJson(JSONObject(v)); true }; "wishes" -> { Wish.fromJson(JSONObject(v)); true }; "tickets" -> { Ticket.fromJson(JSONObject(v)); true }
            "spend" -> { Expense.fromJson(JSONObject(v)); true }; "people" -> { Person.list("[$v]"); true }; Skip.KEY -> { Skip.list("[$v]"); true }
            "plan" -> JSONObject(v).getString("day") == LocalDate.parse(k.substringAfterLast('|')).toString() && fits(v); else -> { JSONObject(v); true }
        }
    } catch (_: JSONException) { false } catch (_: RuntimeException) { false }

    companion object {
        /** Dentro la stanza il viaggio si chiama sempre così. */
        const val UID = "viaggioinsieme"; const val BOX = "$UID|box"
        private const val U = "$UID|"; private const val FLY = "${U}wishes|volo/"; private const val DAYS = "${U}plan|"; private const val TRIES = 5
        private const val BIG = "Questo viaggio è troppo grande per tenerlo uguale su più telefoni: prova a togliere i giorni che non servono."
        private val lists = setOf("lodgings", "wishes", "tickets", "people", "spend", Skip.KEY)

        /** Le voci che si condividono. Restano a ciascuno l'assicurazione, le risposte date al pilota e le voci dei voli, che dipendono dal paese di casa. */
        internal fun shared(k: String) = k.startsWith(U) && !k.startsWith(FLY) && k.substring(U.length).let { it == "box" || it == "trip" || '|' in it && it.substringBefore('|').let { p -> p in lists || p == "plan" } }

        /** I dati di un viaggio che si condividono, come stanno sul telefono. */
        fun own(all: Map<String, *>, id: String): Map<String, Any?> = all.filterKeys { it.startsWith(id) && it.substring(id.length).let { k -> k == "trip" || k in lists || k.startsWith("plan/") } }

        /** Le voci da mandare. Che il viaggio sia tra quelli conclusi riguarda solo chi l'ha messo via. */
        fun mine(all: Map<String, *>, b: Box): Map<String, String> = Sync.collect(own(all, b.id), listOf(b.copy(closed = null)), mapOf(b.id to UID)).filterKeys(::shared).mapValues { (k, v) -> plain(k, v) }

        /** Le voci che qui sono scritte in un altro modo rispetto alla stanza, da ricordare subito dopo aver applicato le modifiche. */
        fun odd(s: Sheet, here: Map<String, String>): Map<String, String?> { val live = s.voices.filterValues { !it.gone }; return (here.keys + live.keys).filter { here[it] != live[it]?.v }.associateWith { here[it] } }

        /** Una voce senza ciò che resta a ogni telefono. Di una giornata: il punto in cui ci si trova. Di un biglietto: l'avviso del check-in e, se nessuno l'ha scelto a mano, se il volo è di andata o di ritorno. */
        private fun plain(k: String, v: String) = if (k.startsWith(DAYS)) away(v) else if (!k.startsWith("${U}tickets|")) v else JSONObject(v).let { o -> o.remove("av"); if (!o.optBoolean("m")) o.remove("w"); Sync.canon(o) }
        /** Il contrario: ciò che manca si riprende da quello che c'è già qui. */
        private fun dress(k: String, v: String, had: String?) = if (k.startsWith(DAYS)) back(v, had) else if (!k.startsWith("${U}tickets|")) v else JSONObject(v).let { o ->
            val h = had?.let { JSONObject(it) }; o.put("av", h?.optBoolean("av") == true); if (!o.optBoolean("m")) o.put("w", h?.str("w") ?: Way.INTERNO.name); Sync.canon(o) }

        /** Un tragitto che parte o finisce dove ci si trova, o la pausa fatta lì: hanno le coordinate, il tragitto anche nel suo disegno. */
        private fun here(i: JSONObject) = listOf("fn", "tn", "n").any { i.optString(it) == DayItem.HERE }
        /** Una giornata senza dire dove ci si trova. Le tappe, i loro orari e i tragitti fra una e l'altra restano. */
        private fun away(v: String): String {
            if (DayItem.HERE !in v) return v
            val o = JSONObject(v); val l = o.optJSONArray("items").objects(); val rest = l.filterNot(::here)
            return if (rest.size == l.size) v else Sync.canon(o.put("items", JSONArray(rest)))
        }
        /** La giornata arrivata da un altro, con i tragitti di chi ha in mano questo telefono: ognuno torna al suo posto se la tappa a cui porta, o da cui si torna, è rimasta alla stessa ora. */
        private fun back(v: String, had: String?): String {
            val x = away(v); if (had == null || DayItem.HERE !in had) return x
            if (away(had) == x) return had
            // Una tappa, o una pausa, si riconosce da che cos'è e dall'ora in cui comincia o finisce.
            fun mark(i: JSONObject?, time: String) = i?.takeIf { it.optString("t") != "m" }?.let { (it.optJSONObject("p")?.optString("id") ?: it.optString("n")) to it.optString(time) }
            val o = JSONObject(x); val out = o.optJSONArray("items").objects().toMutableList(); val old = JSONObject(had).optJSONArray("items").objects(); var i = 0
            while (i < old.size) {
                if (!here(old[i])) { i++; continue }
                val run = old.drop(i).takeWhile(::here); val from = mark(old.getOrNull(i - 1), "e"); i += run.size; val to = mark(old.getOrNull(i), "s")
                // Se qualcuno ha già calcolato un altro modo di arrivarci vale quello.
                val at = if (i < old.size) out.indexOfFirst { to != null && mark(it, "s") == to }.takeIf { it >= 0 && out.getOrNull(it - 1)?.optString("t") != "m" } else out.size.takeIf { from != null && mark(out.lastOrNull(), "e") == from }
                if (at != null) out.addAll(at, run)
            }
            return if (out.none(::here)) x else Sync.canon(o.put("items", JSONArray(out)))
        }

        private fun items(json: String?) = json?.let { s -> JSONArray(s).objects().associate { it.getString("id") to Sync.canon(it) } }.orEmpty()
        private fun with(all: Map<String, *>, put: Map<String, String?>): Map<String, Any?> = HashMap<String, Any?>(all).also { m -> put.forEach { (k, v) -> if (v == null) m.remove(k) else m[k] = v } }

        /** Che cosa è cambiato, in poche parole. */
        internal fun news(old: Map<String, String>, new: Map<String, String>): List<String> {
            val k = (old.keys + new.keys).filter { old[it] != new[it] }.map { it.substring(U.length) }; fun any(p: String) = k.any { it.startsWith("$p|") }
            val days = k.filter { it.startsWith("plan|") }.mapNotNull { try { LocalDate.parse(it.substring(5)) } catch (_: java.time.DateTimeException) { null } }.sorted(); fun dates(m: Map<String, String>) = m["${U}trip"]?.split('/')?.take(2)
            return listOfNotNull(
                if (days.isEmpty()) null else if (days.size > 2) "programma di ${days.size} giorni" else "programma del " + days.joinToString(" e del ") { "${it.dayOfMonth}/${it.monthValue}" },
                "date del viaggio".takeIf { dates(old) != dates(new) }, "alloggi".takeIf { any("lodgings") }, "biglietti".takeIf { any("tickets") },
                "luoghi".takeIf { k.any { it.startsWith("wishes|") && !Ticket.own(it.substring(7)) } }, "spese".takeIf { any("spend") || any("people") }, "nome del viaggio".takeIf { "box" in k },
            )
        }
    }
}
