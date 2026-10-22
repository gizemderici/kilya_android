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

Debug sürümü `BuildConfig.BASE_URL = http://<devHost>:3000/` kullanır (API yolları
`/api/v1/...` olarak üretilen istemcide).
`devHost`'u `local.properties` dosyasına yazarak değiştir (bu dosya git'e girmez):

| Nerede çalışıyor | `local.properties` |
|---|---|
| Emülatör (varsayılan) | hiçbir şey yazma → `10.0.2.2` |
| USB ile bağlı telefon | `kilya.devHost=localhost`, sonra `adb reverse tcp:3000 tcp:3000` |
| Aynı Wi-Fi'daki telefon | `kilya.devHost=192.168.x.y` (bilgisayarın IPv4'ü, `ipconfig`) |

**Android 17 yerel ağ izni:** Hedef SDK 37 olduğu için uygulama, izin verilmeden
yerel ağdaki sunuculara (`10.0.2.2`, `192.168.x.y`) bağlanamaz; istek 15 sn sonra
zaman aşımına uğrar ve `Network` hatası görünür. İzin yalnızca debug manifest'inde
tanımlı (üretim sunucusu internette). Her kurulumdan / `pm clear`'dan sonra ver:

```powershell
adb shell pm grant app.kilya android.permission.ACCESS_LOCAL_NETWORK
```

Port farklıysa `kilya.devPort=3001`. Tek seferlik denemek için
`.\gradlew installDebug -Pkilya.devHost=192.168.x.y` de olur.

Düz HTTP yalnızca debug sürümünde ve yalnızca bu adreslere açıktır: ağ ayarı
dosyası derleme sırasında `devHost`'tan üretilir (`app/build.gradle.kts`,
`generateDevNetworkConfig`). Wi-Fi yönteminde Windows güvenlik duvarında 3000
portuna izin vermen gerekir. Yayın sürümünde yalnızca HTTPS vardır.

## Backend sözleşmesi

API kuralları backend deposunda, `kilya-backend/docs/MOBIL-SOZLESME.md` içinde.

Kotlin istemcisi `:api` modülünde, backend'in `openapi.json` dosyasından derleme
sırasında üretilir (`api/build/generated/openapi`) ve **elle değiştirilmez**.
Sınıflar: `AuthApi`, `MeApi`, `DevicesApi`, `PostureApi`, `StatsApi`, `EventsApi`,
`RecommendationsApi`; modeller `app.kilya.api.model` paketinde.

Backend API'si değişince:

```powershell
cd ..\..\Backend\kilya-backend; npm run openapi:check   # güncel değilse: npm run openapi
cd ..\..\Android\kilya_android; .\scripts\sync-openapi.ps1
.\gradlew :api:test assembleDebug
```

Üretimden önce spec'in bir kopyası düzeltilir (`api/build.gradle.kts`,
`prepareOpenApiSpec`): metot adları sadeleşir (`AuthController_register_v1` →
`register`), spec'teki `number` alanları `Double` olur. `/health` uç noktası
üretilmez (`api/.openapi-generator-ignore`).

## Duman testi (gerçek backend)

Debug sürümünde arayüzsüz bir test ekranı var (`app/src/debug/.../DebugSmokeActivity`).
Backend çalışırken ve yerel ağ izni verilmişken:

```powershell
adb shell am start -n app.kilya/.debug.DebugSmokeActivity --es action register
adb shell am start -n app.kilya/.debug.DebugSmokeActivity --es action me
adb shell am start -n app.kilya/.debug.DebugSmokeActivity --es action poll --ei count 6 --ei every 5
adb shell am start -n app.kilya/.debug.DebugSmokeActivity --es action logout
adb logcat -s SMOKE
```
