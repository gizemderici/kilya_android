package app.kilya.domain.alert

import app.kilya.domain.model.VibrationMode
import app.kilya.domain.posture.PostureState
import java.time.Duration
import java.time.Instant
import java.time.LocalTime

/** Uyarı verilmeyen saat aralığı; gece yarısını geçebilir (22:00–07:00). */
data class QuietHours(val start: LocalTime, val end: LocalTime) {
    fun contains(time: LocalTime): Boolean =
        if (start <= end) time >= start && time < end else time >= start || time < end

    companion object {
        val NIGHT = QuietHours(LocalTime.of(22, 0), LocalTime.of(7, 0))
    }
}

/** Uyarı ayarları: süre ve mod sunucudaki cihaz ayarından. */
data class AlertSettings(
    val holdSeconds: Int,
    val mode: VibrationMode,
    val cooldown: Duration = DEFAULT_COOLDOWN,
) {
    companion object {
        /** Aynı uyarı peş peşe gelmesin: iki uyarı arası en az bu kadar. */
        val DEFAULT_COOLDOWN: Duration = Duration.ofSeconds(60)
    }
}

/**
 * Ne zaman uyarılacağı (İş 11.1). Saf Kotlin; zamanı çağıran verir.
 *
 * - Kötü duruş **kesintisiz** [AlertSettings.holdSeconds] saniye sürerse uyarır.
 * - Bir kötü duruş dönemi için **bir kez**: iyi duruşa dönülünce yeniden kurulur.
 * - Sayılmayan örnek (hareket, kalibrasyonsuz) kesinti sayılır, süre sıfırlanır:
 *   yürürken titreşim gelmesin.
 * - İki uyarı arasında en az [AlertSettings.cooldown]; mod `OFF` ya da sessiz saatte
 *   uyarı yok (süre yine işler, sessiz saat bitince ilk kötü dönemde uyarır).
 */
class AlertRule(private val settings: AlertSettings) {
    private var badSeconds = 0.0
    private var armed = true
    private var lastAlert: Instant? = null

    /** `true`: şimdi uyar. [quiet]: sessiz saat (telefon tercihi, değişebilir). */
    fun onSample(state: PostureState, seconds: Double, now: Instant, quiet: Boolean = false): Boolean {
        when (state) {
            PostureState.GOOD, PostureState.IGNORED -> {
                badSeconds = 0.0
                if (state == PostureState.GOOD) armed = true
                return false
            }
            PostureState.BAD -> badSeconds += seconds
        }
        if (!armed || badSeconds < settings.holdSeconds) return false
        if (settings.mode == VibrationMode.OFF) return false
        if (quiet) return false
        val last = lastAlert
        if (last != null && Duration.between(last, now) < settings.cooldown) return false
        armed = false
        lastAlert = now
        return true
    }

    /** Bağlantı koptu ya da izleme yeniden başladı. */
    fun reset() {
        badSeconds = 0.0
        armed = true
    }
}
