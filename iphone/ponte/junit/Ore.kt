@file:OptIn(ExperimentalForeignApi::class)
package ponte

import java.io.File
import kotlinx.cinterop.*
import platform.posix.utimbuf
import platform.posix.utime

fun File.setLastModified(ms: Long): Boolean = memScoped { val t = alloc<utimbuf>(); t.actime = ms / 1000; t.modtime = ms / 1000; utime(path, t.ptr) == 0 }
