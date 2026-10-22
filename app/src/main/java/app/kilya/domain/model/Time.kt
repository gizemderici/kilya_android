package app.kilya.domain.model

import java.time.Duration
import java.time.Instant
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit

/**
 * Uygulamanın tek saat kaynağı; testlerde sahtesi verilir.
 *
 * Kural: uygulamanın içinde zaman hep [Instant] (UTC). Yerel saate çevirme
 * yalnızca ekranda yapılır (Genel mimari, kural 6).
 */
interface AppClock {
    /** Duvar saati (UTC). Dakika başlangıcı ve sunucuya giden tarihler için. */
    fun now(): Instant

    /**
     * Açılıştan beri geçen süre (nanosaniye, monotonik). Kullanıcı saati
     * değiştirse de geriye gitmez; örnekler arası süre ölçmek için (Ek C #18).
     */
    fun elapsedNanos(): Long
}

/** Duruş özetinin ait olduğu dakika: saniye ve milisaniye sıfırlanır. */
fun Instant.minuteStart(): Instant = truncatedTo(ChronoUnit.MINUTES)

private val ISO_UTC_MILLIS: DateTimeFormatter =
    DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'").withZone(ZoneOffset.UTC)

/**
 * Backend'e giden tarih metni: her zaman UTC, milisaniyeli, `Z` ile biter
 * (`2026-10-22T09:15:00.000Z`). Nanosaniyeler kesilir. İstek modellerindeki
 * tarih alanları için.
 */
fun Instant.toIsoUtc(): String = ISO_UTC_MILLIS.format(truncatedTo(ChronoUnit.MILLIS))

/**
 * Üretilen API'de **yanıt** modellerindeki tarihler `OffsetDateTime`; uygulama
 * içinde `Instant`'a çevrilir. **İstek** modellerindeki tarihler (`minuteStart`,
 * `occurredAt` …) metin; onlar için [toIsoUtc].
 */
fun OffsetDateTime.toAppInstant(): Instant = toInstant()

/**
 * Backend'in `minuteStart` kuralları (`is-recent-instant.ts`) telefonda da:
 * gönderilmeden önce elenip "süresi doldu" işaretlenebilsin (İş 8.2).
 */
object MinuteStartRules {
    /** Telefon saati biraz ileri olabilir; backend'deki tolerans. */
    val FUTURE_TOLERANCE: Duration = Duration.ofMinutes(5)

    /** Bundan eski dakikalar sunucuda reddedilir. */
    val MAX_AGE: Duration = Duration.ofDays(30)

    enum class Verdict { OK, NOT_MINUTE_ALIGNED, IN_FUTURE, TOO_OLD }

    fun check(minuteStart: Instant, now: Instant): Verdict = when {
        minuteStart != minuteStart.minuteStart() -> Verdict.NOT_MINUTE_ALIGNED
        minuteStart.isAfter(now.plus(FUTURE_TOLERANCE)) -> Verdict.IN_FUTURE
        minuteStart.isBefore(now.minus(MAX_AGE)) -> Verdict.TOO_OLD
        else -> Verdict.OK
    }
}
