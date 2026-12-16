package app.kilya.data.repository.fake

import app.kilya.domain.model.ClearableProfileField
import app.kilya.domain.fuzzy.ThetaMax
import app.kilya.domain.model.AppError
import app.kilya.domain.model.AppResult
import app.kilya.domain.model.AuthUser
import app.kilya.domain.model.BatchResult
import app.kilya.domain.model.CONSENT_VERSION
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
import app.kilya.domain.model.StreamMode
import app.kilya.domain.model.TodayStats
import app.kilya.domain.model.User
import app.kilya.domain.model.VibrationMode
import app.kilya.domain.model.WeeklyStat
import app.kilya.domain.repository.AuthRepository
import app.kilya.domain.repository.DeviceRepository
import app.kilya.domain.repository.EventsRepository
import app.kilya.domain.repository.PostureRepository
import app.kilya.domain.repository.StatsRepository
import app.kilya.domain.repository.UserRepository
import java.time.Instant
import java.time.LocalDate
import java.util.UUID

/*
 * Bellekte çalışan sahte depolar: ViewModel ve arayüz testleri backend'siz
 * çalışsın diye. Backend'in önemli kurallarını taklit ederler (ör. aynı e-posta
 * 409, aynı dakika kopya sayılır). Bir sonraki çağrıyı hataya düşürmek için
 * `failNext` ayarlanır.
 */

/** Ortak: `failNext` doluysa bir kez o hatayı döner. */
abstract class FakeRepository {
    var failNext: AppError? = null
    val calls = mutableListOf<String>()

    protected fun <T> respond(name: String, block: () -> AppResult<T>): AppResult<T> {
        calls += name
        failNext?.let { failNext = null; return AppResult.Err(it) }
        return block()
    }

    protected fun <T> ok(value: T): AppResult<T> = AppResult.Ok(value)
}

class FakeAuthRepository : FakeRepository(), AuthRepository {
    private val passwords = mutableMapOf<String, String>()
    var currentUser: AuthUser? = null
        private set

    override val hasSession: Boolean get() = currentUser != null

    fun givenRegistered(email: String, password: String) {
        passwords[email] = password
    }

    override suspend fun register(email: String, password: String) = respond("register") {
        if (email in passwords) return@respond AppResult.Err(AppError.Conflict)
        passwords[email] = password
        signIn(AuthUser(UUID.randomUUID().toString(), email, isAnonymous = false))
    }

    override suspend fun login(email: String, password: String) = respond("login") {
        if (passwords[email] != password) AppResult.Err(AppError.Unauthorized)
        else signIn(AuthUser("u-$email", email, isAnonymous = false))
    }

    override suspend fun loginWithGoogle(idToken: String) = respond("loginWithGoogle") {
        signIn(AuthUser("u-google", "google@example.com", isAnonymous = false))
    }

    override suspend fun continueAnonymously() = respond("continueAnonymously") {
        signIn(AuthUser(UUID.randomUUID().toString(), null, isAnonymous = true))
    }

    override suspend fun upgradeWithPassword(email: String, password: String) = respond("upgradeWithPassword") {
        val user = currentUser ?: return@respond AppResult.Err(AppError.Unauthorized)
        if (email in passwords) return@respond AppResult.Err(AppError.Conflict)
        passwords[email] = password
        signIn(user.copy(email = email, isAnonymous = false))
    }

    override suspend fun upgradeWithGoogle(idToken: String) = respond("upgradeWithGoogle") {
        val user = currentUser ?: return@respond AppResult.Err(AppError.Unauthorized)
        signIn(user.copy(email = "google@example.com", isAnonymous = false))
    }

    override suspend fun logout() = respond("logout") { currentUser = null; ok(Unit) }

    override suspend fun requestPasswordReset(email: String) = respond("requestPasswordReset") { ok(Unit) }

    override suspend fun resetPassword(email: String, code: String, newPassword: String) = respond("resetPassword") {
        if (code != "123456") return@respond AppResult.Err(AppError.Validation(listOf("Kod geçersiz ya da süresi dolmuş")))
        passwords[email] = newPassword
        currentUser = null
        ok(Unit)
    }

    private fun signIn(user: AuthUser): AppResult<AuthUser> {
        currentUser = user
        return ok(user)
    }
}

