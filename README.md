# Kilya — Android uygulaması

KILYA duruş takip ürününün telefon tarafı. Giyilebilir cihazla (ESP32-C3 +
LSM6DSOX) BLE üzerinden konuşur, dakikalık duruş özetlerini telefonda
biriktirir ve bağlantı olduğunda backend'e gönderir.

## Gereksinimler

- Android Studio (SDK 37, build-tools 36)
- JDK: Studio'nun içindeki JBR yeterli, ayrıca kurmak gerekmez
- Çalışan Kilya backend'i (varsayılan `http://localhost:3000`)

## Proje kararları

| Konu | Değer |
|---|---|
| Paket adı | `app.kilya` |
| minSdk | 29 (Android 10) |
| targetSdk / compileSdk | 37 |
| Arayüz | Jetpack Compose |
| Build betikleri | Kotlin DSL |

minSdk 29 seçildiği için BLE taraması iki ayrı izin yolu gerektiriyor:
Android 12 ve üstünde `BLUETOOTH_SCAN` + `BLUETOOTH_CONNECT`, altında
`ACCESS_FINE_LOCATION`.

## Çalıştırma

```bash
./gradlew assembleDebug      # APK üret
./gradlew installDebug       # bağlı telefona kur
```

Emülatörde **BLE çalışmaz** (sanal cihazın Bluetooth radyosu yok). Kayıt,
giriş ve istatistik ekranları emülatörde geliştirilebilir; cihaz testi
gerçek telefonda USB ile yapılır.

Geliştirme sırasında backend'e bağlanma: emülatörde bilgisayarın
`localhost`'u `10.0.2.2` olarak görünür. Düz HTTP yalnızca debug
sürümünde açıktır (`app/src/debug/res/xml/network_security_config.xml`).

## Backend sözleşmesi

API kuralları ayrı depoda, `kilya-backend/docs/MOBIL-SOZLESME.md` içinde:
token yenileme, tarih biçimleri, toplu gönderim kuralları, cihazdan gelen
alanların BLE karşılıkları ve Google ile giriş ayrıntıları. Kotlin istemcisi
backend'in `openapi.json` dosyasından üretilir, elle değiştirilmez.
