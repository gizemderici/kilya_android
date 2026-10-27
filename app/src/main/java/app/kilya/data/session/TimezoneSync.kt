package app.kilya.data.session

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import app.kilya.core.di.ApplicationScope
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/** Telefonun saat dilimi (IANA, ör. `Europe/Istanbul`); testte sahtesi verilir. */
fun interface DeviceTimeZone {
    fun id(): String
}

/**
 * Telefonun saat dilimi değişince (seyahat, elle değişiklik) sunucudaki
 * `timezone` güncellenir: günlük istatistikler buna göre hesaplanır (İş 4.3).
 * [SessionManager.refresh] karşılaştırıp gerekirse `PATCH /me` gönderir; ağ
 * yoksa bir sonraki açılışta yine denenir.
 *
 * `ACTION_TIMEZONE_CHANGED` manifest alıcılarına hâlâ gönderilen istisnalardan.
 */
@AndroidEntryPoint
class TimezoneChangedReceiver : BroadcastReceiver() {

    @Inject lateinit var session: SessionManager
    @Inject @ApplicationScope lateinit var scope: CoroutineScope

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_TIMEZONE_CHANGED) return
        val pending = goAsync()
        scope.launch {
            try {
                session.refresh()
            } finally {
                pending.finish()
            }
        }
    }
}