class FakeUserRepository : FakeRepository(), UserRepository {
    var user = User(
        id = "u-1", email = "ayse@example.com", isAnonymous = false, displayName = null,
        birthYear = null, heightCm = null, weightKg = null, timezone = "Europe/Istanbul",
        hasPassword = true, hasGoogle = false,
    )
    var goals: List<Goal> = emptyList()
    val consents = mutableMapOf<ConsentType, Consent>()
    var deleted = false
        private set

    override suspend fun getProfile() = respond("getProfile") { ok(user) }

    override suspend fun updateProfile(update: ProfileUpdate) = respond("updateProfile") {
        // Backend gibi: null alan değişmez, açıkça temizlenen silinir
        val c = update.clear
        user = user.copy(
            displayName = if (ClearableProfileField.DISPLAY_NAME in c) null else update.displayName ?: user.displayName,
            birthYear = if (ClearableProfileField.BIRTH_YEAR in c) null else update.birthYear ?: user.birthYear,
            heightCm = if (ClearableProfileField.HEIGHT in c) null else update.heightCm ?: user.heightCm,
            weightKg = if (ClearableProfileField.WEIGHT in c) null else update.weightKg ?: user.weightKg,
            timezone = update.timezone ?: user.timezone,
            gender = update.gender ?: user.gender,
        )
        ok(user)
    }

    override suspend fun getGoals() = respond("getGoals") { ok(goals) }

    override suspend fun setGoals(goals: List<Goal>) = respond("setGoals") {
        this.goals = goals
        ok(goals)
    }

    var thetaMax = ThetaMax()

    override suspend fun getThetaMax() = respond("getThetaMax") { ok(thetaMax) }

    override suspend fun setThetaMax(value: ThetaMax) = respond("setThetaMax") {
        thetaMax = value
        ok(value)
    }

    override suspend fun getConsents() = respond("getConsents") { ok(consents.values.toList()) }

    override suspend fun grantConsent(type: ConsentType) = respond("grantConsent") {
        Consent(type, CONSENT_VERSION, isActive = true).also { consents[type] = it }.let(::ok)
    }

    override suspend fun revokeConsent(type: ConsentType) = respond("revokeConsent") {
        consents[type]?.let { consents[type] = it.copy(isActive = false) }
        ok(Unit)
    }

    override suspend fun changePassword(currentPassword: String, newPassword: String) =
        respond("changePassword") { ok(Unit) }

    override suspend fun deleteAccount() = respond("deleteAccount") { deleted = true; ok(Unit) }

    override suspend fun exportData() = respond("exportData") { ok("""{"format":"kilya-export-v1"}""") }
}

class FakeDeviceRepository : FakeRepository(), DeviceRepository {
    val devices = mutableMapOf<String, Device>()
    /** Başka hesaba bağlı donanım kimlikleri (pair → 409). */
    val ownedByOthers = mutableSetOf<String>()
    private val settings = mutableMapOf<String, DeviceSettings>()
    private val calibrations = mutableMapOf<String, Calibration>()

    override suspend fun list() = respond("list") { ok(devices.values.toList()) }

    override suspend fun pair(hardwareId: String, name: String?, firmwareVersion: String?, protocolVersion: Int?) =
        respond("pair") {
            if (hardwareId in ownedByOthers) return@respond AppResult.Err(AppError.Conflict)
            val existing = devices.values.firstOrNull { it.hardwareId == hardwareId }
            val device = Device(
                id = existing?.id ?: UUID.randomUUID().toString(),
                hardwareId = hardwareId,
                name = name ?: existing?.name ?: "Kilya",
                firmwareVersion = firmwareVersion,
                protocolVersion = protocolVersion,
                lastSeenAt = null,
            )
            devices[device.id] = device
            ok(device)
        }

    override suspend fun get(deviceId: String) = respond("get") { found(devices[deviceId]) }

    override suspend fun rename(deviceId: String, name: String) = respond("rename") {
        found(devices[deviceId]?.copy(name = name)?.also { devices[deviceId] = it })
    }

    override suspend fun unpair(deviceId: String) = respond("unpair") {
        if (devices.remove(deviceId) == null) AppResult.Err(AppError.NotFound) else ok(Unit)
    }

    override suspend fun getSettings(deviceId: String) = respond("getSettings") {
        if (deviceId !in devices) AppResult.Err(AppError.NotFound) else ok(settings[deviceId] ?: DEFAULT_SETTINGS)
    }

    override suspend fun putSettings(deviceId: String, settings: DeviceSettings) = respond("putSettings") {
        if (deviceId !in devices) return@respond AppResult.Err(AppError.NotFound)
        this.settings[deviceId] = settings
        ok(settings)
    }

