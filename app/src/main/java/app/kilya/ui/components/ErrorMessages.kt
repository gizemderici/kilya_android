package app.kilya.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import app.kilya.R
import app.kilya.domain.model.AppError

/**
 * [AppError]'ın kullanıcıya gösterilecek Türkçe metni. Ekranlara özgü durumlar
 * (ör. kayıtta 409 = "Bu e-posta zaten kayıtlı") ilgili ekranda ayrıca ele alınır;
 * bu metinler genel karşılıklardır.
 */
@Composable
fun AppError.userMessage(): String = when (this) {
    is AppError.Validation -> messages.firstOrNull() ?: stringResource(R.string.error_validation)
    AppError.Unauthorized -> stringResource(R.string.error_unauthorized)
    AppError.ConsentRequired -> stringResource(R.string.error_consent_required)
    AppError.NotFound -> stringResource(R.string.error_not_found)
    AppError.Conflict -> stringResource(R.string.error_conflict)
    AppError.TooLarge -> stringResource(R.string.error_generic_message)
    is AppError.RateLimited -> retryAfterSeconds?.let {
        pluralStringResource(R.plurals.error_rate_limited_seconds, it.toInt(), it.toInt())
    } ?: stringResource(R.string.error_rate_limited)
    is AppError.Server -> stringResource(R.string.error_server)
    AppError.Network -> stringResource(R.string.error_network_message)
    is AppError.Unknown -> stringResource(R.string.error_generic_message)
}
