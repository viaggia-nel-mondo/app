package android.util

import ponte.*

/** Tiene solo gli ultimi usati. */
class LruCache<K : Any, V : Any>(private val max: Int) {
    private val lock = Any(); private val m = LinkedHashMap<K, V>()
    fun get(k: K): V? = synchronized(lock) { val v = m.remove(k); if (v != null) m[k] = v; v }
    fun put(k: K, v: V) { synchronized(lock) { m.remove(k); m[k] = v; while (m.size > max) m.remove(m.keys.first()) } }
    fun evictAll() { synchronized(lock) { m.clear() } }
}
