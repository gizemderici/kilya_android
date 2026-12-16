package app.kilya.ui.home

import app.kilya.data.ble.BleConnectionState
import app.kilya.data.ble.BleError
import app.kilya.data.tracking.TrackingState
import app.kilya.data.tracking.TrackingTarget
import org.junit.Assert.assertEquals
import org.junit.Test

/** Anlık durum: Bluetooth kapalıysa sebep açıkça söylenir (İş 14.4). */
class LiveStatusTest {

    private val active = TrackingState.Active(TrackingTarget("d", "a"))

    @Test
    fun bluetoothOffIsNamed() {
        assertEquals(LiveStatus.BLUETOOTH_OFF, liveStatusOf(TrackingState.Idle, BleConnectionState.Idle, null, bluetoothOn = false))
        assertEquals(
            "izleme sürerken kapatıldı",
            LiveStatus.BLUETOOTH_OFF,
            liveStatusOf(active, BleConnectionState.Reconnecting("a", 1), null, bluetoothOn = false),
        )
        assertEquals(
            "başlatılamadı",
            LiveStatus.BLUETOOTH_OFF,
            liveStatusOf(TrackingState.Failed(BleError.BluetoothOff), BleConnectionState.Idle, null, bluetoothOn = true),
        )
    }

    @Test
    fun missingPermissionIsNamedInsteadOfReconnect() {
        assertEquals(
            LiveStatus.PERMISSION_MISSING,
            liveStatusOf(TrackingState.Idle, BleConnectionState.Idle, null, bluetoothOn = true, permissionsOk = false),
        )
        assertEquals(
            LiveStatus.PERMISSION_MISSING,
            liveStatusOf(TrackingState.Failed(BleError.PermissionDenied), BleConnectionState.Idle, null, bluetoothOn = true),
        )
        assertEquals("Bluetooth kapalıysa önce o", LiveStatus.BLUETOOTH_OFF,
            liveStatusOf(TrackingState.Idle, BleConnectionState.Idle, null, bluetoothOn = false, permissionsOk = false))
    }

    @Test
    fun otherwiseAsBefore() {
        assertEquals(LiveStatus.NOT_TRACKING, liveStatusOf(TrackingState.Idle, BleConnectionState.Idle, null, bluetoothOn = true))
        assertEquals(LiveStatus.RECONNECTING, liveStatusOf(active, BleConnectionState.Reconnecting("a", 2), null, bluetoothOn = true))
        assertEquals(LiveStatus.WAITING, liveStatusOf(active, BleConnectionState.Streaming("a", null), null, bluetoothOn = true))
    }
}
