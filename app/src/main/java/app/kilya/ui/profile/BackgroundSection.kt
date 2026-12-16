package app.kilya.ui.profile

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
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
import app.kilya.ui.theme.InkMuted
import app.kilya.ui.theme.Success
import app.kilya.ui.theme.Warning

/**
 * Arka planda çalışma (İş 7.5): pil optimizasyonu açıksa Android (Doze) ve bazı
 * üreticiler izlemeyi durdurabilir. Durum gösterilir, ayar listesi açılır; bazı
 * üreticiler için ayrıca otomatik başlatma notu. Doğrudan muafiyet isteği
 * (REQUEST_IGNORE_BATTERY_OPTIMIZATIONS) Play politikası gereği kullanılmıyor.
 */
@Composable
internal fun BackgroundStatus() {
    val context = LocalContext.current
    var exempt by remember { mutableStateOf(isIgnoringBatteryOptimizations(context)) }
    // Ayarlardan dönünce yeniden oku
    LifecycleResumeEffect(Unit) {
        exempt = isIgnoringBatteryOptimizations(context)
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
            TextButton(onClick = { openBatterySettings(context) }) { Text(stringResource(R.string.background_open_settings)) }
        }
        manufacturerHint()?.let {
            Text(stringResource(it), style = MaterialTheme.typography.bodySmall, color = InkMuted, modifier = Modifier.padding(top = 4.dp))
        }
        // Xiaomi: otomatik başlatma kapalıyken çöken izleme servisi geri gelmiyor (İş 14.4)
        if (isXiaomi()) {
            TextButton(onClick = { openXiaomiAutostart(context) }) { Text(stringResource(R.string.background_open_autostart)) }
        }
    }
}

private fun isIgnoringBatteryOptimizations(context: Context): Boolean =
    context.getSystemService(PowerManager::class.java)?.isIgnoringBatteryOptimizations(context.packageName) == true

private fun openBatterySettings(context: Context) {
    // Xiaomi'de genel liste telefonun pil modlarını açıyor ("Uygulamaları uyut",
    // "Pilden tasarruf et"); Kilya'nın "Pil tasarrufu → Kısıtlama yok" ayarı uygulama sayfasında
    if (isXiaomi()) {
        context.startActivity(appDetails(context))
        return
    }
    val intent = Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    try {
        context.startActivity(intent)
    } catch (_: ActivityNotFoundException) {
        context.startActivity(Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}

private fun isXiaomi() = Build.MANUFACTURER.lowercase() in setOf("xiaomi", "redmi", "poco")

/**
 * MIUI'nin otomatik başlatma listesi; bulunamazsa uygulamanın ayar sayfası (MIUI
 * orada da "Otomatik başlatma" anahtarını gösteriyor).
 */
private fun openXiaomiAutostart(context: Context) {
    val autostart = Intent().setClassName("com.miui.securitycenter", "com.miui.permcenter.autostart.AutoStartManagementActivity")
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    try {
        context.startActivity(autostart)
    } catch (_: ActivityNotFoundException) {
        context.startActivity(appDetails(context))
    } catch (_: SecurityException) {
        context.startActivity(appDetails(context))
    }
}

private fun appDetails(context: Context) =
    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

/** Uygulamaları kendi kurallarıyla kapatan üreticiler için ek yönerge. */
private fun manufacturerHint(): Int? = when (Build.MANUFACTURER.lowercase()) {
    "xiaomi", "redmi", "poco" -> R.string.background_hint_xiaomi
    "huawei", "honor" -> R.string.background_hint_huawei
    "samsung" -> R.string.background_hint_samsung
    "oppo", "realme", "oneplus", "vivo" -> R.string.background_hint_oppo
    else -> null
}
