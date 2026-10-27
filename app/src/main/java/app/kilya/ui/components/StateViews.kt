package app.kilya.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.kilya.R
import app.kilya.ui.theme.Error
import app.kilya.ui.theme.ErrorContainer
import app.kilya.ui.theme.KilyaBlue
import app.kilya.ui.theme.SurfaceTint

/** Tam ekran yükleniyor göstergesi. */
@Composable
fun KilyaLoading(modifier: Modifier = Modifier) {
    val description = stringResource(R.string.loading)
    Box(
        modifier = modifier
            .fillMaxSize()
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        CircularProgressIndicator(color = KilyaBlue)
    }
}

enum class MessageKind { Error, Empty }

/**
 * Hata ya da boş durum kartı. Kullanıcıya her zaman bir sonraki adımı
 * göstermek için [actionLabel] ve [onAction] verilmesi önerilir.
 */
@Composable
fun KilyaMessageCard(
    title: String,
    message: String,
    modifier: Modifier = Modifier,
    kind: MessageKind = MessageKind.Error,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
) {
    val container = if (kind == MessageKind.Error) ErrorContainer else SurfaceTint
    val accent = if (kind == MessageKind.Error) Error else KilyaBlue
    val icon = if (kind == MessageKind.Error) R.drawable.ic_error_outline else R.drawable.ic_info_outline

    Card(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = container),
    ) {
        Row(
            modifier = Modifier.padding(16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(painterResource(icon), contentDescription = null, tint = accent, modifier = Modifier.size(24.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(title, style = MaterialTheme.typography.titleSmall)
                if (message.isNotEmpty()) Text(message, style = MaterialTheme.typography.bodyMedium)
                if (actionLabel != null && onAction != null) {
                    TextButton(onClick = onAction, modifier = Modifier.align(Alignment.End)) {
                        Text(actionLabel, style = MaterialTheme.typography.labelLarge, color = accent)
                    }
                }
            }
        }
    }
}
