package java.text

import java.util.Locale

/** L'ordine alfabetico di un dizionario: accenti e maiuscole contano solo a parità di lettere. */
class Collator private constructor() : Comparator<String> {
    private fun plain(s: String) = Normalizer.normalize(s, Normalizer.Form.NFD).filter { it.code !in 0x300..0x36F }.lowercase()
    override fun compare(a: String, b: String) = plain(a).compareTo(plain(b)).let { if (it != 0) it else a.compareTo(b) }
    companion object { fun getInstance(l: Locale) = Collator() }
}
