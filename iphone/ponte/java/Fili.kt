// Lavori in parallelo: le stesse serrature di Android, costruite su quelle di kotlinx.
package java.util.concurrent

import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized

enum class TimeUnit(private val ms: Long) {
    MILLISECONDS(1), SECONDS(1_000), MINUTES(60_000), HOURS(3_600_000), DAYS(86_400_000);
    fun toMillis(n: Long) = n * ms
    fun toSeconds(n: Long) = n * ms / 1000
}

/** Una mappa che più lavori possono usare insieme. Chi la scorre ne vede una copia, quindi non inciampa se intanto cambia. */
class ConcurrentHashMap<K, V> : MutableMap<K, V> {
    private val lock = SynchronizedObject(); private val map = LinkedHashMap<K, V>()
    override val size get() = synchronized(lock) { map.size }
    override fun isEmpty() = size == 0
    override fun containsKey(key: K) = synchronized(lock) { map.containsKey(key) }
    override fun containsValue(value: V) = synchronized(lock) { map.containsValue(value) }
    override fun get(key: K): V? = synchronized(lock) { map[key] }
    override fun put(key: K, value: V): V? = synchronized(lock) { map.put(key, value) }
    override fun putAll(from: Map<out K, V>) = synchronized(lock) { map.putAll(from) }
    override fun remove(key: K): V? = synchronized(lock) { map.remove(key) }
    fun remove(key: K, value: V): Boolean = synchronized(lock) { if (map.containsKey(key) && map[key] == value) { map.remove(key); true } else false }
    override fun clear() = synchronized(lock) { map.clear() }
    fun putIfAbsent(key: K, value: V): V? = synchronized(lock) { map[key] ?: run { map[key] = value; null } }
    fun computeIfAbsent(key: K, make: (K) -> V): V = synchronized(lock) { map[key] ?: make(key).also { map[key] = it } }
    private fun copy() = synchronized(lock) { LinkedHashMap(map) }
    override val keys: MutableSet<K> get() = copy().keys
    override val values: MutableCollection<V> get() = copy().values
    override val entries: MutableSet<MutableMap.MutableEntry<K, V>> get() = copy().entries
    override fun toString() = copy().toString()
    companion object { fun <T> newKeySet(): MutableSet<T> = LockedSet() }
}
private class LockedSet<T> : AbstractMutableSet<T>() {
    private val lock = SynchronizedObject(); private val set = LinkedHashSet<T>()
    override val size get() = synchronized(lock) { set.size }
    override fun add(element: T) = synchronized(lock) { set.add(element) }
    override fun remove(element: T) = synchronized(lock) { set.remove(element) }
    override fun contains(element: T) = synchronized(lock) { set.contains(element) }
    override fun clear() = synchronized(lock) { set.clear() }
    override fun iterator() = synchronized(lock) { LinkedHashSet(set) }.iterator()
}
