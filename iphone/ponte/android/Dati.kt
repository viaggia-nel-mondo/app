package android.database

class Cursor internal constructor(private val row: List<String?>) : AutoCloseable {
    fun moveToFirst() = true
    fun getString(i: Int) = row[i]
    override fun close() {}
}
