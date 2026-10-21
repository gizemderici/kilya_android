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

## Backend adresi

Debug sürümü `BuildConfig.BASE_URL = http://<devHost>:3000/api/v1/` kullanır.
`devHost`'u `local.properties` dosyasına yazarak değiştir (bu dosya git'e girmez):

| Nerede çalışıyor | `local.properties` |
|---|---|
| Emülatör (varsayılan) | hiçbir şey yazma → `10.0.2.2` |
| USB ile bağlı telefon | `kilya.devHost=localhost`, sonra `adb reverse tcp:3000 tcp:3000` |
| Aynı Wi-Fi'daki telefon | `kilya.devHost=192.168.x.y` (bilgisayarın IPv4'ü, `ipconfig`) |

Port farklıysa `kilya.devPort=3001`. Tek seferlik denemek için
`.\gradlew installDebug -Pkilya.devHost=192.168.x.y` de olur.

Düz HTTP yalnızca debug sürümünde ve yalnızca bu adreslere açıktır: ağ ayarı
dosyası derleme sırasında `devHost`'tan üretilir (`app/build.gradle.kts`,
`generateDevNetworkConfig`). Wi-Fi yönteminde Windows güvenlik duvarında 3000
portuna izin vermen gerekir. Yayın sürümünde yalnızca HTTPS vardır.

## Backend sözleşmesi

API kuralları ayrı depoda, `kilya-backend/docs/MOBIL-SOZLESME.md` içinde:
token yenileme, tarih biçimleri, toplu gönderim kuralları, cihazdan gelen
alanların BLE karşılıkları ve Google ile giriş ayrıntıları. Kotlin istemcisi
backend'in `openapi.json` dosyasından üretilir, elle değiştirilmez.
