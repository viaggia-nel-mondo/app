// I viaggi in iCloud: uno spazio che Apple riserva all'app dentro l'account dell'utente. Chi fa l'app non lo può leggere.
@file:OptIn(ExperimentalForeignApi::class)
package ponte

import it.viaggio.giappone.core.Cloud
import it.viaggio.giappone.core.SyncException
import java.io.File
import java.io.IOException
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.withContext
import platform.CloudKit.*
import platform.Foundation.*
import platform.darwin.DISPATCH_TIME_NOW
import platform.darwin.dispatch_semaphore_create
import platform.darwin.dispatch_semaphore_signal
import platform.darwin.dispatch_semaphore_wait
import platform.darwin.dispatch_time

internal val nuvola: Cloud get() = Nuvola

/** Chi è entrato in iCloud su questo telefono, come codice che vale solo per quest'app. [first]: lo sta attivando adesso. */
internal suspend fun chiSono(first: Boolean): String = withContext(Dispatchers.IO) { Nuvola.enter(first) }

/** Un recinto solo, con una scheda per viaggio: il nome e, come allegato, i dati già cifrati dall'app. */
private object Nuvola : Cloud {
    private const val KIND = "Viaggio"; private const val NAME = "nome"; private const val DATA = "dati"
    // Si tocca iCloud solo quando l'utente lo attiva: prima di allora questo oggetto non esiste.
    private val box by lazy { CKContainer.containerWithIdentifier("iCloud.it.viaggianelmondo.app") }
    private val db by lazy { box.privateCloudDatabase() }
    private val zone by lazy { CKRecordZoneID("viaggi", CKCurrentUserDefaultName) }
    private fun id(name: String) = CKRecordID(name, zone)

    private const val OFF = "Su questo iPhone iCloud non è attivo. Accendilo in Impostazioni, toccando il tuo nome in alto."
    private const val FAR = "iCloud non raggiungibile. Controlla la connessione."
    private const val BUSY = "iCloud è molto occupato. Riprova tra qualche minuto."

    /** Le risposte di iCloud arrivano su un altro filo: chi chiede aspetta qui. */
    private fun <T> wait(start: ((T?, NSError?) -> Unit) -> Unit): T? {
        val done = dispatch_semaphore_create(0); var out: T? = null; var bad: NSError? = null
        start { v, e -> out = v; bad = e; dispatch_semaphore_signal(done) }
        if (dispatch_semaphore_wait(done, dispatch_time(DISPATCH_TIME_NOW, 90_000_000_000L)) != 0L) throw SyncException(FAR)
        bad?.let { throw Failed(it) }; return out
    }
    private class Failed(e: NSError) : RuntimeException(e.localizedDescription) {
        /** Quando qualcosa va storto a metà, il motivo vero sta dentro. */
        val code: Long = if (e.domain != CKErrorDomain) 0L else if (e.code != CKErrorPartialFailure) e.code else (e.userInfo[CKPartialErrorsByItemIDKey] as? Map<*, *>)?.values?.firstNotNullOfOrNull { (it as? NSError)?.code } ?: e.code
    }
    /** [work] con gli errori di Apple detti in parole nostre. */
    private fun <T> plainly(work: () -> T): T = try { work() } catch (e: Failed) {
        throw SyncException(when (e.code) {
            CKErrorNetworkUnavailable, CKErrorNetworkFailure, CKErrorServerResponseLost -> FAR
            CKErrorNotAuthenticated -> OFF
            CKErrorAccountTemporarilyUnavailable -> "iCloud vuole una conferma: apri Impostazioni e tocca il tuo nome in alto."
            CKErrorQuotaExceeded -> "Lo spazio di iCloud è pieno: libera spazio e riprova."
            CKErrorServiceUnavailable, CKErrorRequestRateLimited, CKErrorZoneBusy -> BUSY
            CKErrorUserDeletedZone -> "I viaggi sono stati cancellati da iCloud. Per salvarli di nuovo tocca Esci e poi Attiva iCloud."
            CKErrorManagedAccountRestricted, CKErrorPermissionFailure -> "Questo account Apple non permette all'app di usare iCloud."
            else -> "iCloud non risponde (errore ${e.code}). Riprova più tardi."
        })
    }

