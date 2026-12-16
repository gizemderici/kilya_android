package app.kilya.debug

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import app.kilya.data.ble.BleClient
import app.kilya.data.ble.RoutingBleClient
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
 * Adlar: `good`, `bad`, `moving`, `mixed`, `exercise` (öne eğilip dönme; fuzzy kas
 * katılımı), `exercise_back`, `exercise_right`, `exercise_left` (hareket aralığı
 * denemesi), `fall` (Aşama 13 denemesi).
 */
@AndroidEntryPoint
class DebugScenarioReceiver : BroadcastReceiver() {

    @Inject lateinit var ble: BleClient

    override fun onReceive(context: Context, intent: Intent) {
        val device = (ble as? RoutingBleClient)?.fake ?: ble as? FakeBleDevice ?: return
        val scenario = when (intent.getStringExtra("name")) {
            "good" -> Scenario.good()
            "bad" -> Scenario.bad()
            "moving" -> Scenario.moving()
            "mixed" -> Scenario.mixed()
            "exercise" -> Scenario.exercise()
            "exercise_back" -> Scenario.exercise(peakPitch = -25.0)
            "exercise_right" -> Scenario.exercise(peakPitch = 3.0, peakRoll = 32.0)
            "exercise_left" -> Scenario.exercise(peakPitch = 3.0, peakRoll = -30.0)
            "fall" -> Scenario.fall()
            else -> return Timber.w("Bilinmeyen senaryo: %s", intent.getStringExtra("name"))
        }
        device.scenario = scenario
        Timber.i("Sahte cihaz senaryosu: %s", intent.getStringExtra("name"))
    }
}
