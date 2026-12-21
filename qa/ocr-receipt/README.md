# A receipt to measure OCR against

`mk_receipt.py` draws an Egyptian receipt (مطعم الشاراوي، طنطا: items, prices, total, 14% VAT, date
20/12/2026) and then a second copy that is photographed badly: perspective tilt, blur, uneven light,
pixel noise, JPEG quality 62. Two files come out: `/tmp/receipt_clean.png` and
`/tmp/receipt_photo.jpg`.

It exists so a reading can be scored against text that is known exactly. It is **not** a real
receipt: a synthetic page has clean glyph shapes and no paper texture, so a score on it is a lower
bound on the difficulty, not a substitute for the owner's own photo.

`compare.py` scores three readings of the same two images: Tesseract (tessdata_fast ara), the
arabic-ocr-nano page pipeline (detector + recogniser + reading order), and the recogniser alone with
our own row-profile segmentation on a flattened page.

```bash
python3 qa/ocr-receipt/mk_receipt.py
python3 qa/ocr-receipt/compare.py --models /path/to/arabic-ocr-nano --tessdata /path/to/tessdata
```

Result on 21 Dec 2026 (x86 CPU, onnxruntime fp32, tesseract 4.1.1):

| image | engine | ms | CER | lines read whole |
|---|---|---|---|---|
| clean | nano-page (det+rec+order) | 619 | 2.3% | 11/15 |
| clean | tesseract fast ara | 724 | 11.3% | 6/15 |
| clean | nano-lines (rec only, our rows) | 358 | 1.5% | 13/15 |
| photo | nano-page (det+rec+order) | 2670 | 44.9% | 4/15 |
| photo | tesseract fast ara | 464 | 63.8% | 2/15 |
| photo | nano-lines (rec only, our rows) | 283 | 8.7% | 9/15 |

The page pipeline loses the photo because it puts every price in a block of its own at the end: the
characters are right, the pairing with the item is gone. Our row segmentation keeps a row whole, so
the name and its price stay together, and it is both more accurate and about nine times faster on
that image. That is why the recogniser alone is the shape to port to Android.

What the photo still gets wrong (nano-lines): `20/12/2026` -> `2001202026` (slashes read as ones),
`14% 28.70` -> `28.70014`, `مياه معدنية 10.00` glued together, and one item line unreadable
(`شاي بالنعناع` -> `شى بلعدع`).