    fun enter(first: Boolean): String = plainly {
        val s = wait<Long> { f -> box.accountStatusWithCompletionHandler { s, e -> f(s, e) } }
        if (s == CKAccountStatusTemporarilyUnavailable) throw SyncException("iCloud vuole una conferma: apri Impostazioni e tocca il tuo nome in alto.")
        if (s == CKAccountStatusRestricted) throw SyncException("Su questo iPhone l'uso di iCloud è bloccato.")
        if (s != CKAccountStatusAvailable) throw SyncException(OFF)
        // Il recinto si crea una volta; chi l'ha cancellato dalle Impostazioni lo riavrà solo riattivando iCloud da qui.
        if (first) wait<CKRecordZone> { f -> db.saveRecordZone(CKRecordZone(zone)) { z, e -> f(z, e) } }
        wait<CKRecordID> { f -> box.fetchUserRecordIDWithCompletionHandler { r, e -> f(r, e) } }?.recordName ?: throw SyncException(OFF)
    }

    override fun list(): List<Cloud.Item> = plainly {
        val out = LinkedHashMap<String, Cloud.Item>()
        try {
            wait<Unit> { f ->
                val conf = CKFetchRecordZoneChangesConfiguration().apply { desiredKeys = listOf(NAME) }
                val op = CKFetchRecordZoneChangesOperation(listOf(zone), mapOf<Any?, Any?>(zone to conf)); var bad: NSError? = null
                op.fetchAllChanges = true; op.qualityOfService = NSQualityOfServiceUserInitiated
                op.recordWasChangedBlock = { i, r, _ -> if (i != null && r != null && r.recordType == KIND) out[i.recordName] = Cloud.Item(i.recordName, r.valueForKey(NAME) as? String ?: "", r.modificationDate?.let { (it.timeIntervalSince1970 * 1000).toLong() } ?: Long.MAX_VALUE) }
                op.recordWithIDWasDeletedBlock = { i, _ -> i?.let { out.remove(it.recordName) } }
                op.recordZoneFetchCompletionBlock = { _, _, _, _, e -> if (e != null) bad = e }
                op.fetchRecordZoneChangesCompletionBlock = { e -> f(Unit, bad ?: e) }; db.addOperation(op)
            }
        } catch (e: Failed) { if (e.code != CKErrorZoneNotFound) throw e; out.clear(); wait<CKRecordZone> { f -> db.saveRecordZone(CKRecordZone(zone)) { z, x -> f(z, x) } } }
        out.values.toList()
    }
    override fun read(id: String): ByteArray = plainly {
        val r = try { wait<CKRecord> { f -> db.fetchRecordWithID(id(id)) { r, e -> f(r, e) } } } catch (e: Failed) { if (e.code == CKErrorUnknownItem) throw SyncException("Un viaggio in iCloud è cambiato proprio adesso. Riprova."); throw e }
        val path = (r?.valueForKey(DATA) as? CKAsset)?.fileURL?.path ?: throw SyncException("Un viaggio in iCloud è incompleto. Riprova più tardi.")
        try { File(path).readBytes() } catch (_: IOException) { throw SyncException("Memoria del telefono piena o non leggibile.") }
    }
    private fun write(name: String, title: String?, b: ByteArray) = plainly {
        val f = try { File(File(Cartelle.cache, "nuvola").apply { mkdirs() }, name).apply { writeBytes(b) } } catch (_: IOException) { throw SyncException("Memoria del telefono piena o non leggibile.") }
        try {
            wait<Unit> { back ->
                val r = CKRecord(KIND, id(name)); if (title != null) r.setValue(title, NAME); r.setValue(CKAsset(NSURL.fileURLWithPath(f.absolutePath)), DATA)
                // Si scrivono solo le voci date qui: il nome di un viaggio già salvato resta com'è.
                val op = CKModifyRecordsOperation(listOf(r), null); op.savePolicy = CKRecordSaveChangedKeys; op.qualityOfService = NSQualityOfServiceUserInitiated
                op.modifyRecordsCompletionBlock = { _, _, e -> back(Unit, e) }; db.addOperation(op)
            }
            Unit
        } finally { f.delete() }
    }
    override fun create(name: String, bytes: ByteArray) = write(NSUUID().UUIDString, name, bytes)
    override fun update(id: String, bytes: ByteArray) = write(id, null, bytes)
    override fun delete(id: String) = plainly { try { wait<CKRecordID> { f -> db.deleteRecordWithID(id(id)) { i, e -> f(i, e) } } } catch (e: Failed) { if (e.code != CKErrorUnknownItem) throw e }; Unit }
}
