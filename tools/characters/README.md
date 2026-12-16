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

## Rig v1 (17 Aralık 2026): skor kartındaki eğilen karakter

`rig_v1/` (ChatGPT'nin hazırladığı üreteç, yalnızca görüntü işler): dört kaynak
görseli (yandan dik, renksiz önden; kadın ve erkek) kalçadan sabitlenmiş 2B mesh
bükmesiyle 3° adımlarla eğer; yandan −30…+45°, önden −30…+30°, 2048×1536.
Her kare aynı kaynaktan üretildiği için karakter değişmez, kalça altı piksel
piksel aynı kalır. Uygulamaya alma:

    powershell -File tools/characters/rig_v1/Generate-KilyaRig.ps1 -ReferenceRoot <kaynak> -OutputRoot <çıktı>
    python -I tools/characters/rig_frames.py <çıktı> app/src/main/res/drawable-nodpi

`rig_frames.py` görünüm başına tek sabit kadraj kullanır (kareye göre kırpma
yok) ve `posture_side_*_00..25`, `posture_front_*_00..20` üretir. Eski
`frames.py` ve `front_frames.py` (10 ve 5 karelik ilk çizimler) artık kullanılmıyor.
