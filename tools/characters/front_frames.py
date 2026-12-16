"""Skor kartı için önden 5 kademe (sola yük yüksek → dengeli → sağa yük yüksek):
sabit kas renkleri silinir, kareler ortak kadraja hizalanıp WebP'ye çevrilir
(`posture_front_{female,male}_N.webp`)."""
import os, sys
import numpy as np
from PIL import Image
sys.path.insert(0, os.path.dirname(__file__))
from decolor import decolor

SKIN = {'female': (253, 215, 182), 'male': (254, 210, 169)}

def build(src_dir, out):
    for folder, key in [('Kadin-Karakter', 'female'), ('Erkek-Karakter', 'male')]:
        names = sorted(os.listdir(os.path.join(src_dir, folder)))
        ims = [decolor(os.path.join(src_dir, folder, n), SKIN[key])[0] for n in names]
        W = max(i.size[0] for i in ims); H = max(i.size[1] for i in ims)
        canvases = []
        for im in ims:
            c = Image.new('RGBA', (W, H), (0, 0, 0, 0)); c.paste(im, (0, H - im.size[1])); canvases.append(c)
        boxes = [np.array(c.getchannel('A')) for c in canvases]
        ys, xs = np.where(np.maximum.reduce(boxes) > 10)
        box = (xs.min(), ys.min(), xs.max() + 1, ys.max() + 1)
        for i, c in enumerate(canvases):
            c = c.crop(box); w = round(c.size[0] * 720 / c.size[1])
            c.resize((w, 720), Image.LANCZOS).save(os.path.join(out, f'posture_front_{key}_{i}.webp'), 'WEBP', quality=88, method=6)
        print(key, names, box)

if __name__ == '__main__':
    build(sys.argv[1], sys.argv[2])
