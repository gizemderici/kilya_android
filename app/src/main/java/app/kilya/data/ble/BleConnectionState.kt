package app.kilya.data.ble

import app.kilya.data.ble.protocol.DeviceResponse

/** Bağlantı durumu; arayüz yalnızca bunu gözlemler (İş 5.8). */
sealed interface BleConnectionState {
    data object Idle : BleConnectionState
    data object Scanning : BleConnectionState
    data class Connecting(val address: String) : BleConnectionState

    /** [info] dummy kartta `null` (GET_INFO yok). */
    data class Connected(val address: String, val info: DeviceResponse.DeviceInfo?) : BleConnectionState
    data class Streaming(val address: String, val info: DeviceResponse.DeviceInfo?) : BleConnectionState
    data class Reconnecting(val address: String, val attempt: Int) : BleConnectionState
    data class Failed(val reason: BleError) : BleConnectionState
}

sealed interface BleEvent {
    data object ScanStarted : BleEvent
    data object ScanFinished : BleEvent
    data class ConnectRequested(val address: String) : BleEvent
    data class ConnectSucceeded(val info: DeviceResponse.DeviceInfo?) : BleEvent
    data object StreamStarted : BleEvent
    data object StreamStopped : BleEvent
    /** Bağlantı beklenmedik koptu; istemci yeniden bağlanmayı dener (İş 5.7). */
    data object LinkLost : BleEvent
    data class ReconnectAttempt(val attempt: Int) : BleEvent
    /** Kullanıcı ya da uygulama bağlantıyı kapattı. */
    data object Disconnected : BleEvent
    data class Failure(val reason: BleError) : BleEvent
}

/**
 * Durum geçişleri (saf fonksiyon). Geçersiz geçişte durum değişmez; örneğin
 * bağlı değilken gelen "akış başladı" olayı yok sayılır.
 */
fun BleConnectionState.reduce(event: BleEvent): BleConnectionState {
    val s = this
    return when (event) {
        BleEvent.Disconnected -> BleConnectionState.Idle
        is BleEvent.Failure -> BleConnectionState.Failed(event.reason)

        BleEvent.ScanStarted ->
            if (s is BleConnectionState.Idle || s is BleConnectionState.Failed) BleConnectionState.Scanning else s
        BleEvent.ScanFinished -> if (s is BleConnectionState.Scanning) BleConnectionState.Idle else s

        is BleEvent.ConnectRequested -> when (s) {
            BleConnectionState.Idle, BleConnectionState.Scanning, is BleConnectionState.Failed ->
                BleConnectionState.Connecting(event.address)
            else -> s
        }
        is BleEvent.ConnectSucceeded -> when (s) {
            is BleConnectionState.Connecting -> BleConnectionState.Connected(s.address, event.info)
            is BleConnectionState.Reconnecting -> BleConnectionState.Connected(s.address, event.info)
            else -> s
        }

        BleEvent.StreamStarted -> when (s) {
            is BleConnectionState.Connected -> BleConnectionState.Streaming(s.address, s.info)
            else -> s
        }
        BleEvent.StreamStopped -> when (s) {
            is BleConnectionState.Streaming -> BleConnectionState.Connected(s.address, s.info)
            else -> s
        }

        BleEvent.LinkLost -> when (s) {
            is BleConnectionState.Connected -> BleConnectionState.Reconnecting(s.address, 1)
            is BleConnectionState.Streaming -> BleConnectionState.Reconnecting(s.address, 1)
            else -> s
        }
        is BleEvent.ReconnectAttempt -> when (s) {
            is BleConnectionState.Reconnecting -> s.copy(attempt = event.attempt)
            else -> s
        }
    }
}
