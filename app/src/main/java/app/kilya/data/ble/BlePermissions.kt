package app.kilya.data.ble

/** Cihaza bağlanmaya hazır mıyız; değilse ne eksik (İş 5.1). */
enum class BleReadiness {
    READY,
    /** İzin henüz verilmedi; sistem penceresi gösterilebilir. */
    NEED_PERMISSION,
    /** "Bir daha sorma" ile reddedildi; yalnızca Ayarlar'dan açılabilir. */
    PERMISSION_PERMANENTLY_DENIED,
    BLUETOOTH_OFF,
    /** Yalnızca Android 10–11: konum kapalıysa tarama boş sonuç döner. */
    LOCATION_OFF,
}

/**
 * Hangi Android sürümünde hangi izinlerin gerektiği ve hazır olma kararı.
 * Saf Kotlin; Android sürüm yolları telefonsuz test edilir.
 *
 * - Android 12+ (API 31): `BLUETOOTH_SCAN` (`neverForLocation`) + `BLUETOOTH_CONNECT`
 * - Android 10–11 (API 29–30): `ACCESS_FINE_LOCATION` **ve** konum servisi açık
 */
object BlePermissions {
    const val SCAN = "android.permission.BLUETOOTH_SCAN"
    const val CONNECT = "android.permission.BLUETOOTH_CONNECT"
    const val FINE_LOCATION = "android.permission.ACCESS_FINE_LOCATION"

    private const val S = 31

    fun required(sdkInt: Int): List<String> =
        if (sdkInt >= S) listOf(SCAN, CONNECT) else listOf(FINE_LOCATION)

    /**
     * Sıra önemli: önce izin (Bluetooth'u açma isteği de 12+'da CONNECT izni
     * ister), sonra Bluetooth, en son konum servisi.
     *
     * @param permanentlyDenied istek reddedildi ve sistem artık gerekçe göstermiyor
     */
    fun readiness(
        sdkInt: Int,
        isGranted: (String) -> Boolean,
        permanentlyDenied: Boolean,
        bluetoothOn: Boolean,
        locationServiceOn: Boolean,
    ): BleReadiness = when {
        !required(sdkInt).all(isGranted) ->
            if (permanentlyDenied) BleReadiness.PERMISSION_PERMANENTLY_DENIED else BleReadiness.NEED_PERMISSION
        !bluetoothOn -> BleReadiness.BLUETOOTH_OFF
        sdkInt < S && !locationServiceOn -> BleReadiness.LOCATION_OFF
        else -> BleReadiness.READY
    }
}
