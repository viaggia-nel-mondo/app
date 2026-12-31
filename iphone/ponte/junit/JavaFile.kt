package java.nio.file

class Path internal constructor(private val f: java.io.File) { fun toFile() = f }
object Files { private var n = 0; fun createTempDirectory(name: String): Path = Path(java.io.File("build/tmp/$name-${ponte.System.nanoTime()}-${++n}").also { it.mkdirs() }) }