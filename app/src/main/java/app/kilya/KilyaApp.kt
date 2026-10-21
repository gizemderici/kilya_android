package app.kilya

import android.app.Application
import dagger.hilt.android.HiltAndroidApp

/**
 * Uygulamanın giriş noktası. Hilt bağımlılık grafiği burada kurulur;
 * manifest'te `android:name=".KilyaApp"` ile bağlanır.
 */
@HiltAndroidApp
class KilyaApp : Application()
