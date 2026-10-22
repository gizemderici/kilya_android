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
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.lifecycleScope
import app.kilya.BuildConfig
import app.kilya.domain.model.AppResult
import app.kilya.domain.repository.AuthRepository
import app.kilya.domain.repository.UserRepository
import app.kilya.ui.theme.KilyaTheme
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.delay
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
 * ```
 */
@AndroidEntryPoint
class DebugSmokeActivity : ComponentActivity() {

    @Inject lateinit var auth: AuthRepository
    @Inject lateinit var users: UserRepository

    private val lines = mutableStateListOf<String>()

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

    private fun <T> AppResult<T>.describe(ok: (T) -> String): String = when (this) {
        is AppResult.Ok -> "OK ${ok(value)}"
        is AppResult.Err -> "HATA $error"
    }

    private fun report(line: String) {
        lines += line
        Timber.tag("SMOKE").i(line)
    }
}
