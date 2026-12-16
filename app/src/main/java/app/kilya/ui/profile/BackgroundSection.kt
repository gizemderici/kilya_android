package app.kilya.ui.profile

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import app.kilya.R
import app.kilya.ui.device.BackgroundSettings
import app.kilya.ui.theme.InkMuted
import app.kilya.ui.theme.Success
import app.kilya.ui.theme.Warning

/**
 * Arka planda çalışma (İş 7.5): pil optimizasyonu açıksa Android (Doze) ve bazı
 * üreticiler izlemeyi durdurabilir. Durum gösterilir, ayar açılır; Xiaomi'de
 * otomatik başlatma da. Doğrudan muafiyet isteği (REQUEST_IGNORE_BATTERY_OPTIMIZATIONS)
 * Play politikası gereği kullanılmıyor.
 */
@Composable
internal fun BackgroundStatus() {
    val context = LocalContext.current
    var exempt by remember { mutableStateOf(BackgroundSettings.isBatteryExempt(context)) }
    var autostart by remember { mutableStateOf(BackgroundSettings.miuiAutostart(context)) }
    // Ayarlardan dönünce yeniden oku
    LifecycleResumeEffect(Unit) {
        exempt = BackgroundSettings.isBatteryExempt(context)
        autostart = BackgroundSettings.miuiAutostart(context)
        onPauseOrDispose { }
    }
    Column(Modifier.padding(vertical = 8.dp)) {
        Text(
            stringResource(if (exempt) R.string.background_ok else R.string.background_restricted),
            style = MaterialTheme.typography.bodyMedium,
            color = if (exempt) Success else Warning,
        )
        if (!exempt) {
            Text(stringResource(R.string.background_restricted_body), style = MaterialTheme.typography.bodySmall, color = InkMuted)
            TextButton(onClick = { BackgroundSettings.openBatterySettings(context) }) { Text(stringResource(R.string.background_open_settings)) }
        }
        BackgroundSettings.manufacturerHint()?.let {
            Text(stringResource(it), style = MaterialTheme.typography.bodySmall, color = InkMuted, modifier = Modifier.padding(top = 4.dp))
        }
        // Xiaomi: otomatik başlatma kapalıyken çöken izleme servisi geri gelmiyor (İş 14.4)
        if (BackgroundSettings.isXiaomi && autostart != true) {
            TextButton(onClick = { BackgroundSettings.openAutostart(context) }) { Text(stringResource(R.string.background_open_autostart)) }
        }
    }
}
