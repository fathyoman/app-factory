import numpy as np
from PIL import Image

src = open('/tmp/real_ocr.py').read().split('def main()')[0]
exec(src)


def rows_profile_otsu(ink, min_h=6, merge_div=400):
    """Band the rows with a threshold chosen from the profile itself, not from a fixed share of the
    width: a photo's background makes a few pixels of ink on every row, so a fixed 0.4% never sees a
    gap, while the profile's own two modes are "a row of text" and "between two lines"."""
    prof = ink.sum(1).astype(np.float64)
    if prof.max() <= 0:
        return []
    scaled = (prof / prof.max() * 255).astype(np.uint8)
    t = otsu(scaled) / 255.0 * prof.max()
    t = max(t, prof.max() * 0.06)
    bands, start = [], None
    for y, v in enumerate(prof > t):
        if v and start is None:
            start = y
        elif not v and start is not None:
            bands.append([start, y])
            start = None
    if start is not None:
        bands.append([start, len(prof)])
    merged = []
    for b in bands:
        if merged and b[0] - merged[-1][1] <= max(2, ink.shape[0] // merge_div):
            merged[-1][1] = b[1]
        else:
            merged.append(b)
    return [tuple(b) for b in merged if b[1] - b[0] >= min_h]


g0 = np.asarray(Image.open('/downloads/receipt-public-mfyoum.png').convert('L'))
x0, y0, x1, y1 = paper_box(g0)
g = g0[y0:y1, x0:x1]
flat = flatten(g)
for name, ink in [('global', flat < otsu(flat)), ('sauvola', sauvola_ink(flat))]:
    bands = rows_profile_otsu(ink)
    print(name, 'profile-Otsu bands:', len(bands), bands[:6])

# and the same on the synthetic photographed copy, which must not get worse
g2 = np.asarray(Image.open('/tmp/receipt_photo.jpg').convert('L'))
f2 = flatten(g2)
for name, ink in [('synthetic global', f2 < otsu(f2)), ('synthetic sauvola', sauvola_ink(f2))]:
    bands = rows_profile_otsu(ink)
    print(name, 'profile-Otsu bands:', len(bands))