    override suspend fun saveCalibration(deviceId: String, calibration: NewCalibration) = respond("saveCalibration") {
        if (deviceId !in devices) return@respond AppResult.Err(AppError.NotFound)
        Calibration(UUID.randomUUID().toString(), calibration, isActive = true, createdAt = Instant.EPOCH)
            .also { calibrations[deviceId] = it }
            .let(::ok)
    }

    override suspend fun getActiveCalibration(deviceId: String) = respond("getActiveCalibration") {
        found(calibrations[deviceId])
    }

    override suspend fun clearActiveCalibration(deviceId: String) = respond("clearActiveCalibration") {
        if (deviceId !in devices) return@respond AppResult.Err(AppError.NotFound)
        calibrations.remove(deviceId)
        AppResult.Ok(Unit)
    }

    private fun <T> found(value: T?): AppResult<T> = value?.let(::ok) ?: AppResult.Err(AppError.NotFound)

    companion object {
        /** Backend'in yeni cihaz için varsayılanları (prisma/schema.prisma). */
        val DEFAULT_SETTINGS = DeviceSettings(
            streamPeriodMs = 400,
            streamMode = StreamMode.ORIENT,
            angleThresholdDeg = 20.0,
            holdSeconds = 5,
            vibrationMode = VibrationMode.SOFT,
        )
    }
}

class FakePostureRepository : FakeRepository(), PostureRepository {
    /** (cihaz, dakika) → dakika; backend gibi aynı dakika ikinci kez eklenmez. */
    val stored = linkedMapOf<Pair<String, Instant>, PostureMinute>()

    override suspend fun uploadBatch(deviceId: String, minutes: List<PostureMinute>) = respond("uploadBatch") {
        var inserted = 0
        minutes.forEach { if (stored.putIfAbsent(deviceId to it.minuteStart, it) == null) inserted++ }
        ok(BatchResult(received = minutes.size, inserted = inserted, duplicates = minutes.size - inserted))
    }

    override suspend fun getMinutes(from: Instant, to: Instant, deviceId: String?) = respond("getMinutes") {
        ok(
            stored.filter { (key, _) ->
                key.second >= from && key.second < to && (deviceId == null || key.first == deviceId)
            }.map { (key, minute) -> StoredPostureMinute(key.first, minute) },
        )
    }
}

class FakeStatsRepository : FakeRepository(), StatsRepository {
    var todayStats = TodayStats(
        date = LocalDate.of(2026, 10, 22), score = null, wearMinutes = 0, goodRatio = null,
        vibrationCount = 0, goalProgress = null, regionLoads = emptyMap(),
    )
    var dailyStats: List<DailyStat> = emptyList()
    var weeklyStats: List<WeeklyStat> = emptyList()
    var recommendations: List<Recommendation> = emptyList()

    override suspend fun today() = respond("today") { ok(todayStats) }

    override suspend fun daily(from: LocalDate, to: LocalDate) = respond("daily") {
        ok(dailyStats.filter { it.date in from..to })
    }

    override suspend fun weekly(weeks: Int) = respond("weekly") { ok(weeklyStats.takeLast(weeks)) }

    override suspend fun recommendationsToday() = respond("recommendationsToday") { ok(recommendations.take(3)) }
}

class FakeEventsRepository : FakeRepository(), EventsRepository {
    val events = linkedMapOf<String, FallEvent>()

    override suspend fun reportFall(clientEventId: String, deviceId: String, occurredAt: Instant, confidence: Double) =
        respond("reportFall") {
            // Aynı clientEventId tekrar gelirse kopya oluşmaz
            val existing = events.values.firstOrNull { it.clientEventId == clientEventId }
            ok(
                existing ?: FallEvent(UUID.randomUUID().toString(), clientEventId, deviceId, occurredAt, confidence, FallStatus.PENDING)
                    .also { events[it.id] = it },
            )
        }

    override suspend fun listFalls(from: Instant?, to: Instant?) = respond("listFalls") {
        ok(events.values.filter { (from == null || it.occurredAt >= from) && (to == null || it.occurredAt < to) })
    }

    override suspend fun updateFall(eventId: String, status: FallStatus) = respond("updateFall") {
        val event = events[eventId] ?: return@respond AppResult.Err(AppError.NotFound)
        if (status == FallStatus.PENDING) return@respond AppResult.Err(AppError.Validation(emptyList()))
        ok(event.copy(status = status).also { events[eventId] = it })
    }
}
