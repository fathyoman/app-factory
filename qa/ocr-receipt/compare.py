"""Score Arabic OCR engines on the receipt from mk_receipt.py, and say what each one got wrong.

Four readings of the same two images (the clean render and the badly photographed copy):
  * tesseract      - tessdata_fast ara, --psm 6 (what the repo ships today)
  * nano-page      - arabic-ocr-nano's own pipeline (det.onnx + rec.onnx + reading order)
  * nano-lines     - rec.onnx only, with our own row-profile segmentation on a flattened page

The last one exists because it is the shape we would actually ship on Android: no OpenCV, no
detector, one ONNX file. It is measured here before any Kotlin is written.

Needs: pip install onnxruntime opencv-python-headless numpy pillow, tesseract on PATH, and the
arabic-ocr-nano package (pip install "arabic-ocr-nano[onnx]" or the repo copied next to this file).

    python3 qa/ocr-receipt/compare.py --models /path/to/arabic-ocr-nano --tessdata /path/to/tessdata
"""
import argparse
import json
import os
import subprocess
import sys
import time
import unicodedata

import numpy as np
from PIL import Image, ImageFilter

TRUTH = """مطعم الشرقاوي
شارع الجيش - طنطا
ت: 01001234567
فاتورة رقم 4821
التاريخ: 20/12/2026
كشري وسط 35.00
حمام مشوي 120.00
سلطة بلدي 25.00
مياه معدنية 10.00
شاي بالنعناع 15.00
الإجمالي 205.00
ضريبة القيمة المضافة 14% 28.70
الصافي 233.70
شكرا لزيارتكم
الأسعار بالجنيه المصري"""

IMAGES = ['/tmp/receipt_clean.png', '/tmp/receipt_photo.jpg']


def norm(s):
    s = unicodedata.normalize('NFC', s).replace('\u0640', '')
    return ' '.join(s.split())


def cer(truth, got):
    a, b = norm(truth), norm(got)
    prev = list(range(len(b) + 1))
    for i, ca in enumerate(a, 1):
        cur = [i]
        for j, cb in enumerate(b, 1):
            cur.append(min(prev[j] + 1, cur[j - 1] + 1, prev[j - 1] + (ca != cb)))
        prev = cur
    return prev[-1], len(a)


def tesseract(path, tessdata):
    out = subprocess.run(['tesseract', path, 'stdout', '-l', 'ara', '--psm', '6'],
                         capture_output=True, text=True,
                         env=dict(os.environ, TESSDATA_PREFIX=tessdata))
    return out.stdout


def flatten(gray):
    """Paper becomes white, ink stays dark, so one global threshold works over a photo whose light
    falls off from top to bottom. This is the whole of our image preprocessing."""
    bg = np.asarray(Image.fromarray(gray).filter(
        ImageFilter.GaussianBlur(max(8, gray.shape[1] // 30)))).astype(np.float32)
    bg[bg < 1] = 1
    return np.clip(gray.astype(np.float32) / bg * 210.0, 0, 255).astype(np.uint8)


def otsu(g):
    hist = np.bincount(g.ravel(), minlength=256).astype(np.float64)
    total, sum_all = g.size, np.dot(np.arange(256), np.bincount(g.ravel(), minlength=256))
    w0 = np.cumsum(hist)
    sum0 = np.cumsum(hist * np.arange(256))
    w1 = total - w0
    with np.errstate(divide='ignore', invalid='ignore'):
        m0, m1 = sum0 / w0, (sum_all - sum0) / w1
        var = np.nan_to_num(w0 * w1 * (m0 - m1) ** 2)
    return int(np.argmax(var))


def rows_of(gray):
    """Text rows from the horizontal ink profile: no connected components, no distance transform.
    A row is kept whole, so a name and the price on the same line stay together."""
    ink = (gray < otsu(gray)).astype(np.uint8)
    prof = ink.sum(1)
    thr = max(2, int(gray.shape[1] * 0.004))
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
        if merged and b[0] - merged[-1][1] <= max(2, gray.shape[0] // 400):
            merged[-1][1] = b[1]
        else:
            merged.append(b)
    return [tuple(b) for b in merged if b[1] - b[0] >= 6], ink


def crops_of(gray):
    bands, ink = rows_of(gray)
    crops = []
    for y0, y1 in bands:
        pad = max(2, int((y1 - y0) * 0.25))
        a, b = max(0, y0 - pad), min(gray.shape[0], y1 + pad)
        cols = np.where((ink[a:b] < 1).any(0))[0]
        x0, x1 = (int(cols.min()), int(cols.max()) + 1) if len(cols) else (0, gray.shape[1])
        crops.append(gray[a:b, x0:x1])
    return crops


def score(image, engine, text, ms):
    edits, total = cer(TRUTH, text)
    truth_lines = [norm(x) for x in TRUTH.split('\n') if x.strip()]
    got_lines = [norm(x) for x in text.split('\n') if x.strip()]
    return {
        'image': os.path.basename(image), 'engine': engine, 'ms': ms,
        'cer_pct': round(edits / total * 100, 1), 'edits': edits, 'truth_chars': total,
        'lines_verbatim': sum(1 for t in truth_lines if t in got_lines),
        'truth_lines': len(truth_lines), 'text': text,
    }


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument('--models', required=True, help='dir that contains the arabic_ocr_nano package')
    ap.add_argument('--tessdata', required=True, help='dir that contains ara.traineddata')
    ap.add_argument('--out', default='/tmp/ocr_compare.json')
    a = ap.parse_args()
    sys.path.insert(0, a.models)
    from arabic_ocr_nano import Pipeline, Config, ONNX
    from arabic_ocr_nano.recognizer import Ours

    page = Pipeline(Config(**ONNX))
    rec = Ours(os.path.join(a.models, 'arabic_ocr_nano', 'weights', 'rec.onnx'), dev='cpu')

    rows = []
    for image in IMAGES:
        gray = np.asarray(Image.open(image).convert('L'))

        t0 = time.time()
        text = page.page(gray).text
        rows.append(score(image, 'nano-page (det+rec+order)', text, int((time.time() - t0) * 1000)))

        t0 = time.time()
        text = tesseract(image, a.tessdata)
        rows.append(score(image, 'tesseract fast ara', text, int((time.time() - t0) * 1000)))

        flat = flatten(gray)
        crops = crops_of(flat)
        t0 = time.time()
        text = '\n'.join(rec(crops))
        rows.append(score(image, 'nano-lines (rec only, our rows)', text, int((time.time() - t0) * 1000)))

    print('%-20s %-34s %7s %8s %10s' % ('image', 'engine', 'ms', 'CER %', 'lines'))
    for r in rows:
        print('%-20s %-34s %7d %8.1f %6d/%-3d' % (r['image'], r['engine'], r['ms'], r['cer_pct'],
                                                   r['lines_verbatim'], r['truth_lines']))
    json.dump(rows, open(a.out, 'w'), ensure_ascii=False, indent=1)
    print('\nfull text per reading in ' + a.out)


if __name__ == '__main__':
    main()
