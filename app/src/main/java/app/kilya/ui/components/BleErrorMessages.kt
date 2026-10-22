package app.kilya.ui.components

import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import app.kilya.R
import app.kilya.data.ble.BleError
import app.kilya.data.ble.protocol.DeviceStatus

/** Cihaz hatasının kullanıcıya gösterilecek Türkçe metni (İş 5.5). */
@Composable
fun BleError.userMessage(): String = stringResource(messageRes())

@StringRes
fun BleError.messageRes(): Int = when (this) {
    BleError.NotConnected -> R.string.ble_error_not_connected
    BleError.Timeout -> R.string.ble_error_timeout
    BleError.Unsupported -> R.string.ble_error_unsupported
    BleError.BluetoothOff -> R.string.ble_off_body
    BleError.PermissionDenied -> R.string.ble_permission_denied_body
    is BleError.Io -> R.string.ble_error_io
    is BleError.Rejected -> status.messageRes()
}

/** Cihazın durum kodları (Ek B): `0x03` meşgul, `0x04` hareket algılandı … */
@StringRes
fun DeviceStatus.messageRes(): Int = when (this) {
    DeviceStatus.OK -> R.string.ble_status_unknown // OK bir hata değil; buraya gelmemeli
    DeviceStatus.UNKNOWN_COMMAND -> R.string.ble_status_unknown_command
    DeviceStatus.BAD_PARAMETER -> R.string.ble_status_bad_parameter
    DeviceStatus.BUSY -> R.string.ble_status_busy
    DeviceStatus.MOVING -> R.string.ble_status_moving
    DeviceStatus.STORAGE_ERROR -> R.string.ble_status_storage_error
    DeviceStatus.SENSOR_ERROR -> R.string.ble_status_sensor_error
    DeviceStatus.UNKNOWN -> R.string.ble_status_unknown
}
