package app.kilya.ui.auth

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.kilya.R
import app.kilya.ui.components.KilyaLinkRow
import app.kilya.ui.components.KilyaMessageCard
import app.kilya.ui.components.KilyaPrimaryButton
import app.kilya.ui.components.KilyaScreenTitle
import app.kilya.ui.components.KilyaSecondaryButton
import app.kilya.ui.components.KilyaTextField
import app.kilya.ui.components.KilyaTopBar
import app.kilya.ui.components.KilyaWordmark
import app.kilya.ui.components.MessageKind
import app.kilya.ui.theme.InkMuted
import app.kilya.ui.theme.KilyaTheme

/*
 * Kimlik ekranları (Aşama 3). Mantık ViewModel'lerde (AuthViewModels.kt); bu dosya
 * yalnızca çizer. Google ile giriş (İş 3.5) Google kimlik bilgileri (İş 0.3) gelene
 * kadar gösterilmiyor.
 */

// ---------------------------------------------------------------- 01 Karşılama

@Composable
fun WelcomeScreen(
    onNavigate: (AuthNavigation) -> Unit,
    onSignUp: () -> Unit,
    onLogIn: () -> Unit,
    viewModel: WelcomeViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    CollectNavigation(viewModel, onNavigate)
    WelcomeContent(state, onSignUp, viewModel::continueAnonymously, onLogIn)
}

@Composable
private fun WelcomeContent(state: WelcomeState, onSignUp: () -> Unit, onAnonymous: () -> Unit, onLogIn: () -> Unit) {
    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Spacer(Modifier.height(72.dp))
        // Tasarımdaki logo görseli henüz yok; logo yazısı ve slogan kartı
        Box(
            modifier = Modifier
                .fillMaxWidth(0.75f)
                .shadow(16.dp, MaterialTheme.shapes.extraLarge, ambientColor = InkMuted.copy(alpha = 0.2f))
                .clip(MaterialTheme.shapes.extraLarge)
                .background(MaterialTheme.colorScheme.surface)
                .padding(vertical = 56.dp),
            contentAlignment = Alignment.Center,
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                KilyaWordmark(fontSize = 40.sp)
                Spacer(Modifier.height(12.dp))
                Text(stringResource(R.string.brand_tagline), style = MaterialTheme.typography.labelSmall, letterSpacing = 2.sp)
            }
        }
        Spacer(Modifier.height(64.dp))
        Text(stringResource(R.string.welcome_title), style = MaterialTheme.typography.headlineSmall, color = InkMuted)
        Spacer(Modifier.height(8.dp))
        Text(stringResource(R.string.welcome_subtitle), style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center)
        Spacer(Modifier.height(40.dp))
        Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
            state.error?.let { KilyaMessageCard(title = it.text(), message = "", kind = MessageKind.Error) }
            KilyaPrimaryButton(stringResource(R.string.welcome_sign_up), onClick = onSignUp, enabled = !state.submitting)
            KilyaSecondaryButton(
                text = stringResource(R.string.welcome_continue_anonymous),
                onClick = onAnonymous,
                enabled = !state.submitting,
            )
        }
        KilyaLinkRow(
            prompt = stringResource(R.string.welcome_have_account),
            link = stringResource(R.string.welcome_log_in),
            onClick = onLogIn,
        )
        Spacer(Modifier.height(32.dp))
    }
}

// ---------------------------------------------------------------- Ortak form iskeleti

/** ViewModel'in tek seferlik gezinme olaylarını NavHost'a iletir. */
@Composable
internal fun CollectNavigation(viewModel: AuthFormViewModel, onNavigate: (AuthNavigation) -> Unit) {
    val current by rememberUpdatedState(onNavigate)
    LaunchedEffect(viewModel) { viewModel.navigation.collect { current(it) } }
}

