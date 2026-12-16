package app.kilya.ui.profile

import android.content.ContentResolver
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.kilya.data.alert.AlertPreferences
import app.kilya.data.alert.AlertSink
import app.kilya.data.device.DeviceManager
import app.kilya.data.session.AccountActions
import app.kilya.data.session.Session
import app.kilya.data.session.SessionManager
import app.kilya.domain.model.AppError
import app.kilya.domain.model.AppResult
import app.kilya.domain.model.AuthValidation
import app.kilya.domain.model.ClearableProfileField
import app.kilya.domain.model.CONSENT_VERSION
import app.kilya.domain.model.ConsentType
import app.kilya.domain.model.Device
import app.kilya.domain.model.DeviceSettings
import app.kilya.domain.model.FieldError
import app.kilya.domain.model.Goal
import app.kilya.domain.model.ProfileFieldError
import app.kilya.domain.model.ProfileRules
import app.kilya.domain.model.ProfileUpdate
import app.kilya.domain.model.User
import app.kilya.domain.model.VibrationMode
import app.kilya.domain.repository.UserRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import app.kilya.domain.model.Gender

/** Profilde düzenlenebilen kişisel bilgiler. */
enum class ProfileField(val clearable: ClearableProfileField) {
    NAME(ClearableProfileField.DISPLAY_NAME),
    BIRTH_YEAR(ClearableProfileField.BIRTH_YEAR),
    HEIGHT(ClearableProfileField.HEIGHT),
    WEIGHT(ClearableProfileField.WEIGHT),
}

/** Kısa bilgi mesajı (snackbar). */
enum class ProfileNotice { SAVED, PASSWORD_CHANGED, EXPORTED }

/** Parola değiştirme penceresindeki hata. */
sealed interface PasswordProblem {
    data object WrongCurrent : PasswordProblem
    data class NewPassword(val error: FieldError) : PasswordProblem
    data class Other(val error: AppError) : PasswordProblem
}

data class ProfileState(
    val loading: Boolean = true,
    val user: User? = null,
    val goals: List<Goal> = emptyList(),
    val healthConsent: Boolean = false,
    val researchConsent: Boolean = false,
    val busy: Boolean = false,
    val notice: ProfileNotice? = null,
    val error: AppError? = null,
    /** Açık düzenleme penceresinin hatası. */
    val fieldError: ProfileFieldError? = null,
    val passwordProblem: PasswordProblem? = null,
    /** Çıkıştan önce gönderilemeyen dakika varsa sayısı; arayüz onay ister. */
    val unsentBeforeSignOut: Int? = null,
    /** Dışa aktarılan JSON; arayüz dosya seçtirip yazdırır. */
    val exportJson: String? = null,
    /** Kayıtlı cihaz (İş 6.5); yoksa `null`. */
    val device: Device? = null,
    val deviceSettings: DeviceSettings? = null,
    /** Gece 22:00–07:00 uyarı yok (telefon tercihi, İş 11.1). */
    val nightQuiet: Boolean = true,
)

/** Profilden ekran dışına çıkış. */
enum class ProfileExit { SIGNED_OUT, ACCOUNT_DELETED, DEVICE_REMOVED }

