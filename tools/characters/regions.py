"""Kas yükü kartı için taban görseller ve bölge maskeleri (8 bölge).
Önden: renksiz 'Dengeli' karakter; karın ön (sağ/sol) yeşil kas alanından,
karın yan (sağ/sol) aynı satırlarda gövdenin kalan yanlarından.
Yandan: dik karakter (sağa bakar = kişinin sol yanı); bel bölgesi satırlarında
sırt kenarından gövde derinliğinin %0-25'i orta bel, %25-50'si yan bel.
"""
import sys, os
import numpy as np
from PIL import Image, ImageFilter
sys.path.insert(0, os.path.dirname(__file__))
from decolor import decolor, hsv_arrays

H_OUT = 720

def crop_box(alpha):
    ys, xs = np.where(alpha > 10)
    return xs.min(), ys.min(), xs.max() + 1, ys.max() + 1

def save_set(base, masks, box, out, prefix):
    w = round((box[2] - box[0]) * H_OUT / (box[3] - box[1]))
    base.crop(box).resize((w, H_OUT), Image.LANCZOS).save(os.path.join(out, prefix + '.webp'), 'WEBP', quality=88, method=6)
    for name, m in masks.items():
        img = Image.fromarray((np.clip(m, 0, 1) * 255).astype(np.uint8), 'L').filter(ImageFilter.GaussianBlur(4))
        img = img.crop(box).resize((w, H_OUT), Image.LANCZOS)
        rgba = Image.new('RGBA', img.size, (255, 255, 255, 0)); rgba.putalpha(img)
        rgba.save(os.path.join(out, f'{prefix}_{name}.webp'), 'WEBP', lossless=True)
    return w

def torso_run(body_row, cx):
    """Satırda cx'i içeren kesintisiz gövde aralığı."""
    if not body_row[cx]:
        return None
    l = cx
    while l > 0 and body_row[l - 1]: l -= 1
    r = cx
    while r < len(body_row) - 1 and body_row[r + 1]: r += 1
    return l, r

def front(src, skin, out, prefix):
    orig = np.array(Image.open(src).convert('RGBA'))
    base, _ = decolor(src, skin)
    h, s, v = hsv_arrays(orig)
    alpha = orig[..., 3] > 200
    green = alpha & (h > 0.13) & (h < 0.5) & (s > 0.15)
    # Karın satırları: yeşilin en yoğun olduğu satırın çevresindeki kesintisiz bant
    # (göğüsteki yeşilimsi gölgeler dışarıda kalsın)
    counts = green.sum(1)
    peak = int(np.argmax(counts)); lim = counts[peak] * 0.35
    y0 = peak
    while y0 > 0 and counts[y0 - 1] > lim: y0 -= 1
    y1 = peak
    while y1 < len(counts) - 1 and counts[y1 + 1] > lim: y1 += 1
    H, W = alpha.shape
    # Gövdenin ortası: karakterin yatay ortası (simetrik, bize bakıyor)
    ax = np.where(alpha.any(0))[0]; cx = int((ax.min() + ax.max()) / 2)
    torso = np.zeros((H, W), bool)
    for y in range(y0, y1 + 1):
        run = torso_run(alpha[y], cx)
        if run: torso[y, run[0]:run[1] + 1] = True
    # Karın ön: yalnızca gövde içindeki yeşil; ortaya göre simetrik genişlik
    ys, xs = np.where(green & torso)
    half = np.percentile(np.abs(xs - cx), 95)
    rect = np.zeros((H, W), np.float32); obl = np.zeros((H, W), np.float32)
    for y in range(y0, y1 + 1):
        run = torso_run(alpha[y], cx)
        if not run: continue
        l, r = run
        g0, g1 = int(cx - half), int(cx + half)
        rect[y, max(l, g0):min(r, g1) + 1] = 1
        obl[y, l:max(l, g0)] = 1; obl[y, min(r, g1) + 1:r + 1] = 1
    # Kişinin sağı ekranın solunda (karakter bize bakıyor)
    left = np.zeros((H, W), bool); left[:, :cx] = True
    masks = {
        'karin_on_sag': rect * left, 'karin_on_sol': rect * ~left,
        'karin_yan_sag': obl * left, 'karin_yan_sol': obl * ~left,
    }
    return save_set(base, masks, crop_box(orig[..., 3]), out, prefix)

