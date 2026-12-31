package java.util.concurrent.atomic

import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized

class AtomicInteger(private var v: Int = 0) {
    private val lock = SynchronizedObject()
    fun get() = synchronized(lock) { v }
    fun set(n: Int) = synchronized(lock) { v = n }
    fun addAndGet(n: Int) = synchronized(lock) { v += n; v }
    fun getAndAdd(n: Int) = synchronized(lock) { v.also { v += n } }
    fun accumulateAndGet(n: Int, f: (Int, Int) -> Int) = synchronized(lock) { v = f(v, n); v }
    fun incrementAndGet() = addAndGet(1)
    fun decrementAndGet() = addAndGet(-1)
    fun getAndIncrement() = getAndAdd(1)
    fun getAndDecrement() = getAndAdd(-1)
    fun compareAndSet(was: Int, now: Int) = synchronized(lock) { if (v == was) { v = now; true } else false }
}

class AtomicBoolean(private var v: Boolean = false) {
    private val lock = SynchronizedObject()
    fun get() = synchronized(lock) { v }
    fun set(n: Boolean) = synchronized(lock) { v = n }
    fun getAndSet(n: Boolean) = synchronized(lock) { v.also { v = n } }
    fun compareAndSet(was: Boolean, now: Boolean) = synchronized(lock) { if (v == was) { v = now; true } else false }
}
