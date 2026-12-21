"""Erkek karakterin önden/arkadan kısa üstünü (büstiyer) yandan görünümdeki gibi
bele kadar inen beyaz atlete çevirir.

    python -I tank_top.py <girdi.png|webp> <çıktı> front|back

Satır satır çalışır: üstün beyaz alanı (askılar + kısa üst) atletin yan
sınırlarını, altındaki gövde (saydam boşluğa kadar) bel bölümünü verir; tayt
bandına kadar doldurulur. Yaka U biçiminde; arkada daha yüksek. Ten piksellerine
kumaş rengi verilir (gövdenin genel gölgesi korunur, kas çizgileri yumuşatılır),
mevcut beyaz pikseller olduğu gibi kalır. Tene değen kenara ince gri çizgi.
"""
import sys

import numpy as np
sys.stdout.reconfigure(encoding="utf-8")
from PIL import Image, ImageFilter


def run_at(row, cx):
    if not row[cx]:
        return None
    l = cx
    while l > 0 and row[l - 1]:
        l -= 1
    r = cx
    while r < len(row) - 1 and row[r + 1]:
        r += 1
    return l, r


def main(src, dst, view):
    img = Image.open(src).convert('RGBA')
    a = np.array(img).astype(np.float32)
    rgb, alpha = a[..., :3], a[..., 3] > 128
    H, W = alpha.shape
    mx, mn = rgb.max(-1), rgb.min(-1)
    sat = (mx - mn) / np.maximum(mx, 1)
    # kumaş: açık ve mavimsi/griye yakın (ten turuncu, doygun)
    white = alpha & (mx > 200) & ((sat < 0.12) | (rgb[..., 2] >= rgb[..., 0]))

    ax = np.where(alpha.any(0))[0]
    cx = int(round((ax.min() + ax.max()) / 2))
    rows = np.where(white.any(1))[0]
    # Üst kısım: yukarıdan aşağı ilk beyaz satırlar (askılar); tayt: ortadaki sütunda
    # kısa üstün altından sonraki ilk beyaz
    col = white[:, cx - 2:cx + 3].any(1)
    # askılar: ortadan uzak beyaz (gözlerin akı ortaya yakın, başın içinde)
    xx = np.arange(W)[None, :]
    # yarı saydam askı ucu tenin üstünde daha doygun görünür: askı için gevşek eşik
    strap = alpha & (mx > 200) & (sat < 0.4)
    far = strap & (np.abs(xx - cx) > W * 0.12)
    top_white = [y for y in np.where(far.any(1))[0] if H * 0.2 < y < H * 0.6]
    y_top = int(min(top_white))
    ys_col = np.where(col)[0]
    bra_rows = ys_col[ys_col < H * 0.6]
    y_bra_bot = int(bra_rows.max())
    y_waist = int(ys_col[ys_col > y_bra_bot + 10].min())

    # Kısa üstün en alt satırındaki genişlik: bel bölümünde kolları dışarıda bırakmak için
    bw = np.where(white[y_bra_bot - 3])[0]
    lim_l, lim_r = bw.min(), bw.max()

    # Askıların iç kenarı (yaka genişliği): üstten 15 satır aşağıda ortanın iki yanındaki beyaz
    yy = y_top + 15
    xs = np.where(white[yy])[0]
    inner_l = xs[xs < cx].max() if (xs < cx).any() else cx - 100
    inner_r = xs[xs > cx].min() if (xs > cx).any() else cx + 100
    hw = (inner_r - inner_l) / 2 + 2
    depth = (y_bra_bot - y_top) * (0.42 if view == 'front' else 0.12)

    # Satır başına sol/sağ sınır; sonra satırlar boyunca yumuşatılır (askı
    # uçlarındaki ince çizgiler ve kısa üstün altındaki basamak kalmasın).
    y_end = y_waist + 40
    L = np.full(H, -1.0); R = np.full(H, -1.0)
    for y in range(y_top, y_end):
        src_w = strap[y] if y < y_top + 40 else white[y]
        wx = np.where(src_w & (np.arange(W) > lim_l - 60) & (np.arange(W) < lim_r + 60))[0]
        if y <= y_bra_bot and len(wx):
            L[y], R[y] = wx.min(), wx.max()
        else:
            run = run_at(alpha[y], cx)
            if run:
                L[y], R[y] = max(run[0], lim_l - 40), min(run[1], lim_r + 40)
    ys = np.arange(y_top, y_end)
    ok = L[ys] >= 0
    for arr in (L, R):
        v = arr[ys].copy()
        v[~ok] = np.interp(ys[~ok], ys[ok], v[ok])
        k = 25
        pad = np.pad(v, k, mode='edge')
        arr[ys] = [np.median(pad[i:i + 2 * k + 1]) for i in range(len(v))]

    shirt = np.zeros((H, W), bool)
    xx = np.arange(W)
    for y in ys:
        l, r = int(round(L[y])), int(round(R[y]))
        if r <= l:
            continue
        x = xx[l:r + 1]
        t = np.clip(1 - ((x - cx) / hw) ** 2, 0, 1)
        neck = y_top + depth * t
        shirt[y, x[y >= neck]] = True
    # Askılar omzun üst kenarına kadar çıkar (yarım kalmış askı ucu görünmesin):
    # askı sütunlarında gövdenin ilk satırından y_top'a kadar doldur
    l0, r0 = int(L[y_top]), int(R[y_top])
    for a_, b_ in ((l0, inner_l + 1), (inner_r, r0 + 1)):
        for x in range(a_, b_):
            col_a = np.where(alpha[y_top - 120:y_top + 1, x])[0]
            if len(col_a):
                shirt[y_top - 120 + col_a.min():y_top + 1, x] = True
    shirt &= alpha
    # Alt kenar: her sütunda tayt bandına (beyaz) kadar; bandın üstüne binme
    pants = white & (np.arange(H)[:, None] > y_waist - 40)
    first = np.where(pants.any(0), pants.argmax(0), H)
    shirt &= np.arange(H)[:, None] < first[None, :]

    # kumaş rengi
    base = np.median(rgb[white & (np.arange(H)[:, None] < y_bra_bot) & (np.arange(H)[:, None] > y_top + 30)], 0)
    lum = rgb.mean(-1)
    lum_b = np.array(Image.fromarray(np.clip(lum, 0, 255).astype(np.uint8)).filter(ImageFilter.GaussianBlur(28))).astype(np.float32)
    # Atletin tamamı yeniden boyanır (eski kısa üstün dikiş ve kenar çizgileri
    # kalmasın); askı uçlarındaki ince beyaz kenar dışarıda kalır.
    skin = shirt
    shade = np.zeros((H, W), np.float32)
    # yanlara doğru hafif mavimsi gölge (kumaş kıvrımı)
    edge = np.zeros((H, W), np.float32)
    for y in range(H):
        xs = np.where(shirt[y])[0]
        if len(xs) < 4:
            continue
        l, r = xs.min(), xs.max()
        d = np.minimum(np.arange(W) - l, r - np.arange(W)) / max((r - l) / 2, 1)
        edge[y] = np.clip(1 - d / 0.3, 0, 1) * 0.08
    fabric = base[None, None, :] * (1 + shade[..., None] - edge[..., None])
    fabric[..., 2] += edge * 40  # gölge mavimsi
    out = a.copy()
    out[..., :3][skin] = np.clip(fabric[skin], 0, 255)

    # tene değen kenarda ince gri çizgi
    m = Image.fromarray((shirt * 255).astype(np.uint8))
    grown = np.array(m.filter(ImageFilter.MaxFilter(5))) > 0
    border = grown & ~shirt & alpha & ~(white & (np.arange(H)[:, None] > y_waist))
    line = np.array([168, 180, 200], np.float32)
    out[..., :3][border] = out[..., :3][border] * 0.35 + line * 0.65

    # kenar yumuşatma: maskeyi bulanıklaştırıp eski ile karıştır
    soft = np.array(m.filter(ImageFilter.GaussianBlur(1.2))).astype(np.float32)[..., None] / 255
    soft = np.where(border[..., None], 1.0, soft)
    final = a * (1 - soft) + out * soft
    final[..., 3] = a[..., 3]
    Image.fromarray(np.clip(final, 0, 255).astype(np.uint8), 'RGBA').save(dst)
    print(f'{src}: üst {y_top}, kısa üst altı {y_bra_bot}, bel {y_waist}, merkez {cx}')


if __name__ == '__main__':
    main(*sys.argv[1:4])
