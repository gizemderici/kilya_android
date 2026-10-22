package app.kilya.debug

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.lifecycleScope
import app.kilya.BuildConfig
import app.kilya.data.ble.BleClient
import app.kilya.data.ble.BleConnectionState
import app.kilya.data.ble.BleResult
import app.kilya.data.ble.CalibrationEvent
import app.kilya.data.ble.protocol.OrientPacket
import app.kilya.data.ble.protocol.missedPackets
import app.kilya.domain.model.AppResult
import app.kilya.domain.repository.AuthRepository
import app.kilya.domain.repository.UserRepository
import app.kilya.ui.theme.KilyaTheme
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import kotlin.time.Duration.Companion.seconds
import java.util.Locale
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import timber.log.Timber

/**
 * Yalnızca debug: gerçek backend'e karşı duman testi (İş 2.8). Arayüzü yoktur,
 * komut satırından tetiklenir; her adımın sonucu ekrana ve `SMOKE` etiketiyle
 * loga yazılır (kişisel veri yazılmaz). Ekranlar (Aşama 3) gelince silinebilir.
 *
 * ```
 * adb shell am start -n app.kilya/.debug.DebugSmokeActivity --es action register
 * adb shell am start -n app.kilya/.debug.DebugSmokeActivity --es action me
 * adb shell am start -n app.kilya/.debug.DebugSmokeActivity --es action poll --ei count 6 --ei every 5
 * adb shell am start -n app.kilya/.debug.DebugSmokeActivity --es action logout
 * adb shell am start -n app.kilya/.debug.DebugSmokeActivity --es action ble
 * ```
 *
 * `ble`: sahte cihaza bağlanır, akışı açar, canlı pitch/roll'u ekranda gösterir,
 * kalibre eder (İş 5.9). Açı değerleri loga yazılmaz (sağlık verisi kuralı),
 * yalnızca ekranda görünür.
 */
@AndroidEntryPoint
class DebugSmokeActivity : ComponentActivity() {

    @Inject lateinit var auth: AuthRepository
    @Inject lateinit var users: UserRepository
    @Inject lateinit var ble: BleClient

    private val lines = mutableStateListOf<String>()
    private var live by mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            KilyaTheme {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .safeDrawingPadding()
                        .padding(16.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text("Duman testi — ${BuildConfig.BASE_URL}", style = MaterialTheme.typography.titleMedium)
                    live?.let { Text(it, style = MaterialTheme.typography.headlineSmall) }
                    lines.forEach { Text(it, style = MaterialTheme.typography.bodyMedium) }
                }
            }
        }

        val action = intent.getStringExtra("action") ?: "me"
        lifecycleScope.launch {
            report("BAŞLA action=$action oturum=${auth.hasSession}")
            when (action) {
                "register" -> register()
                "me" -> me()
                "poll" -> poll(count = intent.getIntExtra("count", 6), everySeconds = intent.getIntExtra("every", 5))
                "logout" -> report("logout ${auth.logout().describe { "tamam" }} oturum=${auth.hasSession}")
                "ble" -> bleDemo()
                else -> report("Bilinmeyen action: $action")
            }
            report("BİTTİ")
        }
    }

    private suspend fun register() {
        val email = "duman+${System.currentTimeMillis()}@example.com"
        val result = auth.register(email, "Duman-Test-1234")
        report("register ${result.describe { "userId=${it.id} anonim=${it.isAnonymous}" }} oturum=${auth.hasSession}")
        if (result is AppResult.Ok) me()
    }

    private suspend fun me() {
        report("me ${users.getProfile().describe { "userId=${it.id} timezone=${it.timezone} anonim=${it.isAnonymous}" }}")
    }

    private suspend fun poll(count: Int, everySeconds: Int) {
        repeat(count) { i ->
            report("poll ${i + 1}/$count ${users.getProfile().describe { "userId=${it.id}" }} oturum=${auth.hasSession}")
            if (i < count - 1) delay(everySeconds.seconds)
        }
    }

    private suspend fun bleDemo() = coroutineScope {
        report("ble durum=${ble.state.value.name()}")
        val found = ble.scan().first { it.isNotEmpty() }.first()
        report("ble bulundu ad=${found.name} tür=${found.kind}")
        report("ble connect ${ble.connect(found.address).describeBle { "fw=${it?.firmwareVersion} kalibre=${it?.calibrated}" }}")

        var count = 0
        var calibratedCount = 0
        var lastSeq = -1
        var missed = 0
        val collector = launch {
            ble.samples.collect { sample ->
                val p = sample.packet as? OrientPacket ?: return@collect
                if (lastSeq >= 0) missed += missedPackets(lastSeq, p.seq)
                lastSeq = p.seq
                count++
                if (p.calibrated) calibratedCount++
                live = "pitch %.1f°  roll %.1f°\nseq %d  kalibre=%s  hareket=%s".format(
                    Locale.ROOT, p.pitch, p.roll, p.seq, p.calibrated, p.moving,
                )
            }
        }
        report("ble stream ${ble.startStream(400).describeBle { "tamam" }} durum=${ble.state.value.name()}")
        delay(4.seconds)
        report("ble 4 sn sonra örnek=$count kalibre=$calibratedCount kaçan=$missed")

        val calibration = launch {
            ble.calibrationEvents.collect { e ->
                when (e) {
                    is CalibrationEvent.Progress -> report("ble kalibrasyon %${e.percent}")
                    is CalibrationEvent.Done -> report("ble kalibrasyon bitti durum=${e.result.status}")
                }
            }
        }
        report("ble calStart ${ble.startCalibration(2).describeBle { "tamam" }}")
        delay(3.seconds)
        val before = calibratedCount
        delay(2.seconds)
        report("ble kalibrasyondan sonra yeni kalibre örnek=${calibratedCount - before} toplam örnek=$count kaçan=$missed")
        delay(intent.getIntExtra("hold", 0).seconds)

        calibration.cancel()
        collector.cancel()
        report("ble stop ${ble.stopStream().describeBle { "tamam" }}")
        ble.disconnect()
        report("ble durum=${ble.state.value.name()}")
    }

    private fun BleConnectionState.name(): String = this::class.simpleName ?: toString()

    private fun <T> BleResult<T>.describeBle(ok: (T) -> String): String = when (this) {
        is BleResult.Ok -> "OK ${ok(value)}"
        is BleResult.Err -> "HATA $error"
    }

    private fun <T> AppResult<T>.describe(ok: (T) -> String): String = when (this) {
        is AppResult.Ok -> "OK ${ok(value)}"
        is AppResult.Err -> "HATA $error"
    }

    private fun report(line: String) {
        lines += line
        Timber.tag("SMOKE").i(line)
    }
}
