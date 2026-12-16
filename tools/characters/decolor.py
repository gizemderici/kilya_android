import sys, os, colorsys
import numpy as np
from PIL import Image

def hsv_arrays(a):
    rgb = a[..., :3].astype(np.float32) / 255
    mx = rgb.max(-1); mn = rgb.min(-1); d = mx - mn
    s = np.where(mx > 0, d / np.maximum(mx, 1e-6), 0)
    r, g, b = rgb[..., 0], rgb[..., 1], rgb[..., 2]
    h = np.zeros_like(mx)
    m = d > 1e-6
    rc = (mx == r) & m; gc = (mx == g) & m & ~rc; bc = m & ~rc & ~gc
    h[rc] = ((g - b)[rc] / d[rc]) % 6
    h[gc] = ((b - r)[gc] / d[gc]) + 2
    h[bc] = ((r - g)[bc] / d[bc]) + 4
    return h / 6, s, mx

def decolor(path, skin):
    im = Image.open(path).convert('RGBA'); a = np.array(im).astype(np.float32)
    h, s, v = hsv_arrays(a)
    sk = np.array(skin, np.float32) / 255
    _, sks, skv = hsv_arrays(np.array([[list(skin) + [255]]], np.uint8))
    sks = float(sks[0, 0]); skv = float(skv[0, 0])
    opaque = a[..., 3] > 0
    # Yeşil (karın): ten tonunda hiç yok, az doygun olsa da boyadır
    green = np.clip((s - 0.08) / 0.15, 0, 1) * ((h > 0.13) & (h < 0.5))
    # Sarı: tenden daha sarı tonda ve doygun
    yellow = np.clip((s - 0.22) / 0.2, 0, 1) * ((h > 0.095) & (h <= 0.13))
    # Turuncu/kırmızı: tenle aynı tonda, ancak çok daha doygun
    red = np.clip((s - (sks + 0.12)) / 0.25, 0, 1) * ((h <= 0.095) | (h > 0.9))
    k = np.clip(green + yellow + red, 0, 1) * opaque
    # Gölgeyi koru ama kas çizgileri kahverengiye dönmesin
    shade = np.clip(v / 0.95, 0.82, 1.02)[..., None]
    target = np.clip(sk[None, None, :] * shade, 0, 1) * 255
    out = a.copy()
    out[..., :3] = a[..., :3] * (1 - k[..., None]) + target * k[..., None]
    return Image.fromarray(out.astype(np.uint8), 'RGBA'), Image.fromarray((k * 255).astype(np.uint8), 'L')

if __name__ == '__main__':
    src, dst, r, g, b = sys.argv[1], sys.argv[2], *map(int, sys.argv[3:6])
    img, mask = decolor(src, (r, g, b))
    img.save(dst); mask.save(dst.replace('.png', '_mask.png'))
