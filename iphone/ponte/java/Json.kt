// org.json come lo fa Android: stesso ordine delle voci, stesse conversioni, stesse barre "\/". I viaggi passano da un telefono all'altro e i testi si confrontano lettera per lettera.
package org.json

import java.io.IOException

/** Su Android è un'eccezione controllata, che nessun "catch (RuntimeException)" prende: qui è lo stesso. */
class JSONException(message: String) : Exception(message)

class JSONObject() {
    private val map = LinkedHashMap<String, Any>()

    constructor(text: String) : this() { val v = JSONTokener(text).nextValue(); if (v is JSONObject) map.putAll(v.map) else throw typeMismatch(v, "JSONObject") }
    constructor(copy: Map<*, *>) : this() { copy.forEach { (k, v) -> map[(k ?: throw NullPointerException("key == null")) as String] = wrap(v) ?: NULL } }

    fun length() = map.size
    fun has(k: String) = map.containsKey(k)
    fun isNull(k: String) = map[k].let { it == null || it === NULL }
    fun keys(): Iterator<String> = map.keys.iterator()
    fun keySet(): Set<String> = map.keys
    fun names(): JSONArray? = if (map.isEmpty()) null else JSONArray(map.keys.toList())
    fun remove(k: String): Any? = map.remove(k)

    fun put(k: String, v: Boolean): JSONObject = apply { map[k] = v }
    fun put(k: String, v: Double): JSONObject = apply { map[k] = finite(v) }
    fun put(k: String, v: Int): JSONObject = apply { map[k] = v }
    fun put(k: String, v: Long): JSONObject = apply { map[k] = v }
    /** Un valore nullo toglie la voce. */
    fun put(k: String, v: Any?): JSONObject = apply { if (v == null) map.remove(k) else { if (v is Number) finite(v.toDouble()); map[k] = v } }
    fun putOpt(k: String?, v: Any?): JSONObject = if (k == null || v == null) this else put(k, v)
    fun accumulate(k: String, v: Any?): JSONObject = apply { val now = map[k]; if (now == null) put(k, v) else if (now is JSONArray) now.put(v) else map[k] = JSONArray().put(now).put(v) }

    fun opt(k: String): Any? = map[k]
    fun get(k: String): Any = map[k] ?: throw JSONException("No value for $k")
    fun getBoolean(k: String): Boolean = get(k).let { toBoolean(it) ?: throw typeMismatch(k, it, "boolean") }
    fun optBoolean(k: String, or: Boolean = false): Boolean = toBoolean(opt(k)) ?: or
    fun getDouble(k: String): Double = get(k).let { toDouble(it) ?: throw typeMismatch(k, it, "double") }
    fun optDouble(k: String, or: Double = Double.NaN): Double = toDouble(opt(k)) ?: or
    fun getInt(k: String): Int = get(k).let { toInt(it) ?: throw typeMismatch(k, it, "int") }
    fun optInt(k: String, or: Int = 0): Int = toInt(opt(k)) ?: or
    fun getLong(k: String): Long = get(k).let { toLong(it) ?: throw typeMismatch(k, it, "long") }
    fun optLong(k: String, or: Long = 0): Long = toLong(opt(k)) ?: or
    fun getString(k: String): String = get(k).let { text(it) }
    fun optString(k: String, or: String = ""): String = opt(k)?.let(::text) ?: or
    fun getJSONArray(k: String): JSONArray = get(k).let { it as? JSONArray ?: throw typeMismatch(k, it, "JSONArray") }
    fun optJSONArray(k: String): JSONArray? = opt(k) as? JSONArray
    fun getJSONObject(k: String): JSONObject = get(k).let { it as? JSONObject ?: throw typeMismatch(k, it, "JSONObject") }
    fun optJSONObject(k: String): JSONObject? = opt(k) as? JSONObject

