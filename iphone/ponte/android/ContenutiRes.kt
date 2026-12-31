package android.content.res

import java.io.FileNotFoundException
import java.io.InputStream

object AssetManager { fun open(name: String): InputStream = ponte.asset(name) ?: throw FileNotFoundException(name) }
/** Le misure dello schermo: cambiano girando il telefono o ingrandendo i caratteri. */
data class Configuration(val screenWidthDp: Int, val screenHeightDp: Int, val fontScale: Float)
