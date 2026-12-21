# A receipt to measure OCR against

`mk_receipt.py` draws an Egyptian receipt (مطعم الشرقاوي، طنطا: items, prices, total, 14% VAT,
date 20/12/2026) and then a second copy that is photographed badly: perspective tilt, blur, uneven
light, pixel noise, JPEG quality 62. Two files come out: `/tmp/receipt_clean.png` and
`/tmp/receipt_photo.jpg`.

It exists so a reading result can be checked against text that is known exactly. It is **not** a
real receipt: a synthetic page has clean glyph shapes and no paper texture, so a number measured on
it is a lower bound on the difficulty, not a substitute for the owner's own photo.

```bash
python3 qa/ocr-receipt/mk_receipt.py
TESSDATA_PREFIX=<dir with ara.traineddata> tesseract /tmp/receipt_photo.jpg out -l ara --psm 6
```

First reading on this box (tesseract 4.1.1, tessdata_fast ara, photo copy): the three Arabic
labels at the bottom were read correctly; every item name, every price, the date and the invoice
number were wrong. Recorded in the report to main, not fixed here.
