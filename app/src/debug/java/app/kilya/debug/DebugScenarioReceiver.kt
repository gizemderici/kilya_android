package app.kilya.debug

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import app.kilya.data.ble.BleClient
import app.kilya.data.ble.fake.FakeBleDevice
import app.kilya.data.ble.fake.Scenario
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import timber.log.Timber

/**
 * Sahte cihazın senaryosunu değiştirir; yalnızca debug ve yalnızca adb ile:
 *
 *     adb shell am broadcast -n app.kilya/.debug.DebugScenarioReceiver --es name fall
 *
 * Adlar: `good`, `bad`, `moving`, `mixed`, `exercise` (fuzzy kas katılımı),
 * `fall` (Aşama 13 denemesi).
 */
@AndroidEntryPoint
class DebugScenarioReceiver : BroadcastReceiver() {

    @Inject lateinit var ble: BleClient

    override fun onReceive(context: Context, intent: Intent) {
        val device = ble as? FakeBleDevice ?: return
        val scenario = when (intent.getStringExtra("name")) {
            "good" -> Scenario.good()
            "bad" -> Scenario.bad()
            "moving" -> Scenario.moving()
            "mixed" -> Scenario.mixed()
            "exercise" -> Scenario.exercise()
            "fall" -> Scenario.fall()
            else -> return Timber.w("Bilinmeyen senaryo: %s", intent.getStringExtra("name"))
        }
        device.scenario = scenario
        Timber.i("Sahte cihaz senaryosu: %s", intent.getStringExtra("name"))
    }
}
