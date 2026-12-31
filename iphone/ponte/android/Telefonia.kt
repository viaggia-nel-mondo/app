package android.telephony

/** iPhone non dice più di che paese è la SIM: vale il paese scelto nelle impostazioni del telefono. */
class TelephonyManager private constructor() { val simCountryIso: String? get() = null; internal companion object { val one = TelephonyManager() } }
