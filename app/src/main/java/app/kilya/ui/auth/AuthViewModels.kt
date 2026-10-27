package app.kilya.ui.auth

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.kilya.data.session.SessionManager
import app.kilya.domain.model.AppError
import app.kilya.domain.model.AppResult
import app.kilya.domain.model.AuthValidation
import app.kilya.domain.model.FieldError
import app.kilya.domain.model.OnboardingStatusSource
import app.kilya.domain.model.startPointFor
import app.kilya.domain.repository.AuthRepository
import app.kilya.ui.navigation.Route
import app.kilya.ui.navigation.toRoute
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Formun genel hatası (alan hataları ayrıca [FieldError]). Metinleri `AuthTexts.kt`. */
sealed interface FormError {
    /** Giriş: yanlış parola ya da kayıtsız e-posta için **aynı** mesaj (İş 3.3). */
    data object WrongCredentials : FormError
    /** Kayıt / hesap oluşturma: 409. */
    data object EmailTaken : FormError
    /** Sunucunun Türkçe doğrulama mesajı (ör. "Kod geçersiz ya da süresi dolmuş"). */
    data class Server(val message: String) : FormError
    /** Ağ, 429 (bekleme süresiyle), 5xx … */
    data class App(val error: AppError) : FormError
}

/**
 * Ekrandan çıkış. [route] `null`: bir önceki ekrana dön. [clearBackStack]: kimlik
 * ekranları yığından çıkar (uygulamaya girişte geri tuşu girişe dönmesin).
 */
data class AuthNavigation(val route: Route?, val clearBackStack: Boolean)

/** Ortak: tek seferlik gezinme olayı ve "gönderiliyor" kilidi. */
abstract class AuthFormViewModel : ViewModel() {
    private val _navigation = Channel<AuthNavigation>(Channel.BUFFERED)
    val navigation: Flow<AuthNavigation> = _navigation.receiveAsFlow()

    protected suspend fun navigate(route: Route?, clearBackStack: Boolean) =
        _navigation.send(AuthNavigation(route, clearBackStack))

    protected fun AppError.toFormError(): FormError = when (this) {
        is AppError.Validation -> messages.firstOrNull()?.let(FormError::Server) ?: FormError.App(this)
        else -> FormError.App(this)
    }
}

// ---------------------------------------------------------------- 01 Karşılama

data class WelcomeState(val submitting: Boolean = false, val error: FormError? = null)

@HiltViewModel
class WelcomeViewModel @Inject constructor(
    private val auth: AuthRepository,
    private val session: SessionManager,
) : AuthFormViewModel() {
    private val _state = MutableStateFlow(WelcomeState())
    val state: StateFlow<WelcomeState> = _state.asStateFlow()

    /** Hesapsız devam: sunucuda anonim kullanıcı açılır, onboarding'e geçilir (İş 3.1). */
    fun continueAnonymously() {
        if (_state.value.submitting) return
        _state.value = WelcomeState(submitting = true)
        viewModelScope.launch {
            when (val result = auth.continueAnonymously()) {
                is AppResult.Ok -> {
                    session.refresh()
                    navigate(Route.Goals, clearBackStack = true)
                }
                is AppResult.Err -> _state.value = WelcomeState(error = result.error.toFormError())
            }
        }
    }
}

// ---------------------------------------------------------------- 02 Kayıt / hesap oluşturma

data class RegisterState(
    val upgrade: Boolean = false,
    val email: String = "",
    val password: String = "",
    val emailError: FieldError? = null,
    val passwordError: FieldError? = null,
    val submitting: Boolean = false,
    val error: FormError? = null,
)

@HiltViewModel
class RegisterViewModel @Inject constructor(
    private val auth: AuthRepository,
    private val session: SessionManager,
    savedStateHandle: SavedStateHandle,
) : AuthFormViewModel() {
    private val _state = MutableStateFlow(RegisterState(upgrade = savedStateHandle.get<Boolean>("upgrade") ?: false))
    val state: StateFlow<RegisterState> = _state.asStateFlow()

    fun onEmail(value: String) = _state.update { it.copy(email = value, emailError = null, error = null) }
    fun onPassword(value: String) = _state.update { it.copy(password = value, passwordError = null, error = null) }

    fun submit() {
        val s = _state.value
        if (s.submitting) return
        val emailError = AuthValidation.email(s.email)
        val passwordError = AuthValidation.newPassword(s.password)
        if (emailError != null || passwordError != null) {
            _state.update { it.copy(emailError = emailError, passwordError = passwordError) }
            return
        }
        _state.update { it.copy(submitting = true, error = null) }
        viewModelScope.launch {
            val email = s.email.trim()
            val result = if (s.upgrade) auth.upgradeWithPassword(email, s.password) else auth.register(email, s.password)
            when (result) {
                is AppResult.Ok -> {
                    session.refresh()
                    // 05 Kayıt tamamlandı; oradan yeni kullanıcı hedef seçimine, hesabını
                    // kalıcı yapan kaldığı yere döner
                    navigate(Route.RegistrationComplete(upgrade = s.upgrade), clearBackStack = !s.upgrade)
                }
                is AppResult.Err -> _state.update {
                    it.copy(
                        submitting = false,
                        error = if (result.error == AppError.Conflict) FormError.EmailTaken else result.error.toFormError(),
                    )
                }
            }
        }
    }
}

// ---------------------------------------------------------------- 03 Oturum açma

