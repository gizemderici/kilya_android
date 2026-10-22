package app.kilya.ui.device

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import app.kilya.R
import app.kilya.data.ble.BleEnvironment
import app.kilya.data.ble.BleReadiness
import app.kilya.ui.components.KilyaPrimaryButton
import app.kilya.ui.components.KilyaScreenTitle
import app.kilya.ui.components.KilyaSecondaryButton
import app.kilya.ui.components.KilyaTopBar
import app.kilya.ui.theme.KilyaTheme
import app.kilya.ui.theme.Ink

/**
 * 07 Bluetooth izni (İş 5.1). İzin, Bluetooth ve (Android 10–11'de) konum servisi
 * hazır olana kadar eksik olanı açıklar ve tek düğmeyle çözmeyi sunar. Kullanıcı
 * Ayarlar'dan dönünce durum yeniden okunur. Hepsi hazırsa [onReady] çağrılır.
 */
@Composable
fun PermissionsScreen(
    onReady: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val activity = LocalActivity.current
    val environment = remember { BleEnvironment(context.applicationContext) }
    var permanentlyDenied by rememberSaveable { mutableStateOf(false) }
    var readiness by remember { mutableStateOf(environment.readiness(permanentlyDenied)) }
    val refresh = { readiness = environment.readiness(permanentlyDenied) }

    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        // Reddedildi ve sistem artık gerekçe göstermiyorsa: "bir daha sorma" seçilmiş
        permanentlyDenied = result.any { (permission, granted) ->
            !granted && activity?.shouldShowRequestPermissionRationale(permission) == false
        }
        refresh()
    }
    val settingsLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { refresh() }

    LifecycleResumeEffect(Unit) {
        refresh()
        onPauseOrDispose { }
    }
    LaunchedEffect(readiness) {
        if (readiness == BleReadiness.READY) onReady()
    }

    PermissionsContent(
        readiness = readiness,
        androidBelow12 = environment.sdkInt < 31,
        onAllow = { permissionLauncher.launch(environment.requiredPermissions.toTypedArray()) },
        onOpenAppSettings = {
            settingsLauncher.launch(
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)),
            )
        },
        onTurnOnBluetooth = { settingsLauncher.launch(enableBluetoothIntent()) },
        onOpenLocationSettings = { settingsLauncher.launch(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS)) },
        onClose = onClose,
        modifier = modifier,
    )
}

/** Bu adım yalnızca izin verildikten sonra gösterilir (12+'da CONNECT izni gerekir). */
@SuppressLint("MissingPermission")
private fun enableBluetoothIntent() = Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE)

@Composable
private fun PermissionsContent(
    readiness: BleReadiness,
    androidBelow12: Boolean,
    onAllow: () -> Unit,
    onOpenAppSettings: () -> Unit,
    onTurnOnBluetooth: () -> Unit,
    onOpenLocationSettings: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val (title, body) = when (readiness) {
        BleReadiness.PERMISSION_PERMANENTLY_DENIED -> R.string.ble_permission_denied_title to R.string.ble_permission_denied_body
        BleReadiness.BLUETOOTH_OFF -> R.string.ble_off_title to R.string.ble_off_body
        BleReadiness.LOCATION_OFF -> R.string.ble_location_off_title to R.string.ble_location_off_body
        else -> R.string.title_permissions to
            if (androidBelow12) R.string.ble_permission_body_location else R.string.ble_permission_body
    }

    Column(modifier = modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        KilyaTopBar(onClose = onClose, showWordmark = false)
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Spacer(Modifier.height(48.dp))
            Icon(
                painter = painterResource(R.drawable.ic_bluetooth_searching),
                contentDescription = null,
                tint = Ink.copy(alpha = 0.8f),
                modifier = Modifier.size(160.dp),
            )
            Spacer(Modifier.height(48.dp))
            KilyaScreenTitle(stringResource(title))
            Spacer(Modifier.height(16.dp))
            Text(
                text = stringResource(body),
                style = MaterialTheme.typography.bodyLarge,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(48.dp))
            Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                when (readiness) {
                    BleReadiness.PERMISSION_PERMANENTLY_DENIED ->
                        KilyaPrimaryButton(stringResource(R.string.ble_open_settings), onClick = onOpenAppSettings)
                    BleReadiness.BLUETOOTH_OFF ->
                        KilyaPrimaryButton(stringResource(R.string.ble_turn_on), onClick = onTurnOnBluetooth)
                    BleReadiness.LOCATION_OFF ->
                        KilyaPrimaryButton(stringResource(R.string.ble_open_location_settings), onClick = onOpenLocationSettings)
                    BleReadiness.NEED_PERMISSION, BleReadiness.READY ->
                        KilyaPrimaryButton(stringResource(R.string.ble_permission_allow), onClick = onAllow)
                }
                KilyaSecondaryButton(stringResource(R.string.ble_permission_deny), onClick = onClose)
            }
            Spacer(Modifier.height(32.dp))
        }
    }
}

@Preview(showBackground = true, backgroundColor = 0xFFF5F7FA, widthDp = 360, heightDp = 760)
@Composable
private fun PermissionsPreview() {
    KilyaTheme { PermissionsContent(BleReadiness.NEED_PERMISSION, false, {}, {}, {}, {}, {}) }
}

@Preview(showBackground = true, backgroundColor = 0xFFF5F7FA, widthDp = 360, heightDp = 760)
@Composable
private fun PermissionsDeniedPreview() {
    KilyaTheme { PermissionsContent(BleReadiness.PERMISSION_PERMANENTLY_DENIED, false, {}, {}, {}, {}, {}) }
}
