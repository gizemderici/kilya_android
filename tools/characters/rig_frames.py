"""Rig v1 karelerini (tools/characters/rig_v1, 2048×1536, kalça sabit) uygulamaya
hazırlar. Her görünüm ve cinsiyet için TEK sabit kadraj (bütün karelerin ortak
alfa sınırı) kullanılır; kareye göre kırpma yapılmaz, yoksa sabit kalça ekranda
oynar. Çıktı yüksekliği 720 px, WebP.

Adlandırma (açı = 3 × (sıra − 10)):
  posture_side_{female,male}_NN   NN 00..25 → −30° (geri) … 0 … +45° (öne)
  posture_front_{female,male}_NN  NN 00..20 → −30° (kişinin soluna) … 0 … +30° (sağına)

Kullanım: python -I tools/characters/rig_frames.py <rig çıktı klasörü> app/src/main/res/drawable-nodpi
"""
import os, sys
import numpy as np
from PIL import Image

H_OUT = 720
G = {'kadin': 'female', 'erkek': 'male'}

def side_files(root, g):
    out = []
    for a in range(-30, 46, 3):
        if a < 0: f = f'{g}/yandan-geriye/{g}-yan-geri-{-a:02d}.png'
        else: f = f'{g}/yandan-one/{g}-yan-on-{a:02d}.png'
        out.append(os.path.join(root, f))
    return out

def front_files(root, g):
    out = []
    for a in range(-30, 31, 3):
        if a < 0: f = f'{g}/onden-sola/{g}-on-sol-{-a:02d}.png'
        elif a == 0: f = f'{g}/referans/{g}-on-dik-00.png'
        else: f = f'{g}/onden-saga/{g}-on-sag-{a:02d}.png'
        out.append(os.path.join(root, f))
    return out

def export(files, out_dir, prefix):
    ims = [Image.open(f).convert('RGBA') for f in files]
    union = np.maximum.reduce([np.array(i.getchannel('A')) for i in ims])
    ys, xs = np.where(union > 10)
    box = (int(xs.min()), int(ys.min()), int(xs.max()) + 1, int(ys.max()) + 1)
    total = 0
    for n, im in enumerate(ims):
        c = im.crop(box)
        w = round(c.size[0] * H_OUT / c.size[1])
        p = os.path.join(out_dir, f'{prefix}_{n:02d}.webp')
        c.resize((w, H_OUT), Image.LANCZOS).save(p, 'WEBP', quality=85, method=6)
        total += os.path.getsize(p)
    return box, (w, H_OUT), total

if __name__ == '__main__':
    root, out = sys.argv[1], sys.argv[2]
    grand = 0
    for g, en in G.items():
        for view, files in [('side', side_files(root, g)), ('front', front_files(root, g))]:
            box, size, total = export(files, out, f'posture_{view}_{en}')
            grand += total
            print(view, en, len(files), 'kadraj', box, 'boyut', size, 'KB', total // 1024)
    print('toplam KB', grand // 1024)
