package androidx.compose.ui.text.font

import it.viaggio.giappone.Risorse

fun Font(resId: Int, weight: FontWeight = FontWeight.Normal, style: FontStyle = FontStyle.Normal, variationSettings: FontVariation.Settings = FontVariation.Settings(weight, style)): Font =
    androidx.compose.ui.text.platform.Font(Risorse.font(resId), ponte.asset("font/" + Risorse.font(resId))!!.readBytes(), weight, style, variationSettings)
