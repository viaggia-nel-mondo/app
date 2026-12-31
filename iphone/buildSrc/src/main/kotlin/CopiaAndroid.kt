import org.gradle.api.DefaultTask
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.ListProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputDirectory
import org.gradle.api.tasks.InputFile
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction

/**
 * Copia i file dell'app Android nel progetto iPhone, senza toccare gli originali.
 * A ogni file aggiunge gli import del ponte sulla riga del package, così i numeri di riga restano gli stessi, e applica gli adattamenti scritti in adattamenti.txt.
 * Un adattamento che non trova il suo testo ferma tutto: vuol dire che l'app Android è cambiata lì, e va guardato.
 * Una riga "!! nome" toglie una funzione o una classe intera, con ciò che ha sopra; "!- pacchetto" toglie gli import che cominciano così. Le prove che vogliono internet (live) si saltano da sole.
 */
abstract class CopiaAndroid : DefaultTask() {
    @get:InputDirectory @get:PathSensitive(PathSensitivity.RELATIVE) abstract val from: DirectoryProperty
    @get:InputFile @get:PathSensitive(PathSensitivity.NONE) abstract val changes: RegularFileProperty
    /** Percorsi da copiare, come "core/" o "net/Http.kt". Quelli con "-" davanti si saltano. */
    @get:Input abstract val pick: ListProperty<String>
    /** Vero per iPhone, dove manca tutto Java; falso per la finestra sul computer. */
    @get:Input abstract val native: Property<Boolean>
    @get:OutputDirectory abstract val into: DirectoryProperty

    private class Change(val file: String, val times: Int, val only: String, val old: String, val new: String)
    private val drops = ArrayList<Pair<String, String>>(); private val unused = ArrayList<Pair<String, String>>()

    private fun read(): List<Change> {
        val out = ArrayList<Change>(); var file = ""; var times = 1; var only = ""; val old = ArrayList<String>(); val new = ArrayList<String>()
        fun done() { if (old.isNotEmpty()) out += Change(file, times, only, old.joinToString("\n"), new.joinToString("\n")); old.clear(); new.clear() }
        changes.get().asFile.readLines().forEachIndexed { i, l ->
            when {
                l.startsWith("@@ ") -> { done(); val w = l.substring(3).trim().split(' '); file = w[0]; times = w.firstOrNull { it.startsWith("x") }?.drop(1)?.toInt() ?: 1; only = w.firstOrNull { it == "ios" || it == "pc" } ?: "" }
                l.startsWith("!! ") -> { done(); drops += file to l.substring(3).trim() }
                l.startsWith("!- ") -> { done(); l.substring(3).trim().split(' ').forEach { unused += file to it } }
                l.startsWith("-- ") -> { if (new.isNotEmpty()) done(); old += l.substring(3) }
                l == "--" -> { if (new.isNotEmpty()) done(); old += "" }
                l.startsWith("++ ") -> new += l.substring(3)
                l == "++" -> new += ""
                l.isBlank() || l.startsWith("#") -> done()
                else -> error("adattamenti.txt, riga ${i + 1}: non capisco \"${l.take(60)}\"")
            }
        }
        done(); return out
    }

