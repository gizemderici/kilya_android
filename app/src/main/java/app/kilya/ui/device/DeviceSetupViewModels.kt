package app.kilya.ui.device

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.kilya.data.ble.BleClient
import app.kilya.data.ble.BleConnectionState
import app.kilya.data.ble.BleError
import app.kilya.data.ble.BleResult
import app.kilya.data.ble.CalibrationEvent
import app.kilya.data.ble.ScannedDevice
import app.kilya.data.ble.protocol.DeviceStatus
import app.kilya.data.device.DeviceManager
import app.kilya.data.device.PairOutcome
import app.kilya.domain.model.AppError
import app.kilya.domain.model.AppResult
import app.kilya.domain.model.NewCalibration
import app.kilya.domain.repository.DeviceRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.Instant
import javax.inject.Inject
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import timber.log.Timber

// ---------------------------------------------------------------- 06 Cihaz bağlantısı

sealed interface ConnectProblem {
    data object NotFound : ConnectProblem
    data object TakenByOther : ConnectProblem
    data class Ble(val error: BleError) : ConnectProblem
    data class App(val error: AppError) : ConnectProblem
}

data class DeviceConnectState(
    val scanning: Boolean = false,
    val found: List<ScannedDevice> = emptyList(),
    /** Bağlanılan cihazın adresi (sürerken). */
    val connecting: String? = null,
    val problem: ConnectProblem? = null,
)

/**
 * Cihazı bul, bağlan, hesaba kaydet (İş 6.1, tasarım 06). İzin ve Bluetooth
 * kontrolü arayüzde (izin penceresi Activity ister); ViewModel taramayla başlar.
 */
@HiltViewModel
class DeviceConnectViewModel @Inject constructor(
    private val ble: BleClient,
    private val manager: DeviceManager,
) : ViewModel() {
    private val _state = MutableStateFlow(DeviceConnectState())
    val state: StateFlow<DeviceConnectState> = _state.asStateFlow()

    private val _paired = Channel<Unit>(Channel.BUFFERED)
    /** Cihaz kaydedildi: kalibrasyona geçilir. */
    val paired: Flow<Unit> = _paired.receiveAsFlow()

    private var scanJob: Job? = null

    fun scan() {
        if (_state.value.scanning || _state.value.connecting != null) return
        _state.update { DeviceConnectState(scanning = true) }
        scanJob = viewModelScope.launch {
            ble.scan().collect { list -> _state.update { it.copy(found = list) } }
            _state.update { it.copy(scanning = false, problem = if (it.found.isEmpty()) ConnectProblem.NotFound else null) }
        }
    }

    fun connect(device: ScannedDevice) {
        if (_state.value.connecting != null) return
        scanJob?.cancel()
        _state.update { it.copy(scanning = false, connecting = device.address, problem = null) }
        viewModelScope.launch {
            val problem = when (val r = manager.pair(device)) {
                is PairOutcome.Paired -> null
                PairOutcome.TakenByOther -> ConnectProblem.TakenByOther
                is PairOutcome.BleFailed -> ConnectProblem.Ble(r.error)
                is PairOutcome.Failed -> ConnectProblem.App(r.error)
            }
            _state.update { it.copy(connecting = null, problem = problem) }
            if (problem == null) _paired.send(Unit)
        }
    }
}

// ---------------------------------------------------------------- 10 Kalibrasyon

sealed interface CalibrationProblem {
    /** Cihaz hareket algıladı (0x04). */
    data object Moving : CalibrationProblem
    data object Busy : CalibrationProblem
    data object SensorError : CalibrationProblem
    data object NotConnected : CalibrationProblem
    data object NoDevice : CalibrationProblem
    data object Timeout : CalibrationProblem
    data class DeviceStatusError(val raw: Int) : CalibrationProblem
    data class Save(val error: AppError) : CalibrationProblem
}

enum class CalibrationPhase { IDLE, RUNNING, SAVING, DONE }

data class CalibrationState(
    val setup: Boolean = false,
    val phase: CalibrationPhase = CalibrationPhase.IDLE,
    val percent: Int = 0,
    val problem: CalibrationProblem? = null,
    /** Sunucudaki aktif kalibrasyonun zamanı; yoksa `null`. */
    val lastCalibratedAt: Instant? = null,
    val resetDone: Boolean = false,
)

/** Kalibrasyon ekranından çıkış. */
/** Kurulumda kalibrasyondan sonra hareket aralığı ölçülür (Ek C #40). */
enum class CalibrationExit { THETA_MAX, BACK }

/**
 * Kalibrasyon (İş 6.3, tasarım 10): kullanıcı dik ve hareketsizken cihaz 2 sn
 * ölçer; sonuç sunucuya kaydedilir (yeni kayıt eskisini pasifleştirir).
 * Kurulumdaysa bitince izleme başlar ve ana ekrana geçilir (İş 6.6).
 */
