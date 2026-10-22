package app.kilya.data.ble

import app.kilya.data.ble.BlePermissions.CONNECT
import app.kilya.data.ble.BlePermissions.FINE_LOCATION
import app.kilya.data.ble.BlePermissions.SCAN
import org.junit.Assert.assertEquals
import org.junit.Test

/** Android 10–11 ile 12+ izin yolları (İş 5.1); telefonsuz. */
class BlePermissionsTest {

    private fun readiness(
        sdk: Int,
        granted: Set<String>,
        permanentlyDenied: Boolean = false,
        bluetoothOn: Boolean = true,
        locationOn: Boolean = true,
    ) = BlePermissions.readiness(sdk, { it in granted }, permanentlyDenied, bluetoothOn, locationOn)

    @Test
    fun requiredPermissionsPerVersion() {
        assertEquals(listOf(FINE_LOCATION), BlePermissions.required(29))
        assertEquals(listOf(FINE_LOCATION), BlePermissions.required(30))
        assertEquals(listOf(SCAN, CONNECT), BlePermissions.required(31))
        assertEquals(listOf(SCAN, CONNECT), BlePermissions.required(37))
    }

    @Test
    fun android12PlusNeedsBothBluetoothPermissions() {
        assertEquals(BleReadiness.NEED_PERMISSION, readiness(37, setOf(SCAN)))
        assertEquals(BleReadiness.READY, readiness(37, setOf(SCAN, CONNECT)))
        // 12+'da konum servisi kapalı olsa da tarama çalışır (neverForLocation)
        assertEquals(BleReadiness.READY, readiness(37, setOf(SCAN, CONNECT), locationOn = false))
    }

    @Test
    fun android10And11NeedLocationPermissionAndService() {
        assertEquals(BleReadiness.NEED_PERMISSION, readiness(29, emptySet()))
        assertEquals(BleReadiness.LOCATION_OFF, readiness(30, setOf(FINE_LOCATION), locationOn = false))
        assertEquals(BleReadiness.READY, readiness(30, setOf(FINE_LOCATION)))
        // 10–11'de Bluetooth izinleri sorulmaz
        assertEquals(BleReadiness.READY, readiness(29, setOf(FINE_LOCATION)))
    }

    @Test
    fun permanentDenialLeadsToSettings() {
        assertEquals(BleReadiness.PERMISSION_PERMANENTLY_DENIED, readiness(37, emptySet(), permanentlyDenied = true))
        // İzin sonradan Ayarlar'dan verildiyse "kalıcı ret" artık önemsiz
        assertEquals(BleReadiness.READY, readiness(37, setOf(SCAN, CONNECT), permanentlyDenied = true))
    }

    @Test
    fun orderIsPermissionThenBluetoothThenLocation() {
        assertEquals(BleReadiness.NEED_PERMISSION, readiness(30, emptySet(), bluetoothOn = false, locationOn = false))
        assertEquals(BleReadiness.BLUETOOTH_OFF, readiness(30, setOf(FINE_LOCATION), bluetoothOn = false, locationOn = false))
        assertEquals(BleReadiness.BLUETOOTH_OFF, readiness(37, setOf(SCAN, CONNECT), bluetoothOn = false))
    }
}
