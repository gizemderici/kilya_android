package app.kilya.ui.device

import android.annotation.SuppressLint
import android.app.AppOpsManager
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.os.Process
import android.provider.Settings
import app.kilya.R

/**
 * Arka planda çalışmanın telefon ayarları (İş 7.5, 14.4): pil optimizasyonu ve
 * Xiaomi'nin "Otomatik başlatma"sı. Redmi Note 11'de ikisi kapalıyken çöken
 * izleme servisi geri gelmedi; açıkken ~6 sn'de geldi. Profil ve kurulum
 * adımı ortak kullanır.
 */
internal object BackgroundSettings {

    fun isBatteryExempt(context: Context): Boolean =
        context.getSystemService(PowerManager::class.java)?.isIgnoringBatteryOptimizations(context.packageName) == true

    val isXiaomi: Boolean get() = Build.MANUFACTURER.lowercase() in setOf("xiaomi", "redmi", "poco")

    /** MIUI'nin otomatik başlatma izni (özel izin 10008); okunamazsa `null`. */
    @SuppressLint("DiscouragedPrivateApi")
    fun miuiAutostart(context: Context): Boolean? {
        if (!isXiaomi) return null
        return try {
            val ops = context.getSystemService(AppOpsManager::class.java) ?: return null
            val check = AppOpsManager::class.java.getMethod(
                "checkOpNoThrow", Int::class.javaPrimitiveType, Int::class.javaPrimitiveType, String::class.java,
            )
            (check.invoke(ops, MIUI_OP_AUTO_START, Process.myUid(), context.packageName) as Int) == AppOpsManager.MODE_ALLOWED
        } catch (_: Exception) {
            null
        }
    }

    /** Kurulumda adım gösterilsin mi: pil kısıtlı ya da (Xiaomi'de) otomatik başlatma kapalı. */
    fun needsSetup(context: Context): Boolean =
        !isBatteryExempt(context) || (isXiaomi && miuiAutostart(context) != true)

    fun openBatterySettings(context: Context) {
        // Xiaomi'de genel liste telefonun pil modlarını açıyor ("Uygulamaları uyut",
        // "Pilden tasarruf et"); Kilya'nın "Pil tasarrufu → Kısıtlama yok" ayarı uygulama sayfasında
        if (isXiaomi) return open(context, appDetails(context))
        open(context, Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
    }

    /** MIUI'nin otomatik başlatma listesi; bulunamazsa uygulama sayfası (anahtar orada da var). */
    fun openAutostart(context: Context) =
        open(context, Intent().setClassName("com.miui.securitycenter", "com.miui.permcenter.autostart.AutoStartManagementActivity"))

    /** Kendi kurallarıyla uygulama kapatan üreticiler için ek yönerge. */
    fun manufacturerHint(): Int? = when (Build.MANUFACTURER.lowercase()) {
        "xiaomi", "redmi", "poco" -> R.string.background_hint_xiaomi
        "huawei", "honor" -> R.string.background_hint_huawei
        "samsung" -> R.string.background_hint_samsung
        "oppo", "realme", "oneplus", "vivo" -> R.string.background_hint_oppo
        else -> null
    }

    private fun appDetails(context: Context) =
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))

    private fun open(context: Context, intent: Intent) {
        val i = intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try {
            context.startActivity(i)
        } catch (_: ActivityNotFoundException) {
            context.startActivity(appDetails(context).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (_: SecurityException) {
            context.startActivity(appDetails(context).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }

    private const val MIUI_OP_AUTO_START = 10008
}
