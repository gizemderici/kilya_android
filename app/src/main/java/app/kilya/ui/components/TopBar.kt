package app.kilya.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.kilya.R
import app.kilya.ui.theme.KilyaBlue
import app.kilya.ui.theme.KilyaGreen
import app.kilya.ui.theme.Poppins

/** Harf aralıklı, maviden yeşile "KILYA" yazısı. */
@Composable
fun KilyaWordmark(modifier: Modifier = Modifier, fontSize: TextUnit = 26.sp) {
    Text(
        text = "KILYA",
        modifier = modifier,
        style = TextStyle(
            fontFamily = Poppins,
            fontWeight = FontWeight.Normal,
            fontSize = fontSize,
            letterSpacing = fontSize * 0.45f,
            brush = Brush.horizontalGradient(listOf(KilyaBlue, KilyaGreen)),
        ),
    )
}

/**
 * Ekranların üst satırı: solda logo yazısı, sağda isteğe bağlı kapatma düğmesi.
 * Ekran başlığı bu çubuğun altında, ekranın kendisinde durur ([KilyaScreenTitle]).
 * Bazı tasarımlarda (07 Bluetooth izni) logo yazısı yok: [showWordmark] = false.
 */
@Composable
fun KilyaTopBar(
    modifier: Modifier = Modifier,
    onClose: (() -> Unit)? = null,
    showWordmark: Boolean = true,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (showWordmark) KilyaWordmark(Modifier.weight(1f)) else Spacer(Modifier.weight(1f))
        if (onClose != null) {
            IconButton(
                onClick = onClose,
                modifier = Modifier
                    .size(40.dp)
                    .clip(MaterialTheme.shapes.small)
                    .background(KilyaBlue.copy(alpha = 0.85f)),
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_close),
                    contentDescription = stringResource(R.string.action_close),
                    tint = Color.White,
                )
            }
        }
    }
}

/** Ekran başlığı ("Oturum aç", "Hedefin ne?"); erişilebilirlikte başlık olarak işaretli. */
@Composable
fun KilyaScreenTitle(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        style = MaterialTheme.typography.headlineMedium,
        modifier = modifier.semantics { heading() },
    )
}
