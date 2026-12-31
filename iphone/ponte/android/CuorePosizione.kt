package androidx.core.location

import android.location.Location
import android.location.LocationManager
import android.os.CancellationSignal

object LocationManagerCompat { fun getCurrentLocation(lm: LocationManager, p: String, stop: CancellationSignal?, main: Any, back: (Location?) -> Unit) = ponte.posizioneOra(back) }
