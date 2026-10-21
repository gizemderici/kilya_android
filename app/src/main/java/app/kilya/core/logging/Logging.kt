package app.kilya.core.logging

import timber.log.Timber

/**
 * Uygulamanın loglama kuralları. Tüm loglar Timber üzerinden yazılır,
 * `android.util.Log` doğrudan kullanılmaz.
 *
 * Asla loglanmayanlar (debug'da da):
 * - access/refresh token, parola, Google ID token, parola sıfırlama kodu
 * - sağlık verisi: duruş açıları, skor, dakikalık özetler, kalibrasyon değerleri
 * - e-posta ve ad gibi kişisel bilgiler
 * Gerekirse yalnızca sayı ya da durum loglanır ("12 dakika gönderildi", "401").
 *
 * Release'de hiçbir ağaç (Tree) eklenmez, yani Timber çağrıları boşa düşer.
 * Ayrıca R8 kuralı (keepRules/rules.keep) doğrudan `Log.v/d/i` çağrılarını da siler.
 */
object Logging {
    fun init(debug: Boolean) {
        if (debug && Timber.treeCount == 0) {
            Timber.plant(Timber.DebugTree())
        }
    }
}