/** Profil (İş 10.3): her değişiklik sunucuya gider; ardından oturumdaki kullanıcı yenilenir. */
@HiltViewModel
class ProfileViewModel @Inject constructor(
    private val users: UserRepository,
    private val session: SessionManager,
    private val account: AccountActions,
    private val devices: DeviceManager,
    private val alertPreferences: AlertPreferences,
    private val alertSink: AlertSink,
) : ViewModel() {

    private val _state = MutableStateFlow(ProfileState())
    val state: StateFlow<ProfileState> = _state.asStateFlow()

    private val _exits = Channel<ProfileExit>(Channel.BUFFERED)
    val exits: Flow<ProfileExit> = _exits.receiveAsFlow()

    init {
        load()
        viewModelScope.launch { alertPreferences.nightQuiet.collect { q -> _state.update { it.copy(nightQuiet = q) } } }
        // Profil açıkken kullanıcı değişebilir (hesapsızdan hesaba geçiş, İş 3.7): ekran
        // ilk okunan bilgide kalmasın, yoksa hesap açılmamış gibi görünür
        viewModelScope.launch {
            session.session.collect { s -> (s as? Session.SignedIn)?.user?.let { u -> _state.update { it.copy(user = u) } } }
        }
    }

    /** Yalnızca hedefler: profil ekranına her dönüşte (hedef düzenleme sonrası) çağrılır. */
    fun refreshGoals() {
        viewModelScope.launch {
            (users.getGoals() as? AppResult.Ok)?.let { ok -> _state.update { it.copy(goals = ok.value) } }
        }
    }

    fun load() {
        viewModelScope.launch {
            val goals = async { users.getGoals() }
            val consents = async { users.getConsents() }
            when (val p = users.getProfile()) {
                is AppResult.Ok -> _state.update { it.copy(user = p.value, error = null) }
                is AppResult.Err -> _state.update { it.copy(error = p.error) }
            }
            (goals.await() as? AppResult.Ok)?.let { ok -> _state.update { it.copy(goals = ok.value) } }
            devices.current()?.let { d ->
                _state.update { it.copy(device = d, deviceSettings = (devices.settings() as? AppResult.Ok)?.value) }
            }
            (consents.await() as? AppResult.Ok)?.let { ok ->
                fun active(t: ConsentType) = ok.value.any { it.type == t && it.isActive && it.version == CONSENT_VERSION }
                _state.update { it.copy(healthConsent = active(ConsentType.HEALTH_DATA), researchConsent = active(ConsentType.RESEARCH_SHARING)) }
            }
            _state.update { it.copy(loading = false) }
        }
    }

    fun dismissNotice() = _state.update { it.copy(notice = null, error = null) }

    // ---------------------------------------------------------------- Kişisel bilgiler

    fun clearFieldError() = _state.update { it.copy(fieldError = null) }

    /**
     * Alanı kaydeder; `true` ise pencere kapanabilir. Boş değer alanı siler
     * (zaten boşsa istek yok; Ek C #21).
     */
    private fun currentValue(field: ProfileField): Any? {
        val u = _state.value.user ?: return null
        return when (field) {
            ProfileField.NAME -> u.displayName?.takeIf { it.isNotBlank() }
            ProfileField.BIRTH_YEAR -> u.birthYear
            ProfileField.HEIGHT -> u.heightCm
            ProfileField.WEIGHT -> u.weightKg
        }
    }

    suspend fun saveField(field: ProfileField, value: String): Boolean {
        val text = value.trim()
        val error = when (field) {
            ProfileField.NAME -> ProfileRules.name(text)
            ProfileField.BIRTH_YEAR -> ProfileRules.number(text, ProfileRules.birthYears())
            ProfileField.HEIGHT -> ProfileRules.number(text, ProfileRules.HEIGHT_CM)
            ProfileField.WEIGHT -> ProfileRules.number(text, ProfileRules.WEIGHT_KG)
        }
        if (error != null) {
            _state.update { it.copy(fieldError = error) }
            return false
        }
        val update = if (text.isEmpty()) {
            if (currentValue(field) == null) return true
            ProfileUpdate(clear = setOf(field.clearable))
        } else when (field) {
            ProfileField.NAME -> ProfileUpdate(displayName = text)
            ProfileField.BIRTH_YEAR -> ProfileUpdate(birthYear = text.toInt())
            ProfileField.HEIGHT -> ProfileUpdate(heightCm = text.toInt())
            ProfileField.WEIGHT -> ProfileUpdate(weightKg = text.toInt())
        }
        return submit(update)
    }

    /** Duruş karakteri (kadın/erkek); `true` ise pencere kapanabilir. */
    suspend fun saveGender(gender: Gender): Boolean =
        if (_state.value.user?.gender == gender) true else submit(ProfileUpdate(gender = gender))

    private suspend fun submit(update: ProfileUpdate): Boolean {
        _state.update { it.copy(busy = true) }
        return when (val result = users.updateProfile(update)) {
            is AppResult.Ok -> {
                _state.update { it.copy(busy = false, user = result.value, notice = ProfileNotice.SAVED) }
                session.refresh()
                true
            }
            is AppResult.Err -> {
                _state.update { it.copy(busy = false, error = result.error) }
                false
            }
        }
    }

    // ---------------------------------------------------------------- Onaylar

    /**
     * `HEALTH_DATA` geri alınırsa sunucu duruş verisini 403 ile reddeder; arayüz
     * önce bunu açıklar. Araştırma onayı her zaman isteğe bağlı.
     */
    fun setConsent(type: ConsentType, granted: Boolean) {
        viewModelScope.launch {
            _state.update { it.copy(busy = true) }
            val result = if (granted) users.grantConsent(type) else users.revokeConsent(type)
            _state.update { s ->
                if (result is AppResult.Err) {
                    s.copy(busy = false, error = result.error)
                } else when (type) {
                    ConsentType.HEALTH_DATA -> s.copy(busy = false, healthConsent = granted)
                    ConsentType.RESEARCH_SHARING -> s.copy(busy = false, researchConsent = granted)
                }
            }
        }
    }

    // ---------------------------------------------------------------- Parola

    fun clearPasswordProblem() = _state.update { it.copy(passwordProblem = null) }

    /** `true`: değişti, pencere kapanabilir. Yeni token çiftini depo kaydeder. */
    suspend fun changePassword(current: String, new: String): Boolean {
        AuthValidation.newPassword(new)?.let { e ->
            _state.update { it.copy(passwordProblem = PasswordProblem.NewPassword(e)) }
            return false
        }
        _state.update { it.copy(busy = true) }
        return when (val r = users.changePassword(current, new)) {
            is AppResult.Ok -> {
                _state.update { it.copy(busy = false, passwordProblem = null, notice = ProfileNotice.PASSWORD_CHANGED) }
                true
            }
            is AppResult.Err -> {
                // Backend yanlış mevcut parolaya 401 döner; oturum kapanmaz (token yenilenip vazgeçilir)
                val problem = if (r.error == AppError.Unauthorized) PasswordProblem.WrongCurrent else PasswordProblem.Other(r.error)
                _state.update { it.copy(busy = false, passwordProblem = problem) }
                false
            }
        }
    }

    // ---------------------------------------------------------------- Dışa aktarma

    fun export() {
        viewModelScope.launch {
            _state.update { it.copy(busy = true) }
            when (val r = users.exportData()) {
                is AppResult.Ok -> _state.update { it.copy(busy = false, exportJson = r.value) }
                is AppResult.Err -> _state.update { it.copy(busy = false, error = r.error) }
            }
        }
    }

    /** Kullanıcının seçtiği dosyaya yazar (Storage Access Framework); `null` uri: vazgeçti. */
    fun writeExport(resolver: ContentResolver, uri: Uri?) {
        val json = _state.value.exportJson ?: return
        _state.update { it.copy(exportJson = null) }
        if (uri == null) return
        viewModelScope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching { resolver.openOutputStream(uri)?.use { it.write(json.toByteArray()) } != null }.getOrDefault(false)
            }
            _state.update { if (ok) it.copy(notice = ProfileNotice.EXPORTED) else it.copy(error = AppError.Unknown()) }
        }
    }

    // ---------------------------------------------------------------- Cihaz (İş 6.2, 6.5)

    /** `true`: kaydedildi, pencere kapanabilir. */
    suspend fun renameDevice(name: String): Boolean {
        val text = name.trim()
        if (text.isEmpty()) return true
        _state.update { it.copy(busy = true) }
        return when (val r = devices.rename(text)) {
            is AppResult.Ok -> { _state.update { it.copy(busy = false, device = r.value, notice = ProfileNotice.SAVED) }; true }
            is AppResult.Err -> { _state.update { it.copy(busy = false, error = r.error) }; false }
        }
    }

    /** Eşik ve ölçüm aralığı; sınırlar backend'le aynı. İzleme sürüyorsa yeni ayarla yeniden başlar. */
    fun saveDeviceSettings(thresholdDeg: Double, periodMs: Int) {
        val current = _state.value.deviceSettings ?: return
        val updated = current.copy(
            angleThresholdDeg = thresholdDeg.coerceIn(DeviceSettings.ANGLE_THRESHOLD_DEG),
            streamPeriodMs = periodMs.coerceIn(DeviceSettings.STREAM_PERIOD_MS),
        )
        viewModelScope.launch {
            _state.update { it.copy(busy = true) }
            when (val r = devices.saveSettings(updated)) {
                is AppResult.Ok -> _state.update { it.copy(busy = false, deviceSettings = r.value, notice = ProfileNotice.SAVED) }
                is AppResult.Err -> _state.update { it.copy(busy = false, error = r.error) }
            }
        }
    }

    // ---------------------------------------------------------------- Uyarılar (İş 11.1)

    /** Titreşim tipi ve uyarı süresi sunucudaki cihaz ayarında; izleme sürüyorsa yeni ayarla yeniden başlar. */
    fun saveAlertSettings(mode: VibrationMode, holdSeconds: Int) {
        val current = _state.value.deviceSettings ?: return
        val updated = current.copy(vibrationMode = mode, holdSeconds = holdSeconds.coerceIn(DeviceSettings.HOLD_SECONDS))
        viewModelScope.launch {
            _state.update { it.copy(busy = true) }
            when (val r = devices.saveSettings(updated)) {
                is AppResult.Ok -> _state.update { it.copy(busy = false, deviceSettings = r.value, notice = ProfileNotice.SAVED) }
                is AppResult.Err -> _state.update { it.copy(busy = false, error = r.error) }
            }
        }
    }

    fun setNightQuiet(enabled: Boolean) {
        viewModelScope.launch { alertPreferences.setNightQuiet(enabled) }
    }

    /** Seçili tipte bir deneme uyarısı. */
    fun testAlert() {
        alertSink.alert(_state.value.deviceSettings?.vibrationMode ?: VibrationMode.SOFT)
    }

    /** Eşleştirmeyi kaldırır; ardından cihaz bağlama ekranına gidilir (İş 6.5). */
    fun unpairDevice() {
        viewModelScope.launch {
            _state.update { it.copy(busy = true) }
            when (val r = devices.unpair()) {
                is AppResult.Ok -> {
                    _state.update { it.copy(busy = false, device = null, deviceSettings = null) }
                    _exits.send(ProfileExit.DEVICE_REMOVED)
                }
                is AppResult.Err -> _state.update { it.copy(busy = false, error = r.error) }
            }
        }
    }

    // ---------------------------------------------------------------- Çıkış ve silme

    /** Önce son gönderimi dener; gönderilemeyen varsa onay ister ([confirmSignOut]). */
    fun signOut() {
        viewModelScope.launch {
            _state.update { it.copy(busy = true) }
            val unsent = account.pendingAfterFinalSync()
            if (unsent > 0) {
                _state.update { it.copy(busy = false, unsentBeforeSignOut = unsent) }
            } else {
                confirmSignOut()
            }
        }
    }

    fun cancelSignOut() = _state.update { it.copy(unsentBeforeSignOut = null) }

    fun confirmSignOut() {
        viewModelScope.launch {
            _state.update { it.copy(busy = true, unsentBeforeSignOut = null) }
            account.signOut()
            _exits.send(ProfileExit.SIGNED_OUT)
        }
    }

    fun deleteAccount() {
        viewModelScope.launch {
            _state.update { it.copy(busy = true) }
            when (val r = account.deleteAccount()) {
                is AppResult.Ok -> _exits.send(ProfileExit.ACCOUNT_DELETED)
                is AppResult.Err -> _state.update { it.copy(busy = false, error = r.error) }
            }
        }
    }
}
