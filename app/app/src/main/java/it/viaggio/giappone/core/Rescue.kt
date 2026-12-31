package it.viaggio.giappone.core

import java.time.LocalDate
import org.json.JSONArray
import org.json.JSONObject

/** Numeri di emergenza e sedi diplomatiche italiane, dentro l'app: servono proprio quando la rete non c'è. */
class Rescue private constructor(val checked: LocalDate, private val numbers: Map<String, Numbers>, private val offices: Map<String, List<Office>>, private val other: Map<String, String>) {
    /** Un campo vuoto è un numero che non si è potuto confermare: meglio nessuno che uno sbagliato. */
    class Numbers(val police: String, val ambulance: String, val fire: String, val general: String) { val all get() = listOf(general, police, ambulance, fire).filter { it.isNotEmpty() }.distinct() }
    class Office(val country: String, val name: String, val address: String, val phone: String, val urgent: String, val site: String)

    fun numbers(country: String): Numbers? = numbers[country]
    fun offices(country: String): List<Office> = offices[country].orEmpty()
    /** Dove l'Italia non ha una sede, l'ambasciata del paese vicino che se ne occupa. */
    fun covering(country: String): Pair<String, List<Office>>? = if (country in offices) null else other[country]?.let { it to offices(it) }?.takeIf { it.second.isNotEmpty() }
    val countries: List<String> by lazy { (numbers.keys + offices.keys).distinct().sortedBy { Land.name(it) } }

    companion object {
        /** Ministero degli Esteri, Unità di Crisi: risponde sempre. */
        const val CRISIS = "+39 06 36225"
        val data: Rescue by lazy { read(Rescue::class.java.getResourceAsStream("/emergenze.txt")!!.use { it.readBytes().toString(Charsets.UTF_8) }) }
        fun read(text: String): Rescue {
            var day = LocalDate.EPOCH; val n = HashMap<String, Numbers>(); val s = LinkedHashMap<String, MutableList<Office>>(); val v = HashMap<String, String>()
            text.lineSequence().map { it.trim() }.filter { it.isNotEmpty() && it[0] != '#' }.forEach { line ->
                val f = line.split('|')
                when (f[0]) {
                    "D" -> day = LocalDate.parse(f[1])
                    "N" -> { require(f.size == 6) { line }; n[f[1]] = Numbers(f[2], f[3], f[4], f[5]) }
                    "S" -> { require(f.size == 7) { line }; s.getOrPut(f[1]) { mutableListOf() } += Office(f[1], f[2], f[3], f[4], f[5], f[6]) }
                    "V" -> { require(f.size == 3) { line }; v[f[1]] = f[2] }
                    else -> error(line)
                }
            }
            return Rescue(day, n, s, v)
        }
        /** Solo cifre e più: ciò che capisce il telefono. */
        fun dial(s: String) = s.filterIndexed { i, c -> c.isDigit() || c == '+' && i == 0 || c == '*' || c == '#' }
    }
}

/** L'assicurazione del viaggio, scritta dall'utente. Resta con il viaggio, come i biglietti. */
data class Cover(val id: String, val company: String = "", val policy: String = "", val phone: String = "", val note: String = "") {
    val blank get() = company.isBlank() && policy.isBlank() && phone.isBlank() && note.isBlank()
    fun toJson(): JSONObject = JSONObject().put("id", id).put("c", company).put("p", policy).put("t", phone).put("o", note)
    companion object {
        fun list(json: String?): List<Cover> = json?.let { JSONArray(it).objects().map { o -> Cover(o.getString("id"), o.optString("c").take(80), o.optString("p").take(80), o.optString("t").take(40), o.optString("o").take(400)) } }.orEmpty()
        fun json(l: List<Cover>): String = JSONArray(l.map { it.toJson() }).toString()
    }
}