@Composable
private fun AuthForm(
    title: String,
    onClose: () -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .imePadding()
            .verticalScroll(rememberScrollState()),
    ) {
        KilyaTopBar(onClose = onClose)
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            KilyaScreenTitle(title)
            Spacer(Modifier.height(8.dp))
            content()
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun EmailField(value: String, onValueChange: (String) -> Unit, error: String?, imeAction: ImeAction = ImeAction.Next) =
    KilyaTextField(
        value = value,
        onValueChange = onValueChange,
        label = stringResource(R.string.auth_email_label),
        placeholder = stringResource(R.string.auth_email_hint),
        required = true,
        error = error,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email, imeAction = imeAction, autoCorrectEnabled = false),
    )

@Composable
private fun PasswordField(
    value: String,
    onValueChange: (String) -> Unit,
    error: String?,
    onDone: () -> Unit,
    label: String = stringResource(R.string.auth_password_label),
    helper: String? = null,
) = KilyaTextField(
    value = value,
    onValueChange = onValueChange,
    label = label,
    placeholder = stringResource(R.string.auth_password_hint),
    required = true,
    isPassword = true,
    helper = helper,
    error = error,
    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
    keyboardActions = KeyboardActions(onDone = { onDone() }),
)

@Composable
private fun FormErrorCard(error: FormError?) {
    error?.let { KilyaMessageCard(title = it.text(), message = "", kind = MessageKind.Error) }
}

// ---------------------------------------------------------------- 02 Kayıt / hesap oluşturma

@Composable
fun RegisterScreen(
    onNavigate: (AuthNavigation) -> Unit,
    onClose: () -> Unit,
    onLogIn: () -> Unit,
    viewModel: RegisterViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    CollectNavigation(viewModel, onNavigate)
    RegisterContent(state, viewModel::onEmail, viewModel::onPassword, viewModel::submit, onClose, onLogIn)
}

@Composable
private fun RegisterContent(
    state: RegisterState,
    onEmail: (String) -> Unit,
    onPassword: (String) -> Unit,
    onSubmit: () -> Unit,
    onClose: () -> Unit,
    onLogIn: () -> Unit,
) {
    AuthForm(
        title = stringResource(if (state.upgrade) R.string.upgrade_title else R.string.title_register),
        onClose = onClose,
    ) {
        if (state.upgrade) Text(stringResource(R.string.upgrade_body), style = MaterialTheme.typography.bodyMedium)
        EmailField(state.email, onEmail, state.emailError?.text())
        PasswordField(
            value = state.password,
            onValueChange = onPassword,
            error = state.passwordError?.text(),
            onDone = onSubmit,
            helper = stringResource(R.string.auth_password_helper),
        )
        FormErrorCard(state.error)
        KilyaPrimaryButton(
            text = stringResource(if (state.upgrade) R.string.upgrade_button else R.string.register_button),
            onClick = onSubmit,
            loading = state.submitting,
        )
        if (!state.upgrade) {
            KilyaLinkRow(stringResource(R.string.welcome_have_account), stringResource(R.string.welcome_log_in), onLogIn)
        }
    }
}

// ---------------------------------------------------------------- 03 Oturum açma

@Composable
fun LoginScreen(
    onNavigate: (AuthNavigation) -> Unit,
    onClose: () -> Unit,
    onForgot: (email: String) -> Unit,
    onSignUp: () -> Unit,
    viewModel: LoginViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    CollectNavigation(viewModel, onNavigate)
    LoginContent(state, viewModel::onEmail, viewModel::onPassword, viewModel::submit, onClose, { onForgot(state.email.trim()) }, onSignUp)
}

