package ponte

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import it.viaggio.giappone.core.Cloud
import it.viaggio.giappone.core.SyncException
import it.viaggio.giappone.net.Barcodes

/** Sull'iPhone qui c'è il pulsante disegnato da Apple. */
@Composable internal fun PulsanteWallet(m: Modifier, tap: () -> Unit) = Row(m.height(50.dp).clip(RoundedCornerShape(10.dp)).background(Color.Black).clickable(onClick = tap).padding(horizontal = 22.dp), verticalAlignment = Alignment.CenterVertically) { Text("Aggiungi a Wallet", color = Color.White, fontWeight = FontWeight.Medium) }
@Composable internal fun Fotocamera(m: Modifier, found: (Barcodes.Code) -> Unit) = Box(m, Alignment.Center) { Text("(fotocamera)", color = Color.Gray) }

/** Un iCloud finto, tenuto in memoria. */
internal object NuvolaFinta : Cloud {
    class F(val name: String, val b: ByteArray, val at: Long); val all = LinkedHashMap<String, F>(); var on = true; private var n = 0
    override fun list() = all.map { Cloud.Item(it.key, it.value.name, it.value.at) }
    override fun read(id: String) = all.getValue(id).b
    override fun create(name: String, bytes: ByteArray) { all["f${n++}"] = F(name, bytes, System.currentTimeMillis()) }
    override fun update(id: String, bytes: ByteArray) { all[id] = F(all.getValue(id).name, bytes, System.currentTimeMillis()) }
    override fun delete(id: String) { all.remove(id) }
}
internal val nuvola: Cloud = NuvolaFinta
internal suspend fun chiSono(first: Boolean): String = if (NuvolaFinta.on) "prova" else throw SyncException("Su questo iPhone iCloud non è attivo. Accendilo in Impostazioni, toccando il tuo nome in alto.")
internal fun appunti(): String? = Finto.clip
