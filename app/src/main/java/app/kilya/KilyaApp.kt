package app.kilya

import android.app.Application
import app.kilya.core.logging.Logging
import dagger.hilt.android.HiltAndroidApp

/**
 * Uygulamanın giriş noktası. Hilt bağımlılık grafiği burada kurulur;
 * manifest'te `android:name=".KilyaApp"` ile bağlanır.
 */
@HiltAndroidApp
class KilyaApp : Application() {
    override fun onCreate() {
        super.onCreate()
        Logging.init(debug = BuildConfig.DEBUG)
    }
}
