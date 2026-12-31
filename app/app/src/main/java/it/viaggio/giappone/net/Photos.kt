package it.viaggio.giappone.net

import java.io.File
import java.io.IOException
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit

/**
 * Le fotine dei luoghi che restano sul telefono. Due pagine vogliono spesso la stessa, per esempio Oggi e Programma: la scarica una sola e l'altra aspetta quella.
 * Fino al 30/12/2026 la scaricavano insieme, si rovinavano il file a vicenda e per due minuti nessuno riprovava. [read] dà nullo se il file manca o non è una foto intera.
 */
internal class Photos<T : Any>(private val read: (File) -> T?, private val clock: () -> Long = System::currentTimeMillis, private val ask: (String) -> Got) {
    /** Che cosa risponde il servizio; senza rete [ask] lancia una IOException. */
    class Got(val code: Int, val bytes: ByteArray?)

    private val gate = Semaphore(3)
    private val doors = ConcurrentHashMap<String, Mutex>()
    /** Foto non arrivate, con l'ora da cui si può riprovare: non a ogni scorrimento. */
    private val missed = ConcurrentHashMap<String, Long>()
    @Volatile private var quiet = 0L

    fun forget() = missed.clear()

    suspend fun load(dir: File, name: String): T? {
        val f = File(dir, UUID.nameUUIDFromBytes(name.toByteArray()).toString())
        return read(f) ?: doors.computeIfAbsent(name) { Mutex() }.withLock { read(f) ?: gate.withPermit { fetch(f, name) } }
    }

    private fun fetch(f: File, name: String): T? {
        val now = clock(); if (now < quiet || now < (missed[name] ?: 0L)) return null
        var rest = TRIP
        val got = try {
            val r = ask(name)
            if (r.code == 429) quiet = now + QUIET else if (r.code < 500) rest = GONE
            r.bytes?.let { b -> f.parentFile!!.mkdirs(); f.replace(b); read(f) ?: run { f.delete(); null } }
        } catch (_: IOException) { null }
        if (got == null) missed[name] = now + rest
        return got
    }

    companion object {
        /** Un inciampo della rete o del servizio passa da solo in pochi secondi; una foto che non esiste non compare. */
        private const val TRIP = 3_000L; private const val GONE = 120_000L; private const val QUIET = 60_000L
        /** Dopo quanti millisecondi riprova, sempre più di rado, chi ha ancora il luogo sullo schermo. */
        val WAITS = listOf(0L, 4_000L, 15_000L, 60_000L)
    }
}
