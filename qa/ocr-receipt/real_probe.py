"""Can local thresholding read the real receipt photo? A prototype before any Kotlin.

The failure: a bright sheet on a dark table. One global Otsu puts the table on the ink side, the row
profile sees one huge band, and the page collapses to a few rows.

This tries, in order:
  1. paper box from the bright side, then global Otsu inside it (what was reverted),
  2. Sauvola inside the box (local mean and deviation, window scaled to the page),
  3. no box, Sauvola over the whole photo.
Each is scored on rows found and character error against a hand transcription of the visible lines.
"""
import sys
import unicodedata

import numpy as np
from PIL import Image, ImageFilter

sys.path.insert(0, '/tmp/aon/pkg')
from arabic_ocr_nano.recognizer import Ours

# What is legible on the photo, line by line, as it appears (Arabic on the right, prices on the left
# of the printed line). Only the lines that can be read at this resolution are listed.
TRUTH_LINES = [
    'BALCONA',
    'Balacon Restaurant',
    'Welcome To Balcona Cafe and Restaurant',
    'Outlet: Balcona',
    'Table: 15 Date: 07/05/2019',
    'Guests: 4 Shift: Afternoon',
    'Order Type: Eat In Serial#: 246614',
    'Taken by: cash',
    'Customer: Minimum 200, Minimum',
    'Opening Time: 12:55',
    '26.00',
    '56.00',
    '105.00',
    '70.00',
    '105.00',
    '25.00',
    '50.00',
    '35.00',
    '75.00',
    '35.00',
    '35.00',
    '95.00',
    'Sub Total 812.00',
    '* VAT 14% 113.68',
    'Balance Due 925.68',
    'Thank you for visit',
]


def norm(s):
    s = unicodedata.normalize('NFC', s).replace('\u0640', '')
    return ' '.join(s.split()).lower()


def cer(truth, got):
    a, b = norm(truth), norm(got)
    prev = list(range(len(b) + 1))
    for i, ca in enumerate(a, 1):
        cur = [i]
        for j, cb in enumerate(b, 1):
            cur.append(min(prev[j] + 1, cur[j - 1] + 1, prev[j - 1] + (ca != cb)))
        prev = cur
    return prev[-1], len(a)


def box_blur(a, r):
    """Mean of a (2r+1) square, from an integral image."""
    h, w = a.shape
    ii = np.zeros((h + 1, w + 1), np.float64)
    ii[1:, 1:] = np.cumsum(np.cumsum(a.astype(np.float64), 0), 1)
    y0 = np.clip(np.arange(h) - r, 0, h)
    y1 = np.clip(np.arange(h) + r + 1, 0, h)
    x0 = np.clip(np.arange(w) - r, 0, w)
    x1 = np.clip(np.arange(w) + r + 1, 0, w)
    total = ii[y1][:, x1] - ii[y0][:, x1] - ii[y1][:, x0] + ii[y0][:, x0]
    n = (y1 - y0)[:, None] * (x1 - x0)[None, :]
    return total / np.maximum(n, 1)


def flatten(g):
    bg = box_blur(g, max(8, g.shape[1] // 30))
    return np.clip(g / np.maximum(bg, 1) * 210.0, 0, 255).astype(np.uint8)


def otsu(g):
    hist = np.bincount(g.ravel(), minlength=256).astype(np.float64)
    total, sum_all = g.size, np.dot(np.arange(256), hist)
    w0 = np.cumsum(hist)
    w1 = total - w0
    sum0 = np.cumsum(hist * np.arange(256))
    with np.errstate(divide='ignore', invalid='ignore'):
        m0, m1 = sum0 / w0, (sum_all - sum0) / w1
        var = np.nan_to_num(w0 * w1 * (m0 - m1) ** 2)
    return int(np.argmax(var))


def sauvola_ink(g, window_div=12, k=0.2, r=128.0):
    """Sauvola: a pixel is ink when it is k standard deviations below the local mean."""
    win = max(15, g.shape[1] // window_div)
    r_ = max(3, win // 2)
    mean = box_blur(g, r_)
    sq = box_blur(g.astype(np.float64) ** 2, r_)
    std = np.sqrt(np.maximum(sq - mean ** 2, 0))
    thr = mean * (1 + k * (std / 128.0 - 1))
    return (g < thr)


def rows_from_ink(ink, min_frac=0.004, merge_div=400, min_h=6):
    prof = ink.sum(1)
    thr = max(2, int(ink.shape[1] * min_frac))
    bands, start = [], None
    for y, on in enumerate(prof > thr):
        if on and start is None:
            start = y
        elif not on and start is not None:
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


def crops(g, ink, bands, pad_frac=0.25):
    out = []
    for y0, y1 in bands:
        pad = max(2, int((y1 - y0) * pad_frac))
        a, b = max(0, y0 - pad), min(g.shape[0], y1 + pad)
        cols = np.where(ink[a:b].any(0))[0]
        x0, x1 = (int(cols.min()), int(cols.max()) + 1) if len(cols) else (0, g.shape[1])
        out.append(g[a:b, x0:x1])
    return out


def paper_box(g):
    t = otsu(g)
    bright = g > t
    rows = bright.sum(1)
    cols = bright.sum(0)
    row_floor = rows.max() * 0.35
    col_floor = cols.max() * 0.35
    ys = np.where(rows >= row_floor)[0]
    xs = np.where(cols >= col_floor)[0]
    if len(ys) < 2 or len(xs) < 2:
        return None
    return int(xs[0]), int(ys[0]), int(xs[-1]) + 1, int(ys[-1]) + 1


def run(name, g, ink, bands):
    rec = Ours('/tmp/aon/rec.onnx', dev='cpu')
    cs = crops(g, ink, bands)
    texts = rec(cs) if cs else []
    text = '\n'.join(texts)
    edits, total = cer(' '.join(TRUTH_LINES), text)
    hits = 0
    got = [norm(x) for x in texts]
    for t in TRUTH_LINES:
        if norm(t) in got:
            hits += 1
    print('%-34s rows %2d/%d  lines exact %2d/%d  CER %5.1f%%' % (name, len(bands), len(TRUTH_LINES), hits, len(TRUTH_LINES), edits * 100.0 / total))
    return text


def main():
    path = sys.argv[1] if len(sys.argv) > 1 else '/downloads/receipt-public-mfyoum.png'
    g0 = np.asarray(Image.open(path).convert('L'))
    print('image', path, g0.shape)

    # 1. paper box + global Otsu (what was reverted)
    b = paper_box(g0)
    if b:
        x0, y0, x1, y1 = b
        g = g0[y0:y1, x0:x1]
        flat = flatten(g)
        ink = flat < otsu(flat)
        run('box + global Otsu', flat, ink, rows_from_ink(ink))

    # 2. paper box + Sauvola
    if b:
        x0, y0, x1, y1 = b
        g = g0[y0:y1, x0:x1]
        flat = flatten(g)
        ink = sauvola_ink(flat)
        run('box + Sauvola', flat, ink, rows_from_ink(ink))

    # 3. whole photo + Sauvola, no box
    flat = flatten(g0)
    ink = sauvola_ink(flat)
    run('no box + Sauvola', flat, ink, rows_from_ink(ink))

    # 4. whole photo + Sauvola on the raw grey, no flattening
    ink = sauvola_ink(g0.astype(np.uint8))
    run('no box, no flatten, Sauvola', g0.astype(np.uint8), ink, rows_from_ink(ink))


if __name__ == '__main__':
    main()
