package app.kilya.data.ble

import app.kilya.data.ble.BleConnectionState.Connected
import app.kilya.data.ble.BleConnectionState.Connecting
import app.kilya.data.ble.BleConnectionState.Failed
import app.kilya.data.ble.BleConnectionState.Idle
import app.kilya.data.ble.BleConnectionState.Reconnecting
import app.kilya.data.ble.BleConnectionState.Scanning
import app.kilya.data.ble.BleConnectionState.Streaming
import app.kilya.data.ble.protocol.DeviceResponse
import app.kilya.data.ble.protocol.StreamModeCode
import org.junit.Assert.assertEquals
import org.junit.Test

class BleConnectionStateTest {

    private val info = DeviceResponse.DeviceInfo(1, "1.2.3", calibrated = true, streaming = false, periodMs = 400, mode = StreamModeCode.ORIENT)
    private val addr = "AA:BB"

    private fun BleConnectionState.after(vararg events: BleEvent) = events.fold(this) { s, e -> s.reduce(e) }

    @Test
    fun happyPath() {
        val end = Idle.after(
            BleEvent.ScanStarted,
            BleEvent.ConnectRequested(addr),
            BleEvent.ConnectSucceeded(info),
            BleEvent.StreamStarted,
        )
        assertEquals(Streaming(addr, info), end)
        assertEquals(Connected(addr, info), end.reduce(BleEvent.StreamStopped))
    }

    @Test
    fun scanFinishedWithoutConnectReturnsToIdle() {
        assertEquals(Idle, Idle.after(BleEvent.ScanStarted, BleEvent.ScanFinished))
        // Bağlanmaya geçtikten sonra biten tarama durumu bozmamalı
        assertEquals(Connecting(addr), Scanning.after(BleEvent.ConnectRequested(addr), BleEvent.ScanFinished))
    }

    @Test
    fun linkLossGoesToReconnectingAndBack() {
        val streaming = Streaming(addr, info)
        val reconnecting = streaming.after(BleEvent.LinkLost, BleEvent.ReconnectAttempt(3))
        assertEquals(Reconnecting(addr, 3), reconnecting)
        // Yeniden bağlanınca akış kapalı: istemci yeniden başlatmalı (İş 5.6)
        assertEquals(Connected(addr, info), reconnecting.reduce(BleEvent.ConnectSucceeded(info)))
    }

    @Test
    fun invalidTransitionsAreIgnored() {
        assertEquals("bağlı değilken akış başlamaz", Idle, Idle.reduce(BleEvent.StreamStarted))
        assertEquals(Idle, Idle.reduce(BleEvent.ConnectSucceeded(info)))
        assertEquals(Idle, Idle.reduce(BleEvent.LinkLost))
        assertEquals("akış sürerken tarama başlamaz", Streaming(addr, info), Streaming(addr, info).reduce(BleEvent.ScanStarted))
        assertEquals(Connected(addr, info), Connected(addr, info).reduce(BleEvent.ConnectRequested("CC:DD")))
    }

    @Test
    fun failureAndDisconnectFromAnywhere() {
        listOf(Idle, Scanning, Connecting(addr), Connected(addr, info), Streaming(addr, info), Reconnecting(addr, 2)).forEach {
            assertEquals(Failed(BleError.BluetoothOff), it.reduce(BleEvent.Failure(BleError.BluetoothOff)))
            assertEquals(Idle, it.reduce(BleEvent.Disconnected))
        }
        // Hatadan sonra yeniden denenebilir
        assertEquals(Connecting(addr), Failed(BleError.Timeout).reduce(BleEvent.ConnectRequested(addr)))
    }

    @Test
    fun dummyCardConnectsWithoutInfo() {
        assertEquals(Connected(addr, null), Connecting(addr).reduce(BleEvent.ConnectSucceeded(null)))
    }
}
