package android.location

import ponte.*

class Location internal constructor(val latitude: Double, val longitude: Double, val accuracy: Float, val time: Long, val elapsedRealtimeNanos: Long, private val pace: Float?) {
    fun hasAccuracy() = accuracy > 0f
    fun hasSpeed() = pace != null
    val speed: Float get() = pace ?: 0f
}
class LocationManager private constructor() {
    fun getProviders(on: Boolean): List<String> = listOf("fused")
    fun getLastKnownLocation(p: String): Location? = ultimaPosizione()
    companion object { const val GPS_PROVIDER = "gps"; const val NETWORK_PROVIDER = "network"; internal val one = LocationManager() }
}
