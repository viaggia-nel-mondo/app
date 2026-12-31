package ponte

import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.toKString

/** Nelle prove le chiavi entrano già in ordine. */
fun <K : Comparable<K>, V> sortedMapOf(vararg p: Pair<K, V>): LinkedHashMap<K, V> = linkedMapOf(*p.sortedBy { it.first }.toTypedArray())
fun <T> Iterable<T>.shuffled(r: java.util.Random): List<T> { val l = toMutableList(); for (i in l.size downTo 2) { val j = r.nextInt(i); val x = l[i - 1]; l[i - 1] = l[j]; l[j] = x }; return l }
@OptIn(ExperimentalForeignApi::class) val ASSETS: String get() = platform.posix.getenv("RISORSE")!!.toKString() + "/../assets"