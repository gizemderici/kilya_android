package app.kilya.data.repository

import app.kilya.api.ApiJson
import app.kilya.data.remote.ProfileClearApi
import app.kilya.api.endpoint.AuthApi
import app.kilya.api.endpoint.DevicesApi
import app.kilya.api.endpoint.EventsApi
import app.kilya.api.endpoint.MeApi
import app.kilya.api.endpoint.PostureApi
import app.kilya.api.endpoint.RecommendationsApi
import app.kilya.api.endpoint.StatsApi
import app.kilya.api.model.AuthResponseDto
import app.kilya.api.model.ChangePasswordDto
import app.kilya.api.model.CreateCalibrationDto
import app.kilya.api.model.CreateFallEventDto
import app.kilya.api.model.ForgotPasswordDto
import app.kilya.api.model.GoogleLoginDto
import app.kilya.api.model.GrantConsentDto
import app.kilya.api.model.LoginDto
import app.kilya.api.model.LogoutDto
import app.kilya.api.model.PairDeviceDto
import app.kilya.api.model.PostureBatchDto
import app.kilya.api.model.PutGoalsDto
import app.kilya.api.model.PutThetaMaxDto
import app.kilya.api.model.RegisterDto
import app.kilya.api.model.ResetPasswordDto
import app.kilya.api.model.UpdateDeviceDto
import app.kilya.api.model.UpdateFallEventDto
import app.kilya.api.model.UpgradeDto
import app.kilya.api.model.UserExportDto
import app.kilya.core.di.ApiUserAgent
import app.kilya.data.remote.apiCall
import app.kilya.data.remote.apiCallNoContent
import app.kilya.data.remote.auth.TokenPair
import app.kilya.data.remote.auth.TokenStore
import app.kilya.domain.model.AppError
import app.kilya.domain.fuzzy.ThetaMax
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
import app.kilya.domain.model.RetryPolicy
import app.kilya.domain.model.StoredPostureMinute
import app.kilya.domain.model.TodayStats
import app.kilya.domain.model.User
import app.kilya.domain.model.WeeklyStat
import app.kilya.domain.model.map
import app.kilya.domain.model.retryWithBackoff
import app.kilya.domain.model.toIsoUtc
import app.kilya.domain.repository.AuthRepository
import app.kilya.domain.repository.DeviceRepository
import app.kilya.domain.repository.EventsRepository
import app.kilya.domain.repository.PostureRepository
import app.kilya.domain.repository.StatsRepository
import app.kilya.domain.repository.UserRepository
import java.time.Instant
import java.time.LocalDate
import java.util.UUID
import javax.inject.Inject
import retrofit2.Response

/** Tekrarı güvenli çağrılar için: 429/5xx/ağ hatasında üstel bekleme (İş 2.5). */
private suspend fun <T : Any> RetryPolicy.call(block: suspend () -> Response<T>): AppResult<T> =
    retryWithBackoff(this) { apiCall(block) }

class ApiAuthRepository @Inject constructor(
    private val authApi: AuthApi,
    private val tokenStore: TokenStore,
    @param:ApiUserAgent private val userAgent: String,
) : AuthRepository {

    override val hasSession: Boolean get() = tokenStore.refreshToken != null

    override suspend fun register(email: String, password: String) =
        signIn { authApi.register(userAgent, RegisterDto(email, password)) }

    override suspend fun login(email: String, password: String) =
        signIn { authApi.login(userAgent, LoginDto(email, password)) }

    override suspend fun loginWithGoogle(idToken: String) =
        signIn { authApi.google(userAgent, GoogleLoginDto(idToken)) }

    override suspend fun continueAnonymously() = signIn { authApi.anonymous(userAgent) }

    override suspend fun upgradeWithPassword(email: String, password: String) =
        signIn { authApi.upgrade(userAgent, UpgradeDto(email = email, password = password)) }

    override suspend fun upgradeWithGoogle(idToken: String) =
        signIn { authApi.upgrade(userAgent, UpgradeDto(idToken = idToken)) }

    override suspend fun logout(): AppResult<Unit> {
        val result = revokeOnServer()
        tokenStore.clear()
        return result
    }

    /**
     * Sunucu gövdedeki refresh token'ı siliyor. Çıkış isteği 401 alıp yol üstünde
     * token yenilenirse (ör. uygulama yeni açıldı, access token yok) istek eski
     * token'la tekrarlanır ve yenisi sunucuda açık kalır; bu yüzden token
     * değiştiyse çıkış güncel token'la bir kez daha gönderilir.
     */
    private suspend fun revokeOnServer(): AppResult<Unit> {
        repeat(MAX_LOGOUT_ROUNDS) {
            val sent = tokenStore.refreshToken ?: return AppResult.Ok(Unit)
            val result = apiCallNoContent { authApi.logout(LogoutDto(sent)) }
            if (result is AppResult.Err || tokenStore.refreshToken == sent) return result
        }
        return AppResult.Ok(Unit)
    }

    override suspend fun requestPasswordReset(email: String) =
        apiCallNoContent { authApi.forgotPassword(ForgotPasswordDto(email)) }

    override suspend fun resetPassword(email: String, code: String, newPassword: String): AppResult<Unit> {
        val result = apiCallNoContent { authApi.resetPassword(ResetPasswordDto(email, code, newPassword)) }
        // Sunucu tüm oturumları kapattı; bu cihazdaki token da artık geçersiz
        if (result is AppResult.Ok) tokenStore.clear()
        return result
    }

    private suspend fun signIn(block: suspend () -> Response<AuthResponseDto>): AppResult<AuthUser> =
        when (val result = apiCall(block)) {
            is AppResult.Err -> result
            is AppResult.Ok -> {
                tokenStore.save(TokenPair(result.value.accessToken, result.value.refreshToken))
                AppResult.Ok(result.value.user.toDomain())
            }
        }

    private companion object {
        const val MAX_LOGOUT_ROUNDS = 3
    }
}

class ApiUserRepository @Inject constructor(
    private val meApi: MeApi,
    private val profileClear: ProfileClearApi,
    private val tokenStore: TokenStore,
    private val retry: RetryPolicy,
    @param:ApiUserAgent private val userAgent: String,
) : UserRepository {

    override suspend fun getProfile() = retry.call { meApi.getProfile() }.map { it.toDomain() }

    override suspend fun updateProfile(update: ProfileUpdate) =
        apiCall {
            if (update.clear.isEmpty()) meApi.updateProfile(update.toDto()) else profileClear.updateProfile(update.toClearingBody())
        }.map { it.toDomain() }

    override suspend fun getGoals() = retry.call { meApi.getGoals() }.map { r -> r.goals.map { it.toDomain() } }

    override suspend fun setGoals(goals: List<Goal>) =
        apiCall { meApi.putGoals(PutGoalsDto(goals.map { it.toDto() }.toSet())) }
            .map { r -> r.goals.map { it.toDomain() } }

    override suspend fun getThetaMax() = retry.call { meApi.getThetaMax() }.map { it.toDomain() }

    override suspend fun setThetaMax(value: ThetaMax): AppResult<ThetaMax> {
        require(value.complete) { "θmax dört yönde de ölçülmeli" }
        return apiCall { meApi.putThetaMax(PutThetaMaxDto(value.forward!!, value.backward!!, value.right!!, value.left!!)) }
            .map { it.toDomain() }
    }

    override suspend fun getConsents() =
        retry.call { meApi.getConsents() }.map { r -> r.consents.map { it.toDomain() } }

    override suspend fun grantConsent(type: ConsentType): AppResult<Consent> =
        apiCall { meApi.grantConsent(GrantConsentDto(GrantConsentDto.Type.valueOf(type.name), CONSENT_VERSION)) }
            .map { it.toDomain() }

    override suspend fun revokeConsent(type: ConsentType) = apiCallNoContent { meApi.revokeConsent(type.name) }

    override suspend fun changePassword(currentPassword: String, newPassword: String): AppResult<Unit> =
        when (val result = apiCall { meApi.changePassword(userAgent, ChangePasswordDto(currentPassword, newPassword)) }) {
            is AppResult.Err -> result
            is AppResult.Ok -> {
                // Diğer oturumlar kapandı; bu cihaz yeni çiftle devam eder
                tokenStore.save(TokenPair(result.value.accessToken, result.value.refreshToken))
                AppResult.Ok(Unit)
            }
        }

    override suspend fun deleteAccount(): AppResult<Unit> {
        val result = apiCallNoContent { meApi.deleteAccount() }
        if (result is AppResult.Ok) tokenStore.clear()
        return result
    }

    override suspend fun exportData(): AppResult<String> =
        retry.call { meApi.exportData() }.map { ApiJson.encodeToString(UserExportDto.serializer(), it) }
}

class ApiDeviceRepository @Inject constructor(
    private val devicesApi: DevicesApi,
    private val retry: RetryPolicy,
) : DeviceRepository {

    override suspend fun list(): AppResult<List<Device>> =
        retry.call { devicesApi.list() }.map { r -> r.devices.map { it.toDomain() } }

    override suspend fun pair(hardwareId: String, name: String?, firmwareVersion: String?, protocolVersion: Int?) =
        apiCall { devicesApi.pair(PairDeviceDto(hardwareId, name, firmwareVersion, protocolVersion?.toDouble())) }
            .map { it.toDomain() }

    override suspend fun get(deviceId: String) = retry.call { devicesApi.get(deviceId) }.map { it.toDomain() }

    override suspend fun rename(deviceId: String, name: String) =
        apiCall { devicesApi.update(deviceId, UpdateDeviceDto(name = name)) }.map { it.toDomain() }

    override suspend fun unpair(deviceId: String) = apiCallNoContent { devicesApi.unpair(deviceId) }

    override suspend fun getSettings(deviceId: String) =
        retry.call { devicesApi.getSettings(deviceId) }.map { it.toDomain() }

    override suspend fun putSettings(deviceId: String, settings: DeviceSettings) =
        apiCall { devicesApi.putSettings(deviceId, settings.toDto()) }.map { it.toDomain() }

    override suspend fun saveCalibration(deviceId: String, calibration: NewCalibration): AppResult<Calibration> =
        apiCall {
            devicesApi.createCalibration(
                deviceId,
                CreateCalibrationDto(calibration.mountTiltDeg, calibration.gyroBiasX, calibration.gyroBiasY, calibration.gyroBiasZ),
            )
        }.map { it.toDomain() }

    override suspend fun getActiveCalibration(deviceId: String) =
        retry.call { devicesApi.getActiveCalibration(deviceId) }.map { it.toDomain() }

    // Tekrar güvenli (aktif kayıt yoksa da 204)
    override suspend fun clearActiveCalibration(deviceId: String): AppResult<Unit> =
        retry.call { devicesApi.clearActiveCalibration(deviceId) }
}

class ApiPostureRepository @Inject constructor(
    private val postureApi: PostureApi,
    private val retry: RetryPolicy,
) : PostureRepository {

    /** Sunucu aynı dakikayı ikinci kez almaz (`duplicates`); tekrar denemek güvenli. */
    override suspend fun uploadBatch(deviceId: String, minutes: List<PostureMinute>): AppResult<BatchResult> =
        retry.call { postureApi.saveBatch(PostureBatchDto(UUID.fromString(deviceId), minutes.map { it.toDto() })) }
            .map { it.toDomain() }

    override suspend fun getMinutes(from: Instant, to: Instant, deviceId: String?): AppResult<List<StoredPostureMinute>> =
        retry.call { postureApi.findMinutes(from.toIsoUtc(), to.toIsoUtc(), deviceId?.let(UUID::fromString)) }
            .map { r -> r.minutes.map { it.toDomain() } }
}

class ApiStatsRepository @Inject constructor(
    private val statsApi: StatsApi,
    private val recommendationsApi: RecommendationsApi,
    private val retry: RetryPolicy,
) : StatsRepository {

    override suspend fun today(): AppResult<TodayStats> = retry.call { statsApi.getTodayStats() }.map { it.toDomain() }

    override suspend fun daily(from: LocalDate, to: LocalDate): AppResult<List<DailyStat>> =
        retry.call { statsApi.getDaily(from.toString(), to.toString()) }.map { r -> r.days.map { it.toDomain() } }

    override suspend fun weekly(weeks: Int): AppResult<List<WeeklyStat>> =
        retry.call { statsApi.getWeekly(weeks) }.map { r -> r.weeks.map { it.toDomain() } }

    override suspend fun recommendationsToday(): AppResult<List<Recommendation>> =
        retry.call { recommendationsApi.getTodayRecommendations() }.map { r -> r.recommendations.map { it.toDomain() } }
}

class ApiEventsRepository @Inject constructor(
    private val eventsApi: EventsApi,
    private val retry: RetryPolicy,
) : EventsRepository {

    /** `clientEventId` sayesinde tekrar gönderim kopya oluşturmaz; tekrar denemek güvenli. */
    override suspend fun reportFall(clientEventId: String, deviceId: String, occurredAt: Instant, confidence: Double) =
        retry.call {
            eventsApi.createFall(CreateFallEventDto(clientEventId, UUID.fromString(deviceId), occurredAt.toIsoUtc(), confidence))
        }.map { it.toDomain() }

    override suspend fun listFalls(from: Instant?, to: Instant?): AppResult<List<FallEvent>> =
        retry.call { eventsApi.findFalls(from?.toIsoUtc(), to?.toIsoUtc()) }.map { r -> r.events.map { it.toDomain() } }

    override suspend fun updateFall(eventId: String, status: FallStatus): AppResult<FallEvent> {
        val dtoStatus = when (status) {
            FallStatus.CONFIRMED -> UpdateFallEventDto.Status.CONFIRMED
            FallStatus.DISMISSED -> UpdateFallEventDto.Status.DISMISSED
            // Sunucu yalnızca kullanıcı yanıtını kabul eder; olay yeniden beklemeye alınamaz
            FallStatus.PENDING -> return AppResult.Err(AppError.Validation(emptyList()))
        }
        return apiCall { eventsApi.updateFall(eventId, UpdateFallEventDto(dtoStatus)) }.map { it.toDomain() }
    }
}
