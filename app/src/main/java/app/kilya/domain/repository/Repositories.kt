package app.kilya.domain.repository

import app.kilya.domain.fuzzy.ThetaMax
import app.kilya.domain.model.AppResult
import app.kilya.domain.model.AuthUser
import app.kilya.domain.model.BatchResult
import app.kilya.domain.model.Calibration
import app.kilya.domain.model.Consent
import app.kilya.domain.model.ConsentType
import app.kilya.domain.model.DailyStat
import app.kilya.domain.model.Device
import app.kilya.domain.model.DeviceSettings
import app.kilya.domain.model.FallEvent
import app.kilya.domain.model.FallStatus
import app.kilya.domain.model.Goal
import app.kilya.domain.model.NewCalibration
import app.kilya.domain.model.PostureMinute
import app.kilya.domain.model.ProfileUpdate
import app.kilya.domain.model.Recommendation
import app.kilya.domain.model.StoredPostureMinute
import app.kilya.domain.model.TodayStats
import app.kilya.domain.model.User
import app.kilya.domain.model.WeeklyStat
import java.time.Instant
import java.time.LocalDate

/*
 * Ekranların (ViewModel) backend'e açılan kapısı. Hepsi AppResult döner, istisna
 * fırlatmaz. Uygulamaları data/repository altında; testler için sahteleri var.
 * Okumalar ve tekrarı güvenli yazmalar (toplu duruş, düşme olayı) 429/5xx/ağ
 * hatasında üstel beklemeyle tekrarlanır (İş 2.5); diğer yazmalar tekrarlanmaz.
 */

interface AuthRepository {
    /** Kayıtlı bir refresh token var mı (oturumun sunucuda hâlâ geçerli olduğunu garanti etmez). */
    val hasSession: Boolean

    suspend fun register(email: String, password: String): AppResult<AuthUser>
    suspend fun login(email: String, password: String): AppResult<AuthUser>
    suspend fun loginWithGoogle(idToken: String): AppResult<AuthUser>
    suspend fun continueAnonymously(): AppResult<AuthUser>

    /** Anonim hesabı kalıcı yapar; aynı kullanıcı kaydı, veriler korunur (İş 3.7). */
    suspend fun upgradeWithPassword(email: String, password: String): AppResult<AuthUser>
    suspend fun upgradeWithGoogle(idToken: String): AppResult<AuthUser>

    /** Sunucuya çıkış bildirir; sonuç ne olursa olsun yerel token'lar silinir. */
    suspend fun logout(): AppResult<Unit>

    /** Kullanıcı olsun olmasın sunucu 204 döner; ekran da hep aynı mesajı göstermeli. */
    suspend fun requestPasswordReset(email: String): AppResult<Unit>

    /** Başarıda sunucu tüm oturumları kapatır; yerel token'lar da silinir. */
    suspend fun resetPassword(email: String, code: String, newPassword: String): AppResult<Unit>
}

interface UserRepository {
    suspend fun getProfile(): AppResult<User>
    suspend fun updateProfile(update: ProfileUpdate): AppResult<User>
    suspend fun getGoals(): AppResult<List<Goal>>

    /** Listenin tamamını değiştirir. */
    suspend fun setGoals(goals: List<Goal>): AppResult<List<Goal>>

    /** Kişiye özel en büyük eğilme açıları (fuzzy model, Ek C #40); ölçülmediyse alanlar boş. */
    suspend fun getThetaMax(): AppResult<ThetaMax>

    /** Dört yön birlikte yazılır (1–90°); [value] tam olmalı. */
    suspend fun setThetaMax(value: ThetaMax): AppResult<ThetaMax>
    suspend fun getConsents(): AppResult<List<Consent>>
    suspend fun grantConsent(type: ConsentType): AppResult<Consent>
    suspend fun revokeConsent(type: ConsentType): AppResult<Unit>

    /** Diğer oturumlar kapanır; dönen yeni token çifti kaydedilir. */
    suspend fun changePassword(currentPassword: String, newPassword: String): AppResult<Unit>

    /** Başarıda yerel token'lar silinir. */
    suspend fun deleteAccount(): AppResult<Unit>

    /** KVKK veri taşınabilirliği: tüm verinin JSON metni (dosyaya kaydetmek için). */
    suspend fun exportData(): AppResult<String>
}

interface DeviceRepository {
    suspend fun list(): AppResult<List<Device>>

    /**
     * Cihazı hesaba bağlar. Cihaz başka hesaptaysa [app.kilya.domain.model.AppError.Conflict];
     * zaten bu kullanıcınınsa bilgileri güncellenir.
     */
    suspend fun pair(hardwareId: String, name: String?, firmwareVersion: String?, protocolVersion: Int?): AppResult<Device>
    suspend fun get(deviceId: String): AppResult<Device>
    suspend fun rename(deviceId: String, name: String): AppResult<Device>

    /** Duruş geçmişi sunucuda korunur. */
    suspend fun unpair(deviceId: String): AppResult<Unit>
    suspend fun getSettings(deviceId: String): AppResult<DeviceSettings>
    suspend fun putSettings(deviceId: String, settings: DeviceSettings): AppResult<DeviceSettings>
    suspend fun saveCalibration(deviceId: String, calibration: NewCalibration): AppResult<Calibration>

    /**
     * Aktif kalibrasyon. Yoksa [app.kilya.domain.model.AppError.NotFound]; dikkat:
     * cihaz bulunamadığında da aynı hata döner, sunucu ikisini ayırmıyor.
     */
    suspend fun getActiveCalibration(deviceId: String): AppResult<Calibration>

    /** Cihazda kalibrasyon sıfırlanınca sunucudaki aktif kaydı kapatır; geçmiş kalır. */
    suspend fun clearActiveCalibration(deviceId: String): AppResult<Unit>
}

interface PostureRepository {
    /** Tek cihaza ait en fazla 500 dakika; aynı dakika tekrar gönderilebilir. */
    suspend fun uploadBatch(deviceId: String, minutes: List<PostureMinute>): AppResult<BatchResult>

    /** En fazla 24 saatlik aralık. */
    suspend fun getMinutes(from: Instant, to: Instant, deviceId: String? = null): AppResult<List<StoredPostureMinute>>
}

interface StatsRepository {
    suspend fun today(): AppResult<TodayStats>

    /** En fazla 366 gün; tarihler kullanıcının saat dilimine göre. */
    suspend fun daily(from: LocalDate, to: LocalDate): AppResult<List<DailyStat>>
    suspend fun weekly(weeks: Int = 8): AppResult<List<WeeklyStat>>

    /** En fazla 3 öneri; genel bilgi, tıbbi tavsiye değil (İş 9.3). */
    suspend fun recommendationsToday(): AppResult<List<Recommendation>>
}

interface EventsRepository {
    /** [clientEventId] telefonda üretilen UUID; tekrar gönderim güvenli. */
    suspend fun reportFall(clientEventId: String, deviceId: String, occurredAt: Instant, confidence: Double): AppResult<FallEvent>
    suspend fun listFalls(from: Instant? = null, to: Instant? = null): AppResult<List<FallEvent>>

    /** [eventId] sunucunun verdiği kimlik ([FallEvent.id]), istemcininki değil. */
    suspend fun updateFall(eventId: String, status: FallStatus): AppResult<FallEvent>
}