@Composable
private fun LoginContent(
    state: LoginState,
    onEmail: (String) -> Unit,
    onPassword: (String) -> Unit,
    onSubmit: () -> Unit,
    onClose: () -> Unit,
    onForgot: () -> Unit,
    onSignUp: () -> Unit,
) {
    AuthForm(title = stringResource(R.string.title_login), onClose = onClose) {
        if (state.passwordChanged) {
            KilyaMessageCard(
                title = stringResource(R.string.login_password_changed_title),
                message = stringResource(R.string.login_password_changed),
                kind = MessageKind.Empty,
            )
        }
        EmailField(state.email, onEmail, state.emailError?.text())
        PasswordField(state.password, onPassword, state.passwordError?.text(), onDone = onSubmit)
        FormErrorCard(state.error)
        KilyaPrimaryButton(stringResource(R.string.login_button), onClick = onSubmit, loading = state.submitting)
        KilyaLinkRow(stringResource(R.string.login_forgot_prompt), stringResource(R.string.login_forgot_link), onForgot)
        KilyaLinkRow(stringResource(R.string.login_no_account_prompt), stringResource(R.string.register_button), onSignUp)
    }
}

// ---------------------------------------------------------------- Parolamı unuttum

@Composable
fun ForgotPasswordScreen(
    onNavigate: (AuthNavigation) -> Unit,
    onClose: () -> Unit,
    viewModel: ForgotPasswordViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    CollectNavigation(viewModel, onNavigate)
    AuthForm(title = stringResource(R.string.title_forgot), onClose = onClose) {
        Text(stringResource(R.string.forgot_body), style = MaterialTheme.typography.bodyMedium)
        EmailField(state.email, viewModel::onEmail, state.emailError?.text(), imeAction = ImeAction.Done)
        FormErrorCard(state.error)
        KilyaPrimaryButton(stringResource(R.string.forgot_button), onClick = viewModel::submit, loading = state.submitting)
    }
}

// ---------------------------------------------------------------- Yeni parola belirle

@Composable
fun ResetPasswordScreen(
    onNavigate: (AuthNavigation) -> Unit,
    onClose: () -> Unit,
    onResend: () -> Unit,
    viewModel: ResetPasswordViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    CollectNavigation(viewModel, onNavigate)
    AuthForm(title = stringResource(R.string.title_reset), onClose = onClose) {
        Text(stringResource(R.string.reset_body), style = MaterialTheme.typography.bodyMedium)
        EmailField(state.email, viewModel::onEmail, state.emailError?.text())
        KilyaTextField(
            value = state.code,
            onValueChange = viewModel::onCode,
            label = stringResource(R.string.reset_code_label),
            placeholder = stringResource(R.string.reset_code_hint),
            required = true,
            error = state.codeError?.text(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword, imeAction = ImeAction.Next),
        )
        PasswordField(
            value = state.password,
            onValueChange = viewModel::onPassword,
            error = state.passwordError?.text(),
            onDone = viewModel::submit,
            label = stringResource(R.string.reset_new_password_label),
            helper = stringResource(R.string.auth_password_helper),
        )
        FormErrorCard(state.error)
        KilyaPrimaryButton(stringResource(R.string.reset_button), onClick = viewModel::submit, loading = state.submitting)
        KilyaLinkRow(stringResource(R.string.reset_resend_prompt), stringResource(R.string.reset_resend_link), onResend)
    }
}

// ---------------------------------------------------------------- Önizlemeler

@Preview(showBackground = true, backgroundColor = 0xFFF5F7FA, widthDp = 360, heightDp = 780)
@Composable
private fun WelcomePreview() {
    KilyaTheme { WelcomeContent(WelcomeState(), {}, {}, {}) }
}

@Preview(showBackground = true, backgroundColor = 0xFFF5F7FA, widthDp = 360, heightDp = 780)
@Composable
private fun LoginErrorPreview() {
    KilyaTheme {
        LoginContent(LoginState(email = "ayse@example.com", password = "x", error = FormError.WrongCredentials), {}, {}, {}, {}, {}, {})
    }
}

@Preview(showBackground = true, backgroundColor = 0xFFF5F7FA, widthDp = 360, heightDp = 780)
@Composable
private fun RegisterPreview() {
    KilyaTheme { RegisterContent(RegisterState(email = "ayse", emailError = app.kilya.domain.model.FieldError.INVALID_EMAIL), {}, {}, {}, {}, {}) }
}
