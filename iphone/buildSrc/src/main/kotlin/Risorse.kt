import javax.xml.parsers.DocumentBuilderFactory
import org.gradle.api.DefaultTask
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.tasks.InputDirectory
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import org.w3c.dom.Element

/** Traduce le risorse Android (i disegni, i nomi) in codice: su iPhone non c'è chi le legge. I numeri di R sono gli stessi per tutti. */
abstract class Risorse : DefaultTask() {
    @get:InputDirectory @get:PathSensitive(PathSensitivity.RELATIVE) abstract val from: DirectoryProperty
    @get:OutputDirectory abstract val into: DirectoryProperty

    private fun Element.a(n: String) = getAttribute("android:$n").ifEmpty { null }
    private fun kids(e: Element) = (0 until e.childNodes.length).mapNotNull { e.childNodes.item(it) as? Element }
    private fun num(s: String?) = (s?.removeSuffix("dp")?.toFloat() ?: 0f).toString() + "f"
    private fun colour(s: String): String { val h = s.removePrefix("#"); return "Color(0x" + (if (h.length == 6) "FF$h" else if (h.length == 8) h else error("Colore $s")).uppercase() + ")" }
    /** Il riempimento sfumato sta in un elemento a parte. */
    private fun shade(e: Element): String? {
        val g = kids(e).firstOrNull { it.tagName == "aapt:attr" && it.getAttribute("name") == "android:fillColor" }?.let { kids(it).single() } ?: return null; require(g.a("type") == "linear") { "Sfumatura non prevista" }
        return "Brush.linearGradient(" + kids(g).joinToString("") { num(it.a("offset")) + " to " + colour(it.a("color")!!) + ", " } + "start = Offset(${num(g.a("startX"))}, ${num(g.a("startY"))}), end = Offset(${num(g.a("endX"))}, ${num(g.a("endY"))}))"
    }
    private fun draw(e: Element, out: StringBuilder, pad: String) {
        for (k in kids(e)) when (k.tagName) {
            "path" -> {
                val fill = shade(k) ?: k.a("fillColor")?.let { "SolidColor(${colour(it)})" }; val stroke = k.a("strokeColor")?.let { "SolidColor(${colour(it)})" }
                out.append(pad).append("addPath(addPathNodes(\"${k.a("pathData")}\"), fill = $fill, stroke = $stroke, strokeLineWidth = ${num(k.a("strokeWidth"))}, strokeLineCap = StrokeCap.${(k.a("strokeLineCap") ?: "butt").replaceFirstChar(Char::uppercase)}, strokeLineJoin = StrokeJoin.${(k.a("strokeLineJoin") ?: "miter").replaceFirstChar(Char::uppercase)}, strokeLineMiter = 4f)\n")
            }
            "group" -> {
                val clip = kids(k).firstOrNull { it.tagName == "clip-path" }?.a("pathData")
                out.append(pad).append("addGroup(\"${k.a("name").orEmpty()}\", ${num(k.a("rotation"))}, ${num(k.a("pivotX"))}, ${num(k.a("pivotY"))}, ${num(k.a("scaleX") ?: "1")}, ${num(k.a("scaleY") ?: "1")}, ${num(k.a("translateX"))}, ${num(k.a("translateY"))}, ${if (clip == null) "emptyList()" else "addPathNodes(\"$clip\")"})\n")
                draw(k, out, "$pad    "); out.append(pad).append("clearGroup()\n")
            }
            "clip-path", "aapt:attr" -> {}
            else -> error("Disegno con <${k.tagName}>: il traduttore non lo conosce")
        }
    }

    @TaskAction fun run() {
        val res = from.get().asFile; val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder(); fun open(p: java.io.File) = doc.parse(p).documentElement
        val vectors = res.resolve("drawable").listFiles()!!.filter { it.extension == "xml" }.sorted().associate { it.nameWithoutExtension to open(it) }.filter { it.value.tagName == "vector" }
        val names = kids(open(res.resolve("values/strings.xml"))).associate { it.getAttribute("name") to it.textContent }
        val styles = kids(open(res.resolve("values/themes.xml"))).map { it.getAttribute("name").replace('.', '_') }.sorted(); val fonts = res.resolve("font").listFiles()!!.map { it.nameWithoutExtension }.sorted()
        fun ids(kind: String, l: Collection<String>, base: Int) = "    object $kind {\n" + l.withIndex().joinToString("") { (i, n) -> "        const val $n = ${base + i}\n" } + "    }\n"
        val s = StringBuilder("package it.viaggio.giappone\n\nimport androidx.compose.ui.geometry.Offset\nimport androidx.compose.ui.graphics.*\nimport androidx.compose.ui.graphics.vector.*\nimport androidx.compose.ui.unit.dp\n\n/** Rifatto a ogni costruzione dalle risorse Android: non si corregge a mano. */\nobject R {\n")
        s.append(ids("drawable", vectors.keys, 1000)).append(ids("string", names.keys, 2000)).append(ids("style", styles, 3000)).append(ids("font", fonts, 4000)).append("}\n\ninternal object Risorse {\n    fun text(id: Int): String = when (id) {\n")
        names.values.forEachIndexed { i, t -> s.append("        ${2000 + i} -> \"${t.replace("\\", "\\\\").replace("\"", "\\\"").replace("$", "\\$")}\"\n") }; s.append("        else -> error(\"testo \$id\")\n    }\n    fun font(id: Int): String = when (id) {\n")
        fonts.forEachIndexed { i, n -> s.append("        ${4000 + i} -> \"$n.ttf\"\n") }; s.append("        else -> error(\"carattere \$id\")\n    }\n    fun drawing(id: Int): ImageVector = when (id) {\n")
        vectors.keys.forEachIndexed { i, n -> s.append("        ${1000 + i} -> $n\n") }; s.append("        else -> error(\"disegno \$id\")\n    }\n")
        for ((n, v) in vectors) { s.append("    private val $n: ImageVector by lazy { ImageVector.Builder(\"$n\", ${num(v.a("width"))}.dp, ${num(v.a("height"))}.dp, ${num(v.a("viewportWidth"))}, ${num(v.a("viewportHeight"))}).apply {\n"); draw(v, s, "        "); s.append("    }.build() }\n") }
        into.get().asFile.apply { deleteRecursively(); mkdirs() }.resolve("R.kt").writeText(s.append("}\n").toString())
    }
}