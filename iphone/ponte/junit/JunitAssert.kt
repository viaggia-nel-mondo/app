package org.junit.Assert

import kotlin.math.abs

fun assertTrue(m: String?, v: Boolean) { if (!v) fail(m) }
fun assertTrue(v: Boolean) = assertTrue(null, v)
fun assertFalse(m: String?, v: Boolean) = assertTrue(m, !v)
fun assertFalse(v: Boolean) = assertTrue(null, !v)
fun assertEquals(want: Any?, got: Any?) = assertEquals(null, want, got)
fun assertEquals(m: String?, want: Any?, got: Any?) { if (want != got) fail((m?.let { "$it " } ?: "") + "expected:<$want> but was:<$got>") }
fun assertEquals(want: Long, got: Long) { if (want != got) fail("expected:<$want> but was:<$got>") }
fun assertEquals(m: String?, want: Long, got: Long) { if (want != got) fail((m?.let { "$it " } ?: "") + "expected:<$want> but was:<$got>") }
fun assertEquals(want: Float, got: Float, by: Float) = assertEquals(null, want.toDouble(), got.toDouble(), by.toDouble())
fun assertEquals(want: Double, got: Double, by: Double) = assertEquals(null, want, got, by)
fun assertEquals(m: String?, want: Double, got: Double, by: Double) { if (!(abs(want - got) <= by) && want != got) fail((m?.let { "$it " } ?: "") + "expected:<$want> but was:<$got>") }
fun assertNotEquals(a: Any?, b: Any?) { if (a == b) fail("Values should be different. Actual: $b") }
fun assertNotEquals(m: String?, a: Any?, b: Any?) { if (a == b) fail("$m Actual: $b") }
fun assertNull(v: Any?) = assertNull(null, v)
fun assertNull(m: String?, v: Any?) { if (v != null) fail((m?.let { "$it " } ?: "") + "expected null, but was:<$v>") }
fun assertNotNull(v: Any?) = assertNotNull(null, v)
fun assertNotNull(m: String?, v: Any?) { if (v == null) fail(m) }
fun assertSame(a: Any?, b: Any?) { if (a !== b) fail("expected same:<$a> was not:<$b>") }
fun assertNotSame(a: Any?, b: Any?) { if (a === b) fail("expected not same") }
fun assertArrayEquals(a: ByteArray?, b: ByteArray?) { if (!a.contentEquals(b)) fail("arrays differ") }
fun assertArrayEquals(a: Array<out Any?>?, b: Array<out Any?>?) { if (!a.contentDeepEquals(b)) fail("arrays differ") }
inline fun <reified T : Throwable> assertThrows(c: ponte.Class<T>, block: () -> Unit): Throwable { try { block() } catch (e: Throwable) { if (e is T) return e; throw e }; throw AssertionError("nothing thrown") }
fun fail(m: String? = null): Nothing = throw AssertionError(m ?: "")
