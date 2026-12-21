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

## A real receipt photo (public, not the owner's)

Measured on 21 Dec 2026 on a public news photo of an Egyptian restaurant receipt ("Balcona",
07/05/2019, published by mfyoum.com; a phone photo of the paper on a wooden table, not a scan):

| engine | result |
|---|---|
| the app's path (Kotlin: PageRows -> NanoLine -> rec.onnx) | **7 rows found instead of ~25, CER 89.4%** |

What went wrong: the receipt is a bright sheet on a dark table. Otsu over the whole photo puts the
table on the ink side, so the profile sees one huge band and the page collapses into a few rows. A
paper-crop step was written for exactly this and it fixed the table - but on the synthetic
photographed receipt it also cut rows away (7.9% -> 57%), so it is **not enabled**. The real-photo
case is an open defect, not a claimed feature.

One thing that did come out of the real photo: the decode rule treated a space as breaking a run, so
an English line came back as "Total812.00 Sub". A space now joins two Latin words but not two numbers
("14% 28.70" must stay two runs). The synthetic receipt is unchanged at 1.9% / 7.9% after that fix.
## Where the real-photo work stands (21 Dec, after the failure above)

The row finder was the problem, not the model. With a fixed threshold (a share of the page width)
a photo's background puts a few pixels of ink on every row, so the profile never sees a gap and the
whole page becomes one band. With the threshold taken from the profile's own two modes (Otsu on the
row profile, floored at 6% of the tallest row), the same photo gives **26 rows for 26 lines**, and
the text comes out like this:

```
Balacon Restaurant
Table15 Date 07/05/2019
Guests. 4Shift Afternoon
Taken bys cash
Customer Minimm 200 Minimum
Sub Total812.00
Balance Due926.68
```

The English structure lines read; the Arabic item lines do not (the receipt's Arabic is small and
this photo is 696 px wide). CER against a hand transcription of all 26 lines: **79.9%** - most of it
in the Arabic items, which is the honest number and not a rounding of the English part.

Next, in this order: port the profile-Otsu banding to `PageRows` (Kotlin) with tests on both the
synthetic pair and this photo, then try Sauvola inside the paper box for the Arabic lines, then
measure on at least three real photos with different light. `real_probe.py`, `real_bands.py` and
`real_measure.py` are the prototypes that produced these numbers.
## What was tried on the row finder, and what it cost (21 Dec, same day)

Three rules for "is this row a line of text", all measured with the app's own Kotlin path
(PageRows -> NanoLine -> rec.onnx) on the two synthetic fixtures and the one real photo:

| rule | clean synthetic | photographed synthetic | real photo |
|---|---|---|---|
| fixed share of the width (what is in the code) | 15 rows, **1.9%** | 15 rows, **7.9%** | 7 rows, 89.4% |
| Otsu on the row profile, counts clamped at 255 | 14 rows, 25.3% | 16 rows, 15.5% | **26 rows**, 191.7% |
| half the median row that has any ink | 15 rows | 16 rows | 5 rows |

The real photo has 26 lines. The profile rule finds all 26 and the fixed rule finds 7, so the row
finder *is* the reason the photo collapses - but finding all 26 rows does not make the photo read:
with 26 rows the character error goes to 191% (more characters emitted than the page has), because
the Arabic on that photo is small, low-contrast and the recogniser produces noise line after line.

So the next step is not the row rule. In order: binarise the line crops before the recogniser
(Sauvola per crop, or contrast stretch), try a higher-resolution photo, and only then judge the
model. The row rule stays as it is (fixed share) until a change is measured to help all three
images, which is why it was reverted rather than shipped.

### Preparing the line crop (measured, same rows)

| crop preparation | clean synthetic | photographed synthetic |
|---|---|---|
| as it comes out of the page | **1.5%** | 8.3% |
| the recogniser's contrast stretch | 1.9% | **7.5%** |
| local binarisation (Sauvola on the crop) | 6.0% | 13.2% |

Binarising the crop makes it worse, and the stretch is a wash. On the real photo, with all 26 rows
found, the best combination (profile rows + stretch) is **79.4% character error and zero lines exact**
- so the gap there is not image preparation alone.

### Resolution: bigger is not better, because the model squashes to 32 px

Same Egyptian receipt fixture, rendered at three widths and photographed the same way each time
(same blur, tilt, light falloff and JPEG), then read through the shipped path:

| render width | rows found | median line height | exact lines | character error |
|---|---|---|---|---|
| 700 px | 15/15 | 29 px | 13/15 | **1.5%** |
| 1400 px | 15/15 | 64 px | 0/15 | 12.8% |
| 3000 px | 15/15 | 147 px | 0/15 | 58.9% |

The higher the resolution, the worse it read. The cause is measured and it is in the recogniser:
`NanoLine` resizes every line crop to 32 pixels high, so a 147-pixel line is squashed 4.6 times, and
squashing a blurred, noisy photo aliases it instead of using the detail. Shrinking the 3000 px photo
to 1000 px before reading moved it from 58.9% to 56.6% only, because the blur in this fixture grows
with the render width, so this table does not model a real phone photo at 3000 px.

What it does establish: the model wants a line about 30-50 px tall, and any page far above that is
being downsampled badly. `PageScale` now shrinks a page whose median row is over 56 px to about 40 px
a line and finds the rows again (`PageScaleTest`, 5 tests). Whether a real 3000 px phone photo then
reads better is still unmeasured - it needs a real photographed receipt, which is the open item.
