package app.kilya.ui.auth

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import app.kilya.R
import app.kilya.domain.model.FieldError
import app.kilya.ui.components.userMessage

@Composable
fun FieldError.text(): String = stringResource(
    when (this) {
        FieldError.REQUIRED -> R.string.field_error_required
        FieldError.INVALID_EMAIL -> R.string.field_error_invalid_email
        FieldError.PASSWORD_TOO_SHORT -> R.string.field_error_password_too_short
        FieldError.PASSWORD_TOO_LONG -> R.string.field_error_password_too_long
        FieldError.INVALID_CODE -> R.string.field_error_invalid_code
    },
)

@Composable
fun FormError.text(): String = when (this) {
    FormError.WrongCredentials -> stringResource(R.string.form_error_wrong_credentials)
    FormError.EmailTaken -> stringResource(R.string.form_error_email_taken)
    is FormError.Server -> message
    is FormError.App -> error.userMessage()
}
