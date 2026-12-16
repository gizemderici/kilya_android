package app.kilya.ui.device

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import app.kilya.R
import app.kilya.ui.components.KilyaPrimaryButton
import app.kilya.ui.components.KilyaScreenTitle
import app.kilya.ui.components.KilyaSecondaryButton
import app.kilya.ui.components.KilyaTopBar
import app.kilya.ui.theme.InkMuted
import app.kilya.ui.theme.KilyaTheme
import app.kilya.ui.theme.Success
import app.kilya.ui.theme.Warning

/**
 * Kurulumun son adımı (İş 14.4): telefon uygulamayı durdurursa izlemenin geri
 * gelebilmesi için gereken ayarlar. Yalnızca eksik bir ayar varken gösterilir
 * ([BackgroundSettings.needsSetup]); geçilebilir, ayarlar profilde de var.
 */
@Composable
fun BackgroundSetupScreen(onDone: () -> Unit) {
    val context = LocalContext.current
    var battery by remember { mutableStateOf(BackgroundSettings.isBatteryExempt(context)) }
    var autostart by remember { mutableStateOf(BackgroundSettings.miuiAutostart(context)) }
    // Ayarlardan dönünce durumu yenile
    LifecycleResumeEffect(Unit) {
        battery = BackgroundSettings.isBatteryExempt(context)
        autostart = BackgroundSettings.miuiAutostart(context)
        onPauseOrDispose { }
    }
    BackgroundSetupContent(
        showAutostart = BackgroundSettings.isXiaomi,
        autostart = autostart,
        battery = battery,
        onAutostart = { BackgroundSettings.openAutostart(context) },
        onBattery = { BackgroundSettings.openBatterySettings(context) },
        onDone = onDone,
    )
}

/** Arayüz testleri ve önizleme için durumdan bağımsız. [autostart] `null`: okunamadı. */
@Composable
internal fun BackgroundSetupContent(
    showAutostart: Boolean,
    autostart: Boolean?,
    battery: Boolean,
    onAutostart: () -> Unit,
    onBattery: () -> Unit,
    onDone: () -> Unit,
) {
    val allSet = battery && (!showAutostart || autostart == true)
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        KilyaTopBar()
        Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Column {
                KilyaScreenTitle(stringResource(R.string.background_setup_title))
                Text(stringResource(R.string.background_setup_body), style = MaterialTheme.typography.bodyMedium, color = InkMuted)
            }
            if (showAutostart) {
                SettingCard(R.string.background_setup_autostart, R.string.background_setup_autostart_body, autostart, onAutostart)
            }
            SettingCard(R.string.background_setup_battery, R.string.background_setup_battery_body, battery, onBattery)
            Spacer(Modifier.height(8.dp))
            KilyaPrimaryButton(stringResource(R.string.action_continue), onClick = onDone)
            if (!allSet) KilyaSecondaryButton(stringResource(R.string.background_setup_later), onClick = onDone)
            Spacer(Modifier.height(16.dp))
        }
    }
}

@Composable
private fun SettingCard(title: Int, body: Int, done: Boolean?, onOpen: () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(title), style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                if (done == true) {
                    Icon(painterResource(R.drawable.ic_check_circle), contentDescription = null, tint = Success)
                    Spacer(Modifier.width(4.dp))
                    Text(stringResource(R.string.background_setup_done), style = MaterialTheme.typography.labelLarge, color = Success)
                } else if (done == false) {
                    Text(stringResource(R.string.background_setup_off), style = MaterialTheme.typography.labelLarge, color = Warning)
                }
            }
            Text(stringResource(body), style = MaterialTheme.typography.bodySmall, color = InkMuted)
            if (done != true) {
                TextButton(onClick = onOpen) { Text(stringResource(R.string.background_setup_open)) }
            }
        }
    }
}

@Preview(showBackground = true)
@Composable
private fun BackgroundSetupPreview() {
    KilyaTheme { BackgroundSetupContent(showAutostart = true, autostart = false, battery = true, onAutostart = {}, onBattery = {}, onDone = {}) }
}