data class LoginState(
    val passwordChanged: Boolean = false,
    val email: String = "",
    val password: String = "",
    val emailError: FieldError? = null,
    val passwordError: FieldError? = null,
    val submitting: Boolean = false,
    val error: FormError? = null,
)

@HiltViewModel
class LoginViewModel @Inject constructor(
    private val auth: AuthRepository,
    private val onboarding: OnboardingStatusSource,
    savedStateHandle: SavedStateHandle,
) : AuthFormViewModel() {
    private val _state = MutableStateFlow(LoginState(passwordChanged = savedStateHandle.get<Boolean>("passwordChanged") ?: false))
    val state: StateFlow<LoginState> = _state.asStateFlow()

    fun onEmail(value: String) = _state.update { it.copy(email = value, emailError = null, error = null) }
    fun onPassword(value: String) = _state.update { it.copy(password = value, passwordError = null, error = null) }

    fun submit() {
        val s = _state.value
        if (s.submitting) return
        val emailError = AuthValidation.email(s.email)
        val passwordError = AuthValidation.loginPassword(s.password)
        if (emailError != null || passwordError != null) {
            _state.update { it.copy(emailError = emailError, passwordError = passwordError) }
            return
        }
        _state.update { it.copy(submitting = true, error = null, passwordChanged = false) }
        viewModelScope.launch {
            when (val result = auth.login(s.email.trim(), s.password)) {
                // Eski kullanıcı yeni telefonda: onboarding'in neresindeyse oraya (İş 4.4)
                is AppResult.Ok -> navigate(startPointFor(onboarding.current()).toRoute(), clearBackStack = true)
                is AppResult.Err -> _state.update {
                    it.copy(
                        submitting = false,
                        error = when (result.error) {
                            // Sunucu da ayırmıyor; istemci de "e-posta yok" / "parola yanlış" demez
                            AppError.Unauthorized, is AppError.Validation -> FormError.WrongCredentials
                            else -> FormError.App(result.error)
                        },
                    )
                }
            }
        }
    }
}

// ---------------------------------------------------------------- Parolamı unuttum

data class ForgotState(
    val email: String = "",
    val emailError: FieldError? = null,
    val submitting: Boolean = false,
    val error: FormError? = null,
)

@HiltViewModel
class ForgotPasswordViewModel @Inject constructor(
    private val auth: AuthRepository,
    savedStateHandle: SavedStateHandle,
) : AuthFormViewModel() {
    private val _state = MutableStateFlow(ForgotState(email = savedStateHandle.get<String>("email").orEmpty()))
    val state: StateFlow<ForgotState> = _state.asStateFlow()

    fun onEmail(value: String) = _state.update { it.copy(email = value, emailError = null, error = null) }

    /**
     * Sunucu kullanıcı olsun olmasın 204 döner; ekran da hep aynı şeyi söyler ve
     * kod ekranına geçer (e-postanın kayıtlı olup olmadığı belli edilmez).
     */
    fun submit() {
        val s = _state.value
        if (s.submitting) return
        AuthValidation.email(s.email)?.let { error -> _state.update { it.copy(emailError = error) }; return }
        _state.update { it.copy(submitting = true, error = null) }
        viewModelScope.launch {
            when (val result = auth.requestPasswordReset(s.email.trim())) {
                is AppResult.Ok -> {
                    _state.update { it.copy(submitting = false) }
                    navigate(Route.Reset(email = s.email.trim()), clearBackStack = false)
                }
                is AppResult.Err -> _state.update { it.copy(submitting = false, error = result.error.toFormError()) }
            }
        }
    }
}

// ---------------------------------------------------------------- Yeni parola belirle

data class ResetState(
    val email: String = "",
    val code: String = "",
    val password: String = "",
    val emailError: FieldError? = null,
    val codeError: FieldError? = null,
    val passwordError: FieldError? = null,
    val submitting: Boolean = false,
    val error: FormError? = null,
)

@HiltViewModel
class ResetPasswordViewModel @Inject constructor(
    private val auth: AuthRepository,
    savedStateHandle: SavedStateHandle,
) : AuthFormViewModel() {
    private val _state = MutableStateFlow(ResetState(email = savedStateHandle.get<String>("email").orEmpty()))
    val state: StateFlow<ResetState> = _state.asStateFlow()

    fun onEmail(value: String) = _state.update { it.copy(email = value, emailError = null, error = null) }

    /** Yalnızca rakam, en fazla 6. */
    fun onCode(value: String) = _state.update {
        it.copy(code = value.filter(Char::isDigit).take(AuthValidation.RESET_CODE_LENGTH), codeError = null, error = null)
    }

    fun onPassword(value: String) = _state.update { it.copy(password = value, passwordError = null, error = null) }

    fun submit() {
        val s = _state.value
        if (s.submitting) return
        val emailError = AuthValidation.email(s.email)
        val codeError = AuthValidation.resetCode(s.code)
        val passwordError = AuthValidation.newPassword(s.password)
        if (emailError != null || codeError != null || passwordError != null) {
            _state.update { it.copy(emailError = emailError, codeError = codeError, passwordError = passwordError) }
            return
        }
        _state.update { it.copy(submitting = true, error = null) }
        viewModelScope.launch {
            when (val result = auth.resetPassword(s.email.trim(), s.code.trim(), s.password)) {
                // Sunucu tüm oturumları kapattı; giriş ekranına, sıfırlama adımları yığından çıkar
                is AppResult.Ok -> navigate(Route.Login(passwordChanged = true), clearBackStack = true)
                is AppResult.Err -> _state.update { it.copy(submitting = false, error = result.error.toFormError()) }
            }
        }
    }
}