    override fun toString(): String = StringBuilder().also { write(it, 0, 0) }.toString()
    fun toString(indent: Int): String = StringBuilder().also { write(it, indent, 0) }.toString()
    internal fun write(o: StringBuilder, indent: Int, depth: Int) = block(o, '{', '}', map.entries, indent, depth) { (k, v) -> quoted(o, k); o.append(if (indent > 0) ": " else ":"); value(o, v, indent, depth + 1) }

    companion object {
        val NULL: Any = object { override fun equals(other: Any?) = other === this || other == null; override fun hashCode() = 0; override fun toString() = "null" }
        fun quote(s: String?): String = if (s == null) "\"\"" else StringBuilder().also { quoted(it, s) }.toString()
        fun numberToString(n: Number): String {
            val d = n.toDouble(); finite(d); if (n is Double && d == 0.0 && 1 / d < 0) return "-0"
            val l = n.toLong(); return if (d == l.toDouble()) l.toString() else n.toString()
        }
        fun wrap(v: Any?): Any? = when (v) {
            null -> NULL; is JSONArray, is JSONObject, NULL -> v; is Collection<*> -> JSONArray(v); is Array<*> -> JSONArray(v.toList()); is Map<*, *> -> JSONObject(v)
            is Boolean, is Byte, is Char, is Double, is Float, is Int, is Long, is Short, is String -> v
            else -> null
        }
    }
}

class JSONArray() {
    private val list = ArrayList<Any?>()

    constructor(text: String) : this() { val v = JSONTokener(text).nextValue(); if (v is JSONArray) list.addAll(v.list) else throw typeMismatch(v, "JSONArray") }
    constructor(all: Collection<*>?) : this() { all?.forEach { list += JSONObject.wrap(it) } }
    constructor(all: Array<*>) : this() { all.forEach { list += JSONObject.wrap(it) } }

    fun length() = list.size
    fun put(v: Boolean): JSONArray = apply { list += v }
    fun put(v: Double): JSONArray = apply { list += finite(v) }
    fun put(v: Int): JSONArray = apply { list += v }
    fun put(v: Long): JSONArray = apply { list += v }
    fun put(v: Any?): JSONArray = apply { list += v }
    fun put(i: Int, v: Any?): JSONArray = apply { if (v is Number) finite(v.toDouble()); while (list.size <= i) list += null; list[i] = v }
    fun remove(i: Int): Any? = if (i in list.indices) list.removeAt(i) else null
    fun isNull(i: Int) = opt(i).let { it == null || it === JSONObject.NULL }
    fun opt(i: Int): Any? = list.getOrNull(i)
    fun get(i: Int): Any = (if (i in list.indices) list[i] else throw JSONException("Index $i out of range [0..${list.size})")) ?: throw JSONException("Value at $i is null.")
    fun getBoolean(i: Int): Boolean = get(i).let { toBoolean(it) ?: throw typeMismatch(i, it, "boolean") }
    fun optBoolean(i: Int, or: Boolean = false): Boolean = toBoolean(opt(i)) ?: or
    fun getDouble(i: Int): Double = get(i).let { toDouble(it) ?: throw typeMismatch(i, it, "double") }
    fun optDouble(i: Int, or: Double = Double.NaN): Double = toDouble(opt(i)) ?: or
    fun getInt(i: Int): Int = get(i).let { toInt(it) ?: throw typeMismatch(i, it, "int") }
    fun optInt(i: Int, or: Int = 0): Int = toInt(opt(i)) ?: or
    fun getLong(i: Int): Long = get(i).let { toLong(it) ?: throw typeMismatch(i, it, "long") }
    fun optLong(i: Int, or: Long = 0): Long = toLong(opt(i)) ?: or
    fun getString(i: Int): String = text(get(i))
    fun optString(i: Int, or: String = ""): String = opt(i)?.let(::text) ?: or
    fun getJSONArray(i: Int): JSONArray = get(i).let { it as? JSONArray ?: throw typeMismatch(i, it, "JSONArray") }
    fun optJSONArray(i: Int): JSONArray? = opt(i) as? JSONArray
    fun getJSONObject(i: Int): JSONObject = get(i).let { it as? JSONObject ?: throw typeMismatch(i, it, "JSONObject") }
    fun optJSONObject(i: Int): JSONObject? = opt(i) as? JSONObject
    fun join(by: String): String = list.joinToString(by) { v -> StringBuilder().also { value(it, v, 0, 0) }.toString() }

