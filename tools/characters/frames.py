import sys, os
from PIL import Image
src, out = sys.argv[1], sys.argv[2]
names = sorted(os.listdir(os.path.join(src, 'Kadin-Karakter')))
assert len(names) == 10, names
sets = {'female': 'Kadin-Karakter', 'male': 'Erkek-Karakter'}
W, H = 1159, 1358
frames = {}
for key, folder in sets.items():
    for i, n in enumerate(sorted(os.listdir(os.path.join(src, folder)))):
        im = Image.open(os.path.join(src, folder, n)).convert('RGBA')
        canvas = Image.new('RGBA', (W, H), (0, 0, 0, 0))
        canvas.paste(im, (0, H - im.size[1]))  # alta hizala (kalçadan kesik)
        frames[(key, i)] = canvas
# Tüm karelerin ortak kadrajı: karakter kare değişince yerinden oynamasın
boxes = [f.getchannel('A').getbbox() for f in frames.values()]
box = (min(b[0] for b in boxes), min(b[1] for b in boxes), max(b[2] for b in boxes), H)
TARGET_H = 720
total = 0
for (key, i), f in frames.items():
    c = f.crop(box)
    w = round(c.size[0] * TARGET_H / c.size[1])
    c = c.resize((w, TARGET_H), Image.LANCZOS)
    p = os.path.join(out, f'posture_{key}_{i:02d}.webp')
    c.save(p, 'WEBP', quality=88, method=6)
    total += os.path.getsize(p)
print('kadraj', box, 'boyut', (w, TARGET_H), 'toplam KB', total // 1024)
