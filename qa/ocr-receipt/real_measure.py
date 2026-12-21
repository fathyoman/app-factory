import numpy as np
from PIL import Image

src = open('/tmp/real_ocr.py').read().split('def main()')[0]
exec(src)
exec(open('/tmp/diag_rows2.py').read().split("g0 = np.asarray")[0].split("src = open")[0])
# rows_profile_otsu is defined in diag_rows2; re-define here to keep this file self-contained
def rows_profile_otsu(ink, min_h=6, merge_div=400):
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


def measure(path, label):
    g0 = np.asarray(Image.open(path).convert('L'))
    box = paper_box(g0)
    if box:
        x0, y0, x1, y1 = box
        g = g0[y0:y1, x0:x1]
    else:
        g = g0
    flat = flatten(g)
    ink = flat < otsu(flat)
    bands = rows_profile_otsu(ink)
    rec = Ours('/tmp/aon/rec.onnx', dev='cpu')
    cs = crops(flat, ink, bands)
    texts = rec(cs) if cs else []
    text = '\n'.join(texts)
    edits, total = cer(' '.join(TRUTH_LINES), text)
    got = [norm(x) for x in texts]
    hits = sum(1 for t in TRUTH_LINES if norm(t) in got)
    print('%-28s rows %2d  exact lines %2d/%d  CER %5.1f%%' % (label, len(bands), hits, len(TRUTH_LINES), edits * 100.0 / total))
    print(text)
    return text


measure('/downloads/receipt-public-mfyoum.png', 'real photo (public)')
