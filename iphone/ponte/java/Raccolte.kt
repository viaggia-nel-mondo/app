// Le funzioni di Java sulle raccolte che Kotlin su iPhone non ha, più i confronti con un valore che potrebbe mancare (in Java si possono scrivere).
package ponte

import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZonedDateTime

/** Una copia in ordine di chiave: l'app la usa solo per leggerla o per farne una mappa normale. */
fun <K : Comparable<K>, V> Map<out K, V>.toSortedMap(): LinkedHashMap<K, V> = LinkedHashMap<K, V>().also { m -> entries.sortedBy { it.key }.forEach { m[it.key] = it.value } }
fun <K, V> Map<out K, V>.toSortedMap(by: Comparator<in K>): LinkedHashMap<K, V> = LinkedHashMap<K, V>().also { m -> entries.sortedWith { a, b -> by.compare(a.key, b.key) }.forEach { m[it.key] = it.value } }
fun <T : Comparable<T>> Iterable<T>.toSortedSet(): LinkedHashSet<T> = LinkedHashSet(sorted())
fun <T> Iterable<T>.toSortedSet(by: Comparator<in T>): LinkedHashSet<T> = LinkedHashSet(sortedWith(by))

fun <K, V : Any> MutableMap<K, V>.putIfAbsent(k: K, v: V): V? = get(k) ?: run { put(k, v); null }
fun <K, V : Any> MutableMap<K, V>.merge(k: K, v: V, f: (V, V) -> V?): V? { val n = get(k)?.let { f(it, v) } ?: if (containsKey(k)) null else v; if (n == null) remove(k) else put(k, n); return n }
fun <K, V> Map<K, V>.getOrDefault(k: K, or: V): V = if (containsKey(k)) getValue(k) else or
fun <K, V : Any> MutableMap<K, V>.computeIfAbsent(k: K, f: (K) -> V?): V? = get(k) ?: f(k)?.also { put(k, it) }
fun <K, V : Any> MutableMap<K, V>.compute(k: K, f: (K, V?) -> V?): V? { val n = f(k, get(k)); if (n == null) remove(k) else put(k, n); return n }
fun <T> MutableCollection<T>.removeIf(f: (T) -> Boolean): Boolean { val i = iterator(); var any = false; while (i.hasNext()) if (f(i.next())) { i.remove(); any = true }; return any }

operator fun LocalDate.compareTo(o: LocalDate?): Int = compareTo(o!!)
operator fun LocalTime.compareTo(o: LocalTime?): Int = compareTo(o!!)
operator fun LocalDateTime.compareTo(o: LocalDateTime?): Int = compareTo(o!!)
operator fun ZonedDateTime.compareTo(o: ZonedDateTime?): Int = compareTo(o!!)
operator fun Instant.compareTo(o: Instant?): Int = compareTo(o!!)
operator fun Duration.compareTo(o: Duration?): Int = compareTo(o!!)
fun LocalDate.atTime(t: LocalTime?): LocalDateTime = atTime(t!!)
fun LocalTime.atDate(d: LocalDate?): LocalDateTime = atDate(d!!)
fun LocalDate.isBefore(o: LocalDate?) = isBefore(o!!)
fun LocalDate.isAfter(o: LocalDate?) = isAfter(o!!)
fun Instant.isBefore(o: Instant?) = isBefore(o!!)
fun Instant.isAfter(o: Instant?) = isAfter(o!!)
