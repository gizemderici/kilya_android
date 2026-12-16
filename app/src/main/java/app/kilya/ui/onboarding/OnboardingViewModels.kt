package app.kilya.ui.onboarding

import androidx.lifecycle.viewModelScope
import app.kilya.domain.model.AppResult
import app.kilya.domain.model.CONSENT_VERSION
import app.kilya.domain.model.ConsentType
import app.kilya.domain.model.Goal
import app.kilya.domain.model.GoalRules
import app.kilya.domain.model.GoalType
import app.kilya.domain.model.ProfileFieldError
import app.kilya.domain.model.ProfileRules
import app.kilya.domain.model.ProfileUpdate
import app.kilya.data.session.SessionManager
import app.kilya.domain.repository.UserRepository
import app.kilya.ui.auth.AuthFormViewModel
import app.kilya.ui.auth.FormError
import app.kilya.ui.navigation.Route
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import app.kilya.domain.model.Gender

/*
 * Onboarding adımları (Aşama 4): Hedef → KVKK onayı → Profil bilgileri → Cihaz.
 * Her adım sunucudaki mevcut değerle önceden dolar; böylece yarıda bırakıp dönen
 * kullanıcı seçimlerini yeniden yapmak zorunda kalmaz. Gezinme olayı ve hata
 * eşleme kimlik ekranlarıyla ortak (AuthFormViewModel).
 */

// ---------------------------------------------------------------- 04 Hedef seçimi

data class GoalsState(
    val loading: Boolean = true,
    val selected: Set<GoalType> = emptySet(),
    val dailyTargetMinutes: Int = GoalRules.DEFAULT_DAILY_MINUTES,
    val submitting: Boolean = false,
    val error: FormError? = null,
) {
    /** En az bir hedef seçilmeden devam edilemez (İş 4.1). */
    val canContinue: Boolean get() = selected.isNotEmpty() && !submitting
}

@HiltViewModel
class GoalsViewModel @Inject constructor(private val users: UserRepository) : AuthFormViewModel() {
    private val _state = MutableStateFlow(GoalsState())
    val state: StateFlow<GoalsState> = _state.asStateFlow()

    init {
        viewModelScope.launch {
            val goals = (users.getGoals() as? AppResult.Ok)?.value.orEmpty()
            _state.update { s ->
                s.copy(
                    loading = false,
                    selected = goals.map { it.type }.toSet(),
                    dailyTargetMinutes = goals.firstOrNull { it.type == GoalType.POSTURE }?.dailyTargetMinutes
                        ?: GoalRules.DEFAULT_DAILY_MINUTES,
                )
            }
        }
    }

    fun toggle(type: GoalType) = _state.update {
        it.copy(selected = if (type in it.selected) it.selected - type else it.selected + type, error = null)
    }

    fun changeMinutes(delta: Int) = _state.update {
        it.copy(dailyTargetMinutes = (it.dailyTargetMinutes + delta).coerceIn(GoalRules.DAILY_MINUTES))
    }

    fun submit() {
        val s = _state.value
        if (!s.canContinue) return
        _state.update { it.copy(submitting = true, error = null) }
        viewModelScope.launch {
            val goals = GoalType.entries.filter { it in s.selected }.map { type ->
                Goal(type, dailyTargetMinutes = if (type == GoalType.POSTURE) s.dailyTargetMinutes else null)
            }
            when (val result = users.setGoals(goals)) {
                is AppResult.Ok -> {
                    // Onay ekranından geri dönülebilir; düğme yüklemede kalmasın
                    _state.update { it.copy(submitting = false) }
                    navigate(Route.Consent, clearBackStack = false)
                }
                is AppResult.Err -> _state.update { it.copy(submitting = false, error = result.error.toFormError()) }
            }
        }
    }
}

// ---------------------------------------------------------------- KVKK onayı

data class ConsentState(
    val loading: Boolean = true,
    val healthData: Boolean = false,
    val researchSharing: Boolean = false,
    /** Sunucuda güncel sürümle verilmiş onaylar (değişmediyse yeniden gönderilmez). */
    val grantedHealth: Boolean = false,
    val grantedResearch: Boolean = false,
    val submitting: Boolean = false,
    val error: FormError? = null,
) {
    /** Sağlık verisi onayı olmadan cihaz adımına geçilemez (İş 4.2). */
    val canContinue: Boolean get() = healthData && !submitting
}

@HiltViewModel
class ConsentViewModel @Inject constructor(private val users: UserRepository) : AuthFormViewModel() {
    private val _state = MutableStateFlow(ConsentState())
    val state: StateFlow<ConsentState> = _state.asStateFlow()

    init {
        viewModelScope.launch {
            val consents = (users.getConsents() as? AppResult.Ok)?.value.orEmpty()
            fun active(type: ConsentType) = consents.any { it.type == type && it.isActive && it.version == CONSENT_VERSION }
            val health = active(ConsentType.HEALTH_DATA)
            val research = active(ConsentType.RESEARCH_SHARING)
            // Araştırma paylaşımı varsayılan kapalı; yalnızca daha önce verildiyse açık gelir
            _state.update {
                it.copy(loading = false, healthData = health, researchSharing = research, grantedHealth = health, grantedResearch = research)
            }
        }
    }

