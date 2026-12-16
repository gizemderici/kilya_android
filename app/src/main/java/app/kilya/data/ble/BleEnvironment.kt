package app.kilya.data.ble

import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.pm.PackageManager
import android.location.LocationManager
import android.os.Build
import androidx.core.content.ContextCompat
import androidx.core.location.LocationManagerCompat
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject

/** Telefonun anlık BLE durumu: izinler, Bluetooth, konum servisi (İş 5.1). */
class BleEnvironment @Inject constructor(@ApplicationContext private val context: Context) {

    val sdkInt: Int get() = Build.VERSION.SDK_INT

    val requiredPermissions: List<String> get() = BlePermissions.required(sdkInt)

    fun isGranted(permission: String): Boolean =
        ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED

    /** Bağlanmak için gereken izinlerin hepsi verilmiş mi. */
    val hasPermissions: Boolean get() = requiredPermissions.all(::isGranted)

    /** Bluetooth donanımı yoksa da `false`. */
    val bluetoothOn: Boolean
        get() = context.getSystemService(BluetoothManager::class.java)?.adapter?.isEnabled == true

    val locationServiceOn: Boolean
        get() = context.getSystemService(LocationManager::class.java)
            ?.let(LocationManagerCompat::isLocationEnabled) == true

    fun readiness(permanentlyDenied: Boolean): BleReadiness = BlePermissions.readiness(
        sdkInt = sdkInt,
        isGranted = ::isGranted,
        permanentlyDenied = permanentlyDenied,
        bluetoothOn = bluetoothOn,
        locationServiceOn = locationServiceOn,
    )
}