@HiltViewModel
class CalibrationViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val ble: BleClient,
    private val devices: DeviceRepository,
    private val manager: DeviceManager,
) : ViewModel() {
    // Tip güvenli rota argümanları özellik adıyla saklanır (Route.Calibration.setup)
    private val _state = MutableStateFlow(CalibrationState(setup = savedStateHandle.get<Boolean>("setup") ?: false))
    val state: StateFlow<CalibrationState> = _state.asStateFlow()

    private val _exits = Channel<CalibrationExit>(Channel.BUFFERED)
    val exits: Flow<CalibrationExit> = _exits.receiveAsFlow()

    init {
        viewModelScope.launch {
            val device = manager.current() ?: return@launch
            (devices.getActiveCalibration(device.id) as? AppResult.Ok)?.let { ok ->
                _state.update { it.copy(lastCalibratedAt = ok.value.createdAt) }
            }
        }
    }

    fun start() {
        if (_state.value.phase == CalibrationPhase.RUNNING || _state.value.phase == CalibrationPhase.SAVING) return
        _state.update { it.copy(phase = CalibrationPhase.RUNNING, percent = 0, problem = null, resetDone = false) }
        viewModelScope.launch {
            val device = manager.current() ?: return@launch fail(CalibrationProblem.NoDevice)
            if (!connected()) {
                if (ble.connect(DeviceManager.addressOf(device)) is BleResult.Err) return@launch fail(CalibrationProblem.NotConnected)
            }
            // Olaylar komuttan bağımsız gelir: komuttan önce dinlemeye başla (UNDISPATCHED)
            val done = async(start = CoroutineStart.UNDISPATCHED) {
                withTimeoutOrNull(TIMEOUT_MS) {
                    ble.calibrationEvents
                        .onEach { e -> if (e is CalibrationEvent.Progress) _state.update { it.copy(percent = e.percent) } }
                        .filterIsInstance<CalibrationEvent.Done>()
                        .first()
                }
            }
            (ble.startCalibration() as? BleResult.Err)?.let { r ->
                done.cancel()
                return@launch fail(
                    when (val e = r.error) {
                        is BleError.Rejected -> problemOf(e.status, e.rawStatus)
                        else -> CalibrationProblem.NotConnected
                    },
                )
            }
            val result = done.await()?.result ?: return@launch fail(CalibrationProblem.Timeout)
            if (result.status != DeviceStatus.OK) return@launch fail(problemOf(result.status, result.rawStatus))
            val values = NewCalibration(
                mountTiltDeg = result.mountTiltDeg ?: 0.0,
                gyroBiasX = result.gyroBiasX ?: 0.0,
                gyroBiasY = result.gyroBiasY ?: 0.0,
                gyroBiasZ = result.gyroBiasZ ?: 0.0,
            )
            _state.update { it.copy(phase = CalibrationPhase.SAVING, percent = 100) }
            when (val saved = devices.saveCalibration(device.id, values)) {
                is AppResult.Ok -> _state.update { it.copy(phase = CalibrationPhase.DONE, lastCalibratedAt = saved.value.createdAt) }
                is AppResult.Err -> fail(CalibrationProblem.Save(saved.error))
            }
        }
    }

    /**
     * "Kalibrasyonu sıfırla" (`CAL_CLEAR`): cihazdaki değerler silinir, sunucudaki
     * aktif kayıt da kapatılır. Sunucuya ulaşılamazsa cihaz yine sıfırlanmış sayılır;
     * yeni kalibrasyon sunucudaki eski kaydı zaten pasifleştirir.
     */
    fun reset() {
        viewModelScope.launch {
            val ok = connected() && ble.clearCalibration() is BleResult.Ok
            if (ok) {
                manager.current()?.let { device ->
                    (devices.clearActiveCalibration(device.id) as? AppResult.Err)
                        ?.let { Timber.w("Sunucudaki kalibrasyon kapatılamadı: %s", it.error) }
                }
            }
            _state.update {
                it.copy(
                    resetDone = ok,
                    lastCalibratedAt = if (ok) null else it.lastCalibratedAt,
                    problem = if (ok) null else CalibrationProblem.NotConnected,
                )
            }
        }
    }

    /** Bitti: kurulumdaysa izlemeyi başlat ve ana ekrana geç. */
    fun finish() {
        viewModelScope.launch {
            if (_state.value.setup) {
                manager.startTracking()
                _exits.send(CalibrationExit.THETA_MAX)
            } else {
                _exits.send(CalibrationExit.BACK)
            }
        }
    }

    private fun connected() = ble.state.value.let { it is BleConnectionState.Connected || it is BleConnectionState.Streaming }

    private fun fail(problem: CalibrationProblem) =
        _state.update { it.copy(phase = CalibrationPhase.IDLE, problem = problem) }

    private fun problemOf(status: DeviceStatus, raw: Int): CalibrationProblem = when (status) {
        DeviceStatus.MOVING -> CalibrationProblem.Moving
        DeviceStatus.BUSY -> CalibrationProblem.Busy
        DeviceStatus.SENSOR_ERROR -> CalibrationProblem.SensorError
        else -> CalibrationProblem.DeviceStatusError(raw)
    }

    private companion object {
        const val TIMEOUT_MS = 15_000L
    }
}
