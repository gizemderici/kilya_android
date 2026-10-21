package app.kilya.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import app.kilya.R
import app.kilya.ui.theme.BrandGradient
import app.kilya.ui.theme.InkMuted
import app.kilya.ui.theme.KilyaBlue
import app.kilya.ui.theme.SurfaceTint

private val ButtonHeight = 52.dp

/**
 * Maviden yeşile geçişli ana buton ("Kayıt ol", "Devam et", "İzin ver").
 * [loading] açıkken dokunuş kabul edilmez; çift gönderimi önler.
 */
@Composable
fun KilyaPrimaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    loading: Boolean = false,
) {
    val shape = MaterialTheme.shapes.medium
    val active = enabled && !loading
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(ButtonHeight)
            .shadow(if (active) 8.dp else 0.dp, shape, spotColor = KilyaBlue.copy(alpha = 0.35f))
            .clip(shape)
            .alpha(if (enabled) 1f else 0.45f)
            .background(BrandGradient)
            .clickable(enabled = active, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        if (loading) {
            CircularProgressIndicator(
                modifier = Modifier.size(22.dp),
                color = Color.White,
                strokeWidth = 2.5.dp,
            )
        } else {
            Text(text, style = MaterialTheme.typography.labelLarge, color = Color.White)
        }
    }
}

/**
 * Geçişli kenarlı ikincil buton ("Hesapsız devam et", "Google ile giriş yap").
 * [leadingIcon] örneğin Google logosu için.
 */
@Composable
fun KilyaSecondaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    leadingIcon: (@Composable () -> Unit)? = null,
) {
    val shape = MaterialTheme.shapes.medium
    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(ButtonHeight)
            .clip(shape)
            .alpha(if (enabled) 1f else 0.45f)
            .background(SurfaceTint)
            .border(1.dp, BrandGradient, shape)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (leadingIcon != null) {
            leadingIcon()
            Spacer(Modifier.width(12.dp))
        }
        Text(text, style = MaterialTheme.typography.labelLarge, color = KilyaBlue)
    }
}

/** "Zaten hesabın var mı? Giriş yap" biçimindeki satır; yalnızca bağlantı tıklanır. */
@Composable
fun KilyaLinkRow(
    prompt: String,
    link: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(prompt, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onBackground)
        Text(
            text = link,
            style = MaterialTheme.typography.labelMedium,
            color = KilyaBlue,
            modifier = Modifier
                .clip(MaterialTheme.shapes.extraSmall)
                .clickable(role = Role.Button, onClick = onClick)
                .padding(horizontal = 4.dp, vertical = 12.dp),
        )
    }
}

/** Form ile alternatif giriş yolları arasındaki "—— veya ——" çizgisi. */
@Composable
fun KilyaOrDivider(modifier: Modifier = Modifier) {
    Row(modifier = modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        HorizontalDivider(Modifier.weight(1f), color = MaterialTheme.colorScheme.outline)
        Text(
            text = stringResource(R.string.divider_or),
            style = MaterialTheme.typography.bodyMedium,
            color = InkMuted,
            modifier = Modifier.padding(horizontal = 16.dp),
        )
        HorizontalDivider(Modifier.weight(1f), color = MaterialTheme.colorScheme.outline)
    }
}