    override fun equals(other: Any?) = other is JSONArray && other.list == list
    override fun hashCode() = list.hashCode()
    override fun toString(): String = StringBuilder().also { write(it, 0, 0) }.toString()
    fun toString(indent: Int): String = StringBuilder().also { write(it, indent, 0) }.toString()
    internal fun write(o: StringBuilder, indent: Int, depth: Int) = block(o, '[', ']', list, indent, depth) { value(o, it, indent, depth + 1) }
}

private fun finite(d: Double): Double = if (d.isNaN() || d.isInfinite()) throw JSONException("Forbidden numeric value: $d") else d
private fun toBoolean(v: Any?): Boolean? = v as? Boolean ?: (v as? String)?.let { if (it.equals("true", true)) true else if (it.equals("false", true)) false else null }
private fun toDouble(v: Any?): Double? = (v as? Number)?.toDouble() ?: (v as? String)?.trim()?.toDoubleOrNull()
private fun toInt(v: Any?): Int? = (v as? Number)?.toInt() ?: (v as? String)?.trim()?.toDoubleOrNull()?.toInt()
private fun toLong(v: Any?): Long? = (v as? Number)?.toLong() ?: (v as? String)?.trim()?.toDoubleOrNull()?.toLong()
private fun text(v: Any): String = v as? String ?: v.toString()
private fun typeMismatch(at: Any, v: Any?, want: String) = JSONException("Value $v at $at cannot be converted to $want")
private fun typeMismatch(v: Any?, want: String) = JSONException("Value $v cannot be converted to $want")

private fun <T> block(o: StringBuilder, open: Char, close: Char, all: Collection<T>, indent: Int, depth: Int, one: (T) -> Unit) {
    fun line(d: Int) { if (indent > 0) { o.append('\n'); repeat(indent * d) { o.append(' ') } } }
    o.append(open); all.forEachIndexed { i, x -> if (i > 0) o.append(','); line(depth + 1); one(x) }; if (all.isNotEmpty()) line(depth); o.append(close)
}
private fun value(o: StringBuilder, v: Any?, indent: Int, depth: Int) {
    when (v) {
        is JSONObject -> v.write(o, indent, depth); is JSONArray -> v.write(o, indent, depth)
        null, is Boolean -> o.append(v.toString()); is Number -> o.append(JSONObject.numberToString(v))
        else -> if (v === JSONObject.NULL) o.append("null") else quoted(o, v.toString())
    }
}
private fun quoted(o: StringBuilder, s: String) {
    o.append('"')
    for (c in s) when (c) {
        '"', '\\', '/' -> { o.append('\\'); o.append(c) }
        '\t' -> o.append("\\t"); '\b' -> o.append("\\b"); '\n' -> o.append("\\n"); '\r' -> o.append("\\r"); '\u000C' -> o.append("\\f")
        else -> if (c.code <= 0x1F) o.append("\\u").append(c.code.toString(16).padStart(4, '0')) else o.append(c)
    }
    o.append('"')
}

/** Legge un testo JSON, con le stesse libertà di Android sui testi scritti male. */
class JSONTokener(text: String) {
    private val s = text.removePrefix("\uFEFF"); private var at = 0

    fun nextValue(): Any = when (val c = clean()) {
        -1 -> throw bad("End of input")
        '{'.code -> obj(); '['.code -> array()
        '\''.code, '"'.code -> string(c.toChar())
        else -> { at--; literal() }
    }