    /** Toglie una dichiarazione, con annotazioni e commento sopra, fino alla graffa che la chiude; le righe restano, vuote, per non spostare i numeri. */
    private fun without(t: String, name: String): String? {
        val l = t.lines().toMutableList(); val n = Regex.escape(name)
        val a = l.indexOfFirst { Regex("\\b(fun|class|object) (<[^>]*> )?([\\w<>?]+\\.)*(`$n`|$n(?!\\w))").containsMatchIn(it) }; if (a < 0) return null
        if ('{' !in l[a] && " = " in l[a]) l[a] = ""
        else { var deep = 0; var open = false; for (i in a until l.size) { for (c in l[i]) if (c == '{') { deep++; open = true } else if (c == '}') deep--; l[i] = ""; if (open && deep <= 0) break } }
        var up = a - 1; while (up >= 0) { val s = l[up].trim(); if (s.startsWith("@") || s.startsWith("/**") && s.endsWith("*/")) { l[up] = ""; up-- } else if (s.endsWith("*/")) { while (!l[up].trim().startsWith("/**")) { l[up] = ""; up-- }; l[up] = ""; up-- } else break }
        return l.joinToString("\n")
    }
    @TaskAction fun run() {
        val dir = from.get().asFile; val to = into.get().asFile; to.deleteRecursively(); to.mkdirs(); val ios = native.get(); val here = if (ios) "ios" else "pc"
        val yes = pick.get().filterNot { it.startsWith("-") }; val no = pick.get().filter { it.startsWith("-") }.map { it.drop(1) }; fun fits(p: String, l: List<String>) = l.any { if (it.endsWith("/")) p.startsWith(it) else p == it }
        val list = read(); val seen = HashSet<Change>(); val wrong = ArrayList<String>()
        dir.walkTopDown().filter { it.isFile && it.extension == "kt" }.forEach { f ->
            val path = f.relativeTo(dir).invariantSeparatorsPath; if (!fits(path, yes) || fits(path, no)) return@forEach
            var t = f.readText().replace("\r\n", "\n")
            for (c in list) if (c.file == path) { seen += c; if (c.only.isNotEmpty() && c.only != here) continue; val n = t.split(c.old).size - 1; if (n != c.times) wrong += "$path: trovato $n volte invece di ${c.times}: \"${c.old.take(90)}\"" else t = t.replace(c.old, c.new) }
            for ((_, name) in drops.filter { it.first == path }) t = without(t, name) ?: t.also { wrong += "$path: non trovo \"$name\"" }
            for ((_, p) in unused.filter { it.first == path }) { var n = 0; t = t.lines().joinToString("\n") { l -> if (l.startsWith("import $p")) { n++; "" } else l }; if (n == 0) wrong += "$path: nessun import di $p" }
            t = Regex("@Test fun [\\s\\S]*?(?=@Test fun |$(?![\\s\\S]))").replace(t) { m -> if (m.value.startsWith("@Test fun live") || "live()" in m.value || "assumeTrue(" in m.value.substringBefore("private fun ")) "@kotlin.test.Ignore " + m.value else m.value }
            val extra = buildList { add("ponte.*"); if (ios && "Dispatchers.IO" in t && "import kotlinx.coroutines.*" !in t) add("kotlinx.coroutines.IO") }
            var done = false; t = t.lines().joinToString("\n") { l -> if (!done && l.startsWith("package ")) { done = true; l + extra.joinToString("") { "; import $it" } } else l }
            if (!done) wrong += "$path: manca la riga package"
            to.resolve(path).apply { parentFile.mkdirs(); writeText(t) }
        }
        for (c in list) if (c !in seen && fits(c.file, yes) && !fits(c.file, no)) wrong += "${c.file}: il file non c'è più"
        if (wrong.isNotEmpty()) error("L'app Android è cambiata in punti che il progetto iPhone adatta:\n" + wrong.joinToString("\n"))
    }
}

/** I dati di costruzione che su Android scrive Gradle. La chiave delle copie è la stessa dei due telefoni: qui è di prova, quella delle versioni degli store non è pubblica. */
abstract class DatiCostruzione : DefaultTask() {
    @get:Input abstract val version: Property<String>
    @get:Input abstract val contact: Property<String>
    @get:Input abstract val room: Property<String>
    @get:org.gradle.api.tasks.Internal abstract val seal: Property<String>
    @get:Input val sealed: String get() = seal.get().hashCode().toString()
    @get:OutputDirectory abstract val into: DirectoryProperty
    @TaskAction fun run() {
        val k = seal.get().trim(); require(k.length == 64) { "La chiave delle copie non è valida" }
        into.get().asFile.apply { deleteRecursively(); mkdirs() }.resolve("BuildConfig.kt").writeText("package it.viaggio.giappone\n\ninternal object BuildConfig {\n    const val VERSION_NAME = \"${version.get()}\"\n    const val PLAY = true\n    const val DEBUG = false\n    const val CONTACT = \"${contact.get()}\"\n    const val SEAL = \"$k\"\n    const val ROOM = \"${room.get()}\"\n}\n")
    }
}
