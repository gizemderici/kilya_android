package app.kilya.data.sync

import app.kilya.data.local.PostureStore
import app.kilya.data.local.SyncState
import app.kilya.domain.model.AppClock
import app.kilya.domain.model.AppError
import app.kilya.domain.model.AppResult
import app.kilya.domain.model.MinuteStartRules
import app.kilya.domain.model.PostureMinute
import app.kilya.domain.repository.PostureRepository
import java.time.Duration
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import timber.log.Timber

/** Sunucuda olmayan (404) cihaz: yerel kaydı temizlenir, yeniden eşleştirme istenir. */
fun interface MissingDeviceHandler {
    suspend fun onMissing(deviceId: String)
}

/** Bir senkron turunun sonucu; [SyncWorker] bunu WorkManager sonucuna çevirir. */
sealed interface SyncOutcome {
    data class Done(val sent: Int, val quarantined: Int, val expired: Int) : SyncOutcome

    /** Geçici hata (429, 5xx, ağ); sonra yeniden denenir. */
    data class Retry(val retryAfterSeconds: Long?) : SyncOutcome

    /** 403: KVKK onayı yok; onay verilene kadar gönderim durur. */
    data object ConsentRequired : SyncOutcome

    /** 401 ve yenileme de başarısız: oturum bitti. */
    data object SessionExpired : SyncOutcome
}

/**
 * Bekleyen dakikaları sunucuya gönderir (İş 8.2, 8.3). Kurallar:
 *
 * - Cihaz başına ayrı paket, en fazla [BATCH_SIZE] dakika, en eskiden yeniye.
 * - 30 günden eski dakikalar gönderilmez, "süresi doldu" olur; 5 dakikadan
 *   ileri olanlar (telefon saati ileri) şimdilik beklemede kalır.
 * - 2xx: paketin tamamı gönderildi (kopyalar sorun değil). 400: paket ikiye
 *   bölünür, tek başına da reddedilen satır karantinaya alınır. 413: ikiye
 *   bölünür. 404: o cihaz atlanır ([onDeviceMissing]). 401/403: tur durur.
 *   429/5xx/ağ: tur durur, sonra yeniden denenir. Yanıtı kaybolan paketi tekrar
 *   göndermek güvenli: sunucu kopyaları atlar.
 * - Gönderilmiş ve vazgeçilmiş satırlar [KEEP_FINISHED] sonra silinir (İş 8.5).
 */
@Singleton
class PostureSync @Inject constructor(
    private val store: PostureStore,
    private val posture: PostureRepository,
    private val clock: AppClock,
    private val missingDevices: MissingDeviceHandler,
) {
    private class Stop(val outcome: SyncOutcome) : Exception()

    private var sent = 0
    private var quarantined = 0

    private val running = Mutex()

    /** Periyodik ve tek seferlik iş aynı anda tetiklenirse sırayla çalışır; aynı paket iki kez gitmez. */
    suspend fun run(): SyncOutcome = running.withLock { runOnce() }

    private suspend fun runOnce(): SyncOutcome {
        val now = clock.now()
        sent = 0
        quarantined = 0
        val expired = store.expireOlderThan(now.minus(MinuteStartRules.MAX_AGE).plus(SAFETY_MARGIN))
        try {
            for (deviceId in store.pendingCounts().keys.sorted()) {
                syncDevice(deviceId)
            }
        } catch (stop: Stop) {
            return stop.outcome
        }
        store.deleteFinishedBefore(now.minus(KEEP_FINISHED))
        return SyncOutcome.Done(sent, quarantined, expired)
    }

    private suspend fun syncDevice(deviceId: String) {
        while (true) {
            val now = clock.now()
            val batch = store.pending(
                deviceId,
                notBefore = now.minus(MinuteStartRules.MAX_AGE).plus(SAFETY_MARGIN),
                notAfter = now.plus(MinuteStartRules.FUTURE_TOLERANCE),
                limit = BATCH_SIZE,
            )
            if (batch.isEmpty()) return
            if (!send(deviceId, batch)) return
        }
    }

    /** `false`: bu cihaz için devam edilmez (404). */
    private suspend fun send(deviceId: String, batch: List<PostureMinute>): Boolean {
        when (val result = posture.uploadBatch(deviceId, batch)) {
            is AppResult.Ok -> {
                store.mark(deviceId, batch.map { it.minuteStart }, SyncState.SYNCED, clock.now())
                sent += batch.size
                return true
            }
            is AppResult.Err -> when (val error = result.error) {
                is AppError.Validation, AppError.TooLarge -> {
                    if (batch.size == 1) {
                        Timber.w("Dakika karantinaya alındı: %s %s", batch[0].minuteStart, error)
                        store.mark(deviceId, listOf(batch[0].minuteStart), SyncState.QUARANTINED, clock.now())
                        quarantined++
                        return true
                    }
                    val half = batch.size / 2
                    return send(deviceId, batch.subList(0, half)) && send(deviceId, batch.subList(half, batch.size))
                }
                AppError.NotFound -> {
                    missingDevices.onMissing(deviceId)
                    return false
                }
                AppError.ConsentRequired -> throw Stop(SyncOutcome.ConsentRequired)
                AppError.Unauthorized -> throw Stop(SyncOutcome.SessionExpired)
                is AppError.RateLimited -> throw Stop(SyncOutcome.Retry(error.retryAfterSeconds))
                else -> throw Stop(SyncOutcome.Retry(null))
            }
        }
    }

    companion object {
        const val BATCH_SIZE = 500

        /** Sunucuya varana kadar 30 gün sınırını aşmasın diye pay. */
        val SAFETY_MARGIN: Duration = Duration.ofMinutes(10)

        val KEEP_FINISHED: Duration = Duration.ofDays(7)
    }
}
