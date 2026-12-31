/** Le sole tre cose che il programma in Swift vede dell'app. */
package it.viaggio.ingresso

import platform.Foundation.NSURL
import platform.UIKit.UIViewController

fun avvio() = it.viaggio.giappone.avvio()
fun pagina(): UIViewController = it.viaggio.giappone.pagina()
fun aperto(url: NSURL) = it.viaggio.giappone.aperto(url)
