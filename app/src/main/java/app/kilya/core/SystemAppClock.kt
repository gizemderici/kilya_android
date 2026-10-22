package app.kilya.core

import android.os.SystemClock
import app.kilya.domain.model.AppClock
import java.time.Instant
import javax.inject.Inject

/** Gerçek saat. Monotonik süre derin uykuda da ilerleyen `elapsedRealtimeNanos`. */
class SystemAppClock @Inject constructor() : AppClock {
    override fun now(): Instant = Instant.now()

    override fun elapsedNanos(): Long = SystemClock.elapsedRealtimeNanos()
}
