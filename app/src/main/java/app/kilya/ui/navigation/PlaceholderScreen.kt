package app.kilya.ui.navigation

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.kilya.R
import app.kilya.ui.components.KilyaPrimaryButton
import app.kilya.ui.components.KilyaScreenTitle
import app.kilya.ui.components.KilyaSecondaryButton
import app.kilya.ui.components.KilyaTopBar

/** Yer tutucu ekrandaki bir adım: etiket ve dokununca yapılacak geçiş. */
data class PlaceholderAction(@param:StringRes val label: Int, val onClick: () -> Unit)

/**
 * Geçici ekran: başlık ve akışın sonraki adımlarına giden düğmeler. Her ekran
 * kendi aşamasında gerçeğiyle değiştirilir. İlk eylem birincil, diğerleri
 * ikincil buton olarak çizilir.
 */
@Composable
fun PlaceholderScreen(
    @StringRes title: Int,
    actions: List<PlaceholderAction>,
    modifier: Modifier = Modifier,
    onClose: (() -> Unit)? = null,
    extra: (@Composable () -> Unit)? = null,
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
    ) {
        KilyaTopBar(onClose = onClose)
        Column(
            modifier = Modifier.padding(horizontal = 24.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            KilyaScreenTitle(stringResource(title))
            Text(stringResource(R.string.placeholder_message), style = MaterialTheme.typography.bodyMedium)
            actions.forEachIndexed { index, action ->
                if (index == 0) {
                    KilyaPrimaryButton(stringResource(action.label), onClick = action.onClick)
                } else {
                    KilyaSecondaryButton(stringResource(action.label), onClick = action.onClick)
                }
            }
            extra?.invoke()
        }
    }
}
