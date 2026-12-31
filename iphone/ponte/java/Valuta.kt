package java.util

/** Il nome di una moneta. Una sigla che non esiste è un errore, come su Android. */
class Currency private constructor(private val code: String, private val name: String) {
    fun getDisplayName(l: Locale) = name
    override fun toString() = code
    companion object { fun getInstance(c: String) = Currency(c, ponte.currencyName(c) ?: throw IllegalArgumentException(c)) }
}
