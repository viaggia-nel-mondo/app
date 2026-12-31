package it.viaggio.giappone.net

import java.io.File
import java.io.FileOutputStream

/** Scrive tutto o niente: se il telefono si spegne a metà resta ciò che c'era prima, non un file vuoto. */
internal fun File.replace(bytes: ByteArray) {
    val tmp = File("$path.tmp"); FileOutputStream(tmp).use { it.write(bytes); it.fd.sync() }
    if (!tmp.renameTo(this)) { delete(); tmp.renameTo(this) }
}
