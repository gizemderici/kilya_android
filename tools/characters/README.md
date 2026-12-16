# Duruş karakteri görselleri

Kaynak: Drive `KILYA-Durus-Karakterleri` (yandan, 10 kare) ve
`KILYA-Yuk-Dagilimi-Karakterleri` (önden, 5 kademe). Uygulamadaki dosyalar
`app/src/main/res/drawable-nodpi` altında; kaynak değişince yeniden üretilir:

    python -I tools/characters/frames.py <KILYA-Durus-Karakterleri> app/src/main/res/drawable-nodpi
    python -I tools/characters/regions.py <iki klasörün bulunduğu klasör> app/src/main/res/drawable-nodpi

- `frames.py`: yandan kareleri ortak kadraja hizalar, WebP'ye çevirir
  (`posture_side_*`; çıktı adları `posture_*` olarak üretilir, `posture_side_*`
  olarak yeniden adlandırılır). Önden kademeler (`posture_front_*`) aynı
  yöntemle üretildi.
- `decolor.py`: önden karakterdeki sabit kas renklerini tenle değiştirir.
- `regions.py`: kas yükü haritası için renksiz önden ve arkadan taban
  (`loadmap_front_*`, `loadmap_back_*`) ve 8 bölgenin maskeleri
  (`loadmap_*_<bölge>`). Arkadan görseller Drive `Arka Duruş`
  (`kadin-arkadan-referans.png`, `erkek-arkadan-referans.png`); betik bunları
  `KILYA-Arka-Durus-Karakterleri/{kadin,erkek}-arkadan.png` olarak bekler.