def side(src, rows, out, prefix):
    img = Image.open(src).convert('RGBA'); a = np.array(img)
    alpha = a[..., 3] > 200
    H, W = alpha.shape
    mid = np.zeros((H, W), np.float32); lat = np.zeros((H, W), np.float32)
    r0, r1 = rows
    for y in range(r0, r1):
        xs = np.where(alpha[y])[0]
        if len(xs) < 20: continue
        back, front_ = xs.min(), xs.max()
        depth = front_ - back
        # Bel satırlarının uçlarında yumuşak başla/bit
        t = min(y - r0, r1 - y) / max((r1 - r0) * 0.2, 1)
        k = min(1.0, t)
        mid[y, back:back + int(depth * 0.25)] = k
        lat[y, back + int(depth * 0.25):back + int(depth * 0.5)] = k
    mid *= alpha; lat *= alpha
    return save_set(img, {'orta_bel': mid, 'yan_bel': lat}, crop_box(a[..., 3]), out, prefix)

def back(src, skin, out, prefix):
    """Arkadan karakter: sütyen ile tayt arasındaki açık bel bandında omurganın
    iki yanı orta bel, dış kenarlar yan bel. Arkadan bakıldığı için kişinin
    sağı ekranın sağında."""
    img = Image.open(src).convert('RGBA'); a = np.array(img)
    alpha = a[..., 3] > 200
    H, W = alpha.shape
    ax = np.where(alpha.any(0))[0]; cx = int((ax.min() + ax.max()) / 2)
    sk = np.array(skin, np.float32)
    rgb = a[..., :3].astype(np.float32)
    is_skin = (np.sqrt(((rgb - sk) ** 2).sum(-1)) < 70) & alpha
    # Ortadaki sütunda en uzun kesintisiz ten bandı (gövdenin orta yüksekliğinde)
    col = is_skin[:, cx - 3:cx + 4].mean(1) > 0.5
    lo, hi = int(H * 0.35), int(H * 0.85)
    best, cur, start = (0, 0), 0, 0
    for y in range(lo, hi):
        if col[y]:
            if cur == 0: start = y
            cur += 1
            if cur > best[1] - best[0]: best = (start, y + 1)
        else:
            cur = 0
    r0, r1 = best
    mid = np.zeros((H, W), np.float32); lat = np.zeros((H, W), np.float32)
    # Kollar gövdeye değiyorsa satır aralığı kolu da içerir: genişliği belin en
    # dar yerine göre sınırla
    halves = [((run[1] - run[0]) / 2) for y in range(r0, r1) if (run := torso_run(alpha[y], cx))]
    max_half = min(halves) * 1.12
    for y in range(r0, r1):
        run = torso_run(alpha[y], cx)
        if not run: continue
        half = min((run[1] - run[0]) / 2, max_half)
        l, r = int(cx - half), int(cx + half)
        inner = int(half * 0.42)  # omurganın iki yanı
        t = min(y - r0, r1 - y) / max((r1 - r0) * 0.15, 1); k = min(1.0, t)
        mid[y, cx - inner:cx + inner] = k
        lat[y, l:cx - inner] = k; lat[y, cx + inner:r + 1] = k
    mid *= is_skin; lat *= is_skin
    right = np.zeros((H, W), bool); right[:, cx:] = True  # kişinin sağı = ekranın sağı
    masks = {
        'orta_bel_sag': mid * right, 'orta_bel_sol': mid * ~right,
        'yan_bel_sag': lat * right, 'yan_bel_sol': lat * ~right,
    }
    print('  bel bandi', r0, r1)
    return save_set(img, masks, crop_box(a[..., 3]), out, prefix)

if __name__ == '__main__':
    root, out = sys.argv[1], sys.argv[2]
    Y = os.path.join(root, 'KILYA-Yuk-Dagilimi-Karakterleri'); Dd = os.path.join(root, 'KILYA-Durus-Karakterleri')
    print('on kadin', front(os.path.join(Y, 'Kadin-Karakter', '03-Dengeli.png'), (253, 215, 182), out, 'loadmap_front_female'))
    print('on erkek', front(os.path.join(Y, 'Erkek-Karakter', '03-Dengeli.png'), (254, 210, 169), out, 'loadmap_front_male'))
    A = os.path.join(root, 'KILYA-Arka-Durus-Karakterleri')
    print('arka kadin', back(os.path.join(A, 'kadin-arkadan.png'), (247, 200, 165), out, 'loadmap_back_female'))
    print('arka erkek', back(os.path.join(A, 'erkek-arkadan.png'), (247, 196, 158), out, 'loadmap_back_male'))
