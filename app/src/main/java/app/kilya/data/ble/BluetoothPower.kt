package app.kilya.data.ble

import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import androidx.core.content.ContextCompat
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Telefonun Bluetooth'u açık mı; açılıp kapanınca güncellenir (İş 14.4). */
interface BluetoothPower {
    val on: StateFlow<Boolean>
}

@Singleton
class AndroidBluetoothPower @Inject constructor(@ApplicationContext context: Context) : BluetoothPower {

    private val adapter = context.getSystemService(BluetoothManager::class.java)?.adapter
    private val _on = MutableStateFlow(adapter?.isEnabled == true)
    override val on: StateFlow<Boolean> = _on.asStateFlow()

    init {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context, intent: Intent) {
                when (intent.getIntExtra(BluetoothAdapter.EXTRA_STATE, BluetoothAdapter.ERROR)) {
                    BluetoothAdapter.STATE_ON -> _on.value = true
                    BluetoothAdapter.STATE_OFF, BluetoothAdapter.STATE_TURNING_OFF -> _on.value = false
                }
            }
        }
        // Sistem yayını; uygulama süreci yaşadıkça dinlenir
        ContextCompat.registerReceiver(
            context, receiver, IntentFilter(BluetoothAdapter.ACTION_STATE_CHANGED), ContextCompat.RECEIVER_EXPORTED,
        )
    }
}
