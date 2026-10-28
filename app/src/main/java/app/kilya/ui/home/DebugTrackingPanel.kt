package app.kilya.ui.home

import android.Manifest
import android.content.Context
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import app.kilya.data.ble.BleClient
import app.kilya.data.ble.BleConnectionState
import app.kilya.data.ble.BleResult
import app.kilya.data.ble.CalibrationEvent
import app.kilya.data.ble.fake.FakeBleDevice
import app.kilya.data.ble.fake.Scenario
import app.kilya.data.local.PostureStore
import app.kilya.data.session.Session
import app.kilya.data.session.SessionManager
import app.kilya.data.sync.SyncScheduler
import app.kilya.data.tracking.KilyaForegroundService
import app.kilya.data.tracking.TrackingController
import app.kilya.data.tracking.TrackingTarget
import app.kilya.domain.model.AppResult
import app.kilya.domain.repository.DeviceRepository
import app.kilya.ui.components.KilyaSecondaryButton
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/*
 * YALNIZCA DEBUG: cihaz kurulumu (Aşama 6) gelene kadar izleme zincirini
 * emülatörde sahte cihazla uçtan uca denemek için. Sahte cihazı sunucuya
 * kaydeder, kalibre eder ve ön plan servisini başlatır. Aşama 6'da kaldırılır.
 * Metinler bilerek strings.xml'de değil.
 */

@HiltViewModel
class DebugTrackingViewModel @Inject constructor(
    private val ble: BleClient,
    private val devices: DeviceRepository,
    private val session: SessionManager,
    private val store: PostureStore,
    private val scheduler: SyncScheduler,
    controller: TrackingController,
) : ViewModel() {
    private val _status = MutableStateFlow("")
    val status: StateFlow<String> = _status.asStateFlow()
    val tracking = controller.state
    val bleState = ble.state

    private val fake get() = ble as? FakeBleDevice

    fun start(context: Context, scenario: Scenario) = viewModelScope.launch {
        val fake = fake ?: return@launch run { _status.value = "Sahte cihaz bağlı değil" }
        val user = (session.session.value as? Session.SignedIn)?.user ?: return@launch run { _status.value = "Oturum yok" }
        _status.value = "Bağlanıyor…"
        if (ble.state.value !is BleConnectionState.Connected && ble.state.value !is BleConnectionState.Streaming) {
            (ble.connect(FakeBleDevice.ADDRESS) as? BleResult.Err)?.let { _status.value = "Bağlanamadı: ${it.error}"; return@launch }
        }
        // Donanım kimliği sunucuda tekil: her kullanıcıya ayrı sahte kimlik
        val device = when (val r = devices.pair("FAKE-${user.id}", FakeBleDevice.NAME, FakeBleDevice.FIRMWARE, 1)) {
            is AppResult.Ok -> r.value
            is AppResult.Err -> { _status.value = "Kayıt hatası: ${r.error}"; return@launch }
        }
        if (!fake.calibrated) {
            _status.value = "Kalibre ediliyor…"
            fake.scenario = Scenario.good()
            ble.startCalibration()
            val done = withTimeoutOrNull(10_000) { ble.calibrationEvents.filterIsInstance<CalibrationEvent.Done>().first() }
            if (done == null || !fake.calibrated) { _status.value = "Kalibrasyon olmadı: $done"; return@launch }
        }
        fake.scenario = scenario
        KilyaForegroundService.start(context, TrackingTarget(device.id, FakeBleDevice.ADDRESS))
        _status.value = "İzleniyor: ${device.id}"
    }

    fun linkLoss() = viewModelScope.launch { fake?.simulateLinkLoss() }

    fun stop(context: Context) = KilyaForegroundService.stop(context)

    fun refreshPending() = viewModelScope.launch {
        _status.value = "Bekleyen dakika: ${store.pendingCounts().values.sum()}"
    }

    fun syncNow() {
        scheduler.syncNow()
        _status.value = "Senkron istendi"
    }
}

@Composable
fun DebugTrackingPanel(modifier: Modifier = Modifier, viewModel: DebugTrackingViewModel = hiltViewModel()) {
    val context = LocalContext.current
    val status by viewModel.status.collectAsStateWithLifecycle()
    val tracking by viewModel.tracking.collectAsStateWithLifecycle()
    val ble by viewModel.bleState.collectAsStateWithLifecycle()
    // Android 13+: kalıcı bildirim izni; verilmese de servis çalışır, bildirim görünmez
    val notificationPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }

    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Debug: sahte cihaz", style = MaterialTheme.typography.titleSmall)
        Text("İzleme: ${tracking::class.simpleName} · BLE: ${ble::class.simpleName}", style = MaterialTheme.typography.bodySmall)
        if (status.isNotEmpty()) Text(status, style = MaterialTheme.typography.bodySmall)
        KilyaSecondaryButton("Sahte cihazla izlemeyi başlat", onClick = {
            if (Build.VERSION.SDK_INT >= 33) notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
            viewModel.start(context, Scenario.mixed())
        })
        KilyaSecondaryButton("Bağlantı kopmasını taklit et", onClick = viewModel::linkLoss)
        KilyaSecondaryButton("İzlemeyi durdur", onClick = { viewModel.stop(context) })
        KilyaSecondaryButton("Bekleyen dakikalar", onClick = viewModel::refreshPending)
        KilyaSecondaryButton("Şimdi senkronla", onClick = viewModel::syncNow)
    }
}
