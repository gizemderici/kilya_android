# KILYA Gizlilik Politikası — TASLAK

> **Taslak (İş 15.2).** Hukuki görüş değildir; yayından önce bir uzmana
> gösterilmeli. Uygulama içindeki KVKK aydınlatma ve açık rıza metinleriyle
> (`strings.xml`, sürüm `CONSENT_VERSION`) **aynı** olmalı; biri değişirse diğeri
> de değişir. `[ ]` ile işaretli yerler karar bekliyor.

Son güncelleme: [ tarih ] · Metin sürümü: 2026-09

## Biz kimiz

KILYA, duruşu izleyen giyilebilir bir cihaz ve mobil uygulamadan oluşan bir
lisans bitirme projesidir. Veri sorumlusu: KILYA projesi ekibi (Gizem Derici,
Mert Kaan Çukadar, Ensar Arif Sağbaş).
İletişim: [ ekip e-posta adresi ]

KILYA tıbbi cihaz değildir; tanı veya tedavi amacıyla kullanılamaz.

## Hangi verileri işliyoruz

| Veri | Neden | Zorunlu mu |
|---|---|---|
| E-posta adresi ve parola (sunucuda yalnızca özeti) | Hesap ve giriş | Hesap açarsan evet; hesapsız da kullanılabilir |
| Ad, doğum yılı, boy, kilo | Profil, ileride kas yükü tahmini | Hayır |
| Cinsiyet (kadın/erkek) | Yalnızca uygulamadaki duruş karakterinin kadın ya da erkek çizimle gösterilmesi; hesaplamalarda kullanılmaz | Hayır (seçilmezse kadın karakter gösterilir) |
| Saat dilimi | Günlük istatistiklerin doğru güne yazılması | Evet (telefondan otomatik) |
| Hedefler | Günlük hedef ve öneriler | Evet |
| Onay kayıtları (hangi metin, ne zaman) | KVKK gereği onayın kanıtı | Evet |
| Cihaz bilgisi (Bluetooth kimliği, yazılım sürümü) | Cihazı hesabına bağlamak | Cihaz kullanılırsa evet |
| **Duruş özetleri** (dakikalık iyi/kötü duruş süresi, ortalama açılar, skor, uyarı sayısı, bölgesel yük) | Duruşu izlemek, uyarmak, istatistik göstermek | Cihaz kullanılırsa evet; **sağlık verisi, açık rızayla** |
| Oturum bilgisi (tarayıcı/uygulama tanımı) | Oturumları yönetmek, güvenlik | Evet |

**Toplamadıklarımız:** konum, rehber, fotoğraf, reklam kimliği. Ham sensör verisi
telefonundan çıkmaz; telefonda dakikalık özete çevrilir. Reklam, analiz ya da çökme
raporlama aracı kullanılmıyor.

## Hukuki sebep

Sağlık verisi özel nitelikli kişisel veridir (KVKK md. 6) ve yalnızca **açık
rızanla** işlenir. Hesap verileri sözleşmenin ifası (uygulamanın çalışması) için
işlenir. Anonimleştirilmiş verinin araştırmada kullanımı ayrı ve **isteğe bağlı**
bir onaya bağlıdır; varsayılan olarak kapalıdır.

## Nerede saklanıyor

Telefonunda ve proje sunucusunda. Telefonla sunucu arasında şifreli bağlantı
(HTTPS) kullanılır; oturum anahtarları telefonda şifreli saklanır. Telefon
verileri bulut yedeğine ve yeni telefona aktarıma girmez.
Sunucunun bulunduğu ülke: [ karar bekliyor — yurt dışı aktarım varsa ayrıca
açık rıza gerekir ]

> **Not:** Etik kurul gönüllü olur formu verilerin geliştiricilerin kişisel
> bilgisayarlarında saklanacağını söylüyor (Android yol haritası Ek C #25). Bu
> politika yayımlanmadan önce form ile uyumlu hâle getirilmeli.

## Ne kadar süre saklıyoruz

| Veri | Süre |
|---|---|
| Dakikalık duruş özetleri | 12 ay |
| Günlük özetler | Hesap silinene kadar |
| Düşme olayları (ileride) | 24 ay |
| Süresi dolmuş oturum kayıtları | 30 gün |
| Hiç veri göndermemiş hesapsız kullanım | 90 gün |
| Telefondaki gönderilmiş dakikalar | 7 gün |

Hesabını silersen tüm verilerin sunucudan ve telefondan hemen silinir.

## Kimlerle paylaşıyoruz

Verilerini kimseye satmıyor, kimseyle paylaşmıyoruz. Araştırma onayı verdiysen yalnızca
anonimleştirilmiş özetler (adın, e-postan ve seni tanıtabilecek bilgiler
ayrılarak) KILYA bitirme projesi araştırmasında kullanılabilir.
[ Google ile giriş eklenirse: Google'a giden bilgiler ]

## Hakların (KVKK md. 11)

Uygulamada **Profil** bölümünden:
- Bilgilerini görebilir ve düzeltebilirsin.
- Tüm verilerini **dışa aktarabilirsin** (JSON dosyası).
- Onaylarını **geri alabilirsin.** Sağlık verisi onayını geri alırsan yeni duruş
  verisi kaydedilmez.
- **Hesabını silebilirsin**; tüm verilerin kalıcı olarak silinir.

Diğer talepler için: [ iletişim adresi ]

## Değişiklikler

Bu metin değişirse uygulama yeni sürümü gösterir ve onayını yeniden ister.
