package app.kilya.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import app.kilya.R
import app.kilya.ui.theme.KilyaTheme

/**
 * Ortak bileşenlerin vitrini; yalnızca Android Studio önizlemesi için.
 * Bileşenleri tasarımla yan yana karşılaştırmak için buradaki @Preview'ları aç.
 */
@Composable
fun ComponentGallery(modifier: Modifier = Modifier) {
    var email by rememberSaveable { mutableStateOf("") }
    var password by rememberSaveable { mutableStateOf("") }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
    ) {
        KilyaTopBar(onClose = {})
        Column(
            modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            KilyaScreenTitle(stringResource(R.string.welcome_title))
            Text(stringResource(R.string.welcome_subtitle), style = MaterialTheme.typography.bodyMedium)

            KilyaPrimaryButton(stringResource(R.string.welcome_sign_up), onClick = {})
            KilyaSecondaryButton(stringResource(R.string.welcome_continue_anonymous), onClick = {})
            KilyaLinkRow(
                prompt = stringResource(R.string.welcome_have_account),
                link = stringResource(R.string.welcome_log_in),
                onClick = {},
            )

            KilyaTextField(
                value = email,
                onValueChange = { email = it },
                label = stringResource(R.string.auth_email_label),
                placeholder = stringResource(R.string.auth_email_hint),
                required = true,
            )
            KilyaTextField(
                value = password,
                onValueChange = { password = it },
                label = stringResource(R.string.auth_password_label),
                placeholder = stringResource(R.string.auth_password_hint),
                required = true,
                isPassword = true,
                helper = stringResource(R.string.auth_password_helper),
                error = if (password.isNotEmpty() && password.length < 8) {
                    stringResource(R.string.auth_password_helper)
                } else {
                    null
                },
            )
            KilyaPrimaryButton(stringResource(R.string.action_continue), onClick = {}, loading = true)
            KilyaPrimaryButton(stringResource(R.string.action_continue), onClick = {}, enabled = false)
            KilyaOrDivider()
            KilyaSecondaryButton(stringResource(R.string.auth_sign_in_google), onClick = {})

            KilyaMessageCard(
                title = stringResource(R.string.error_network_title),
                message = stringResource(R.string.error_network_message),
                actionLabel = stringResource(R.string.action_retry),
                onAction = {},
            )
            KilyaMessageCard(
                title = stringResource(R.string.empty_title),
                message = stringResource(R.string.empty_message),
                kind = MessageKind.Empty,
            )
            KilyaLoading(Modifier.height(80.dp))
        }
    }
}

@Preview(showBackground = true, backgroundColor = 0xFFF5F7FA, widthDp = 360, heightDp = 1400)
@Composable
private fun ComponentGalleryPreview() {
    KilyaTheme { ComponentGallery() }
}

@Preview(showBackground = true, backgroundColor = 0xFFF5F7FA, widthDp = 360)
@Composable
private fun ButtonsPreview() {
    KilyaTheme {
        Column(Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            KilyaPrimaryButton(stringResource(R.string.welcome_sign_up), onClick = {})
            KilyaSecondaryButton(stringResource(R.string.welcome_continue_anonymous), onClick = {})
        }
    }
}

@Preview(showBackground = true, backgroundColor = 0xFFF5F7FA, widthDp = 360)
@Composable
private fun TextFieldErrorPreview() {
    KilyaTheme {
        Column(Modifier.padding(24.dp)) {
            KilyaTextField(
                value = "1234",
                onValueChange = {},
                label = stringResource(R.string.auth_password_label),
                required = true,
                isPassword = true,
                error = stringResource(R.string.auth_password_helper),
            )
        }
    }
}