    fun setHealthData(value: Boolean) = _state.update { it.copy(healthData = value, error = null) }
    fun setResearchSharing(value: Boolean) = _state.update { it.copy(researchSharing = value, error = null) }

    fun submit() {
        val s = _state.value
        if (!s.canContinue) return
        _state.update { it.copy(submitting = true, error = null) }
        viewModelScope.launch {
            val steps = buildList<suspend () -> AppResult<*>> {
                if (!s.grantedHealth) add { users.grantConsent(ConsentType.HEALTH_DATA) }
                if (s.researchSharing && !s.grantedResearch) add { users.grantConsent(ConsentType.RESEARCH_SHARING) }
                if (!s.researchSharing && s.grantedResearch) add { users.revokeConsent(ConsentType.RESEARCH_SHARING) }
            }
            for (step in steps) {
                val result = step()
                if (result is AppResult.Err) {
                    _state.update { it.copy(submitting = false, error = result.error.toFormError()) }
                    return@launch
                }
            }
            _state.update { it.copy(submitting = false, grantedHealth = true, grantedResearch = s.researchSharing) }
            navigate(Route.ProfileInfo, clearBackStack = false)
        }
    }
}

// ---------------------------------------------------------------- Profil bilgileri (isteğe bağlı)

data class ProfileInfoState(
    val loading: Boolean = true,
    val displayName: String = "",
    val birthYear: String = "",
    val heightCm: String = "",
    val weightKg: String = "",
    /** Duruş karakteri; seçilmeden de geçilebilir. */
    val gender: Gender? = null,
    val nameError: ProfileFieldError? = null,
    val birthYearError: ProfileFieldError? = null,
    val heightError: ProfileFieldError? = null,
    val weightError: ProfileFieldError? = null,
    val submitting: Boolean = false,
    val error: FormError? = null,
)

@HiltViewModel
class ProfileInfoViewModel @Inject constructor(
    private val users: UserRepository,
    private val session: SessionManager,
) : AuthFormViewModel() {
    private val _state = MutableStateFlow(ProfileInfoState())
    val state: StateFlow<ProfileInfoState> = _state.asStateFlow()

    init {
        viewModelScope.launch {
            val user = (users.getProfile() as? AppResult.Ok)?.value
            _state.update {
                it.copy(
                    loading = false,
                    displayName = user?.displayName.orEmpty(),
                    birthYear = user?.birthYear?.toString().orEmpty(),
                    heightCm = user?.heightCm?.toString().orEmpty(),
                    weightKg = user?.weightKg?.toString().orEmpty(),
                    gender = user?.gender,
                )
            }
        }
    }

    fun onName(v: String) = _state.update { it.copy(displayName = v, nameError = null, error = null) }
    fun onBirthYear(v: String) = _state.update { it.copy(birthYear = v.filter(Char::isDigit).take(4), birthYearError = null, error = null) }
    fun onHeight(v: String) = _state.update { it.copy(heightCm = v.filter(Char::isDigit).take(3), heightError = null, error = null) }
    fun onGender(v: Gender) = _state.update { it.copy(gender = v, error = null) }
    fun onWeight(v: String) = _state.update { it.copy(weightKg = v.filter(Char::isDigit).take(3), weightError = null, error = null) }

    /** Hepsi isteğe bağlı: boş alanlar gönderilmez, sunucudaki değer değişmez. */
    fun save() {
        val s = _state.value
        if (s.submitting) return
        val nameError = ProfileRules.name(s.displayName)
        val birthYearError = ProfileRules.number(s.birthYear, ProfileRules.birthYears())
        val heightError = ProfileRules.number(s.heightCm, ProfileRules.HEIGHT_CM)
        val weightError = ProfileRules.number(s.weightKg, ProfileRules.WEIGHT_KG)
        if (listOf(nameError, birthYearError, heightError, weightError).any { it != null }) {
            _state.update { it.copy(nameError = nameError, birthYearError = birthYearError, heightError = heightError, weightError = weightError) }
            return
        }
        val update = ProfileUpdate(
            displayName = s.displayName.trim().ifEmpty { null },
            birthYear = s.birthYear.toIntOrNull(),
            heightCm = s.heightCm.toIntOrNull(),
            weightKg = s.weightKg.toIntOrNull(),
            gender = s.gender,
        )
        if (update == ProfileUpdate()) {
            skip()
            return
        }
        _state.update { it.copy(submitting = true, error = null) }
        viewModelScope.launch {
            when (val result = users.updateProfile(update)) {
                is AppResult.Ok -> {
                    // Oturumdaki kullanıcı (ana ekrandaki ad) yeni bilgilerle güncellensin
                    session.refresh()
                    navigate(Route.DeviceConnect, clearBackStack = true)
                }
                is AppResult.Err -> _state.update { it.copy(submitting = false, error = result.error.toFormError()) }
            }
        }
    }

    /** Onboarding burada biter: geri tuşu onay/hedef ekranlarına dönmesin. */
    fun skip() {
        viewModelScope.launch { navigate(Route.DeviceConnect, clearBackStack = true) }
    }
}
