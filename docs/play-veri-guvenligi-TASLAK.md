# Google Play Console beyanları — TASLAK

> **Taslak (İş 15.2).** Play Console'daki formların cevapları; uygulamanın bugünkü
> davranışına göre hazırlandı. Uygulama değişirse (ör. Google ile giriş, çökme
> raporlama) güncellenmeli. Gizlilik politikası taslağı: `gizlilik-politikasi-TASLAK.md`.

## Veri güvenliği (Data safety)

**Genel**
- Veri topluyor mu: **Evet**
- Üçüncü taraflarla paylaşıyor mu: **Hayır**
- Aktarımda şifreli mi: **Evet** (yalnızca HTTPS; release'de düz HTTP kapalı)
- Kullanıcı silme isteyebilir mi: **Evet**, uygulamada (Profil → Hesabımı sil) ve
  [ web üzerinden silme talebi adresi — Play bunu ayrıca istiyor ]

**Toplanan veri türleri**

| Play kategorisi | Veri | Zorunlu/isteğe bağlı | Amaç |
|---|---|---|---|
| Kişisel bilgiler → E-posta adresi | Hesap e-postası | İsteğe bağlı (hesapsız kullanım var) | Hesap yönetimi |
| Kişisel bilgiler → Ad | Görünen ad | İsteğe bağlı | Uygulama işlevi |
| Kişisel bilgiler → Diğer | Doğum yılı; cinsiyet (yalnızca duruş karakterinin görseli için) | İsteğe bağlı | Uygulama işlevi |
| Sağlık ve fitness → Sağlık bilgileri | Duruş özetleri, skor, bölgesel kas yükü; boy, kilo | Cihaz kullanılırsa zorunlu (boy/kilo isteğe bağlı) | Uygulama işlevi |
| Uygulama etkinliği → Diğer | Hedefler, onay kayıtları | Zorunlu | Uygulama işlevi, yasal uyum |
| Cihaz veya diğer kimlikler | Bağlanan duruş cihazının Bluetooth kimliği | Cihaz kullanılırsa zorunlu | Uygulama işlevi |

Toplanmayanlar: konum, kişiler, fotoğraf/video, ses, dosyalar, takvim, mesajlar,
tarama geçmişi, reklam kimliği, finansal bilgi. Reklam ve analiz amacıyla veri
kullanılmıyor. Ham sensör verisi telefonda kalıyor.

## Sağlık uygulamaları beyanı (Health apps declaration)

- Kategori: duruş takibi / genel sağlıklı yaşam (wellness). **Tıbbi cihaz değil**;
  tanı veya tedavi iddiası yok (uygulamada ve öneri kartlarında "tıbbi tavsiye
  değildir" notu var).
- Health Connect kullanılmıyor.
- [ Bitirme projesi/araştırma kapsamında etik kurul onayı bilgisi ]

## İzin açıklamaları

| İzin | Neden |
|---|---|
| `BLUETOOTH_SCAN` (`neverForLocation`), `BLUETOOTH_CONNECT` | KILYA duruş cihazını bulmak ve bağlanmak; konum çıkarılmıyor |
| `BLUETOOTH`, `BLUETOOTH_ADMIN`, `ACCESS_FINE_LOCATION` (yalnızca Android 10–11) | Bu sürümlerde BLE taraması konum izni olmadan çalışmıyor |
| `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_CONNECTED_DEVICE` | Uygulama arka plandayken cihaz bağlantısını ve duruş takibini sürdürmek; kalıcı bildirimle |
| `POST_NOTIFICATIONS` | Takip sürerken kalıcı bildirim (Android 13+) |
| `INTERNET` | Verilerin sunucuya gönderilmesi |

**Ön plan servisi beyanı (connectedDevice):** Kullanıcı duruş takibini
başlattığında, takılı Bluetooth cihazından gelen veriyi işlemek için servis çalışır;
bildirimde "İzlemeyi durdur" düğmesi vardır. Video: [ çekilecek ]

## Hedef kitle

18 yaş ve üstü. [ etik kurul onayına göre kesinleşecek ]