    private fun bad(why: String) = JSONException("$why at character $at of ${s.take(200)}")
    /** Il prossimo carattere che conta, saltando spazi e commenti. */
    private fun clean(): Int {
        while (at < s.length) {
            val c = s[at++]
            when (c) {
                '\t', ' ', '\n', '\r' -> continue
                '/' -> {
                    if (at == s.length) return c.code
                    when (s[at]) {
                        '*' -> { val e = s.indexOf("*/", ++at); if (e < 0) throw bad("Unterminated comment"); at = e + 2 }
                        '/' -> { at++; line() }
                        else -> return c.code
                    }
                }
                '#' -> line()
                else -> return c.code
            }
        }
        return -1
    }
    private fun line() { while (at < s.length) if (s[at++].let { it == '\r' || it == '\n' }) return }

    private fun string(q: Char): String {
        var out: StringBuilder? = null; var from = at
        while (at < s.length) {
            val c = s[at++]
            if (c == q) return if (out == null) s.substring(from, at - 1) else out.append(s, from, at - 1).toString()
            if (c == '\\') {
                if (at == s.length) throw bad("Unterminated escape sequence")
                val o = out ?: StringBuilder().also { out = it }; o.append(s, from, at - 1)
                when (val e = s[at++]) {
                    'u' -> { if (at + 4 > s.length) throw bad("Unterminated escape sequence"); val h = s.substring(at, at + 4); at += 4; o.append((h.toIntOrNull(16) ?: throw bad("Invalid escape sequence: $h")).toChar()) }
                    't' -> o.append('\t'); 'b' -> o.append('\b'); 'n' -> o.append('\n'); 'r' -> o.append('\r'); 'f' -> o.append('\u000C')
                    else -> o.append(e)
                }
                from = at
            }
        }
        throw bad("Unterminated string")
    }

    private fun literal(): Any {
        val from = at; while (at < s.length && s[at] !in "{}[]/\\:,=;# \t\u000C\r\n") at++
        val t = s.substring(from, at); if (t.isEmpty()) throw bad("Expected literal value")
        if (t.equals("null", true)) return JSONObject.NULL
        if (t.equals("true", true)) return true
        if (t.equals("false", true)) return false
        if ('.' !in t) {
            val hex = t.startsWith("0x") || t.startsWith("0X"); val octal = !hex && t.startsWith("0") && t.length > 1
            (if (hex) t.substring(2).toLongOrNull(16) else if (octal) t.substring(1).toLongOrNull(8) else t.toLongOrNull())?.let { return if (it in Int.MIN_VALUE..Int.MAX_VALUE) it.toInt() else it }
        }
        return t.toDoubleOrNull() ?: t
    }

    private fun obj(): JSONObject {
        val o = JSONObject(); val first = clean(); if (first == '}'.code) return o; if (first != -1) at--
        while (true) {
            val k = nextValue() as? String ?: throw bad("Names must be strings")
            // Android accetta anche "=" e "=>" al posto dei due punti.
            val c = clean(); if (c != ':'.code && c != '='.code) throw bad("Expected ':' after $k"); if (at < s.length && s[at] == '>') at++
            o.put(k, nextValue())
            when (clean()) { '}'.code -> return o; ';'.code, ','.code -> {}; else -> throw bad("Unterminated object") }
        }
    }

    private fun array(): JSONArray {
        val a = JSONArray(); var comma = false
        while (true) {
            when (clean()) {
                -1 -> throw bad("Unterminated array")
                ']'.code -> { if (comma) a.put(null as Any?); return a }
                ','.code, ';'.code -> { a.put(null as Any?); comma = true; continue }
                else -> at--
            }
            a.put(nextValue())
            when (clean()) { ']'.code -> return a; ','.code, ';'.code -> comma = true; else -> throw bad("Unterminated array") }
        }
    }
}
