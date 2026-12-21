from PIL import Image, ImageDraw, ImageFont, ImageFilter
import random
random.seed(7)
W, H = 900, 1300
img = Image.new('RGB', (W, H), (252, 250, 245))
d = ImageDraw.Draw(img)
reg = '/usr/share/fonts/truetype/noto/NotoSansArabicUI-Regular.ttf'
bold = '/usr/share/fonts/truetype/noto/NotoSansArabicUI-Bold.ttf'
f = ImageFont.truetype(reg, 34)
fb = ImageFont.truetype(bold, 40)
fs = ImageFont.truetype(reg, 28)


def rtl(draw, xy, text, font, fill=(20, 20, 20)):
    draw.text(xy, text, font=font, fill=fill, anchor='ra', direction='rtl', language='ar')


head = [
    ('مطعم الشرقاوي', fb, 40),
    ('شارع الجيش - طنطا', fs, 105),
    ('ت: 01001234567', fs, 145),
    ('فاتورة رقم 4821', fs, 200),
    ('التاريخ: 20/12/2026', fs, 240),
]
for text, fnt, y in head:
    rtl(d, (W - 60, y), text, fnt)
y = 300
d.line((50, y, W - 50, y), fill=(120, 120, 120), width=2)
y += 30
items = [('كشري وسط', '35.00'), ('حمام مشوي', '120.00'), ('سلطة بلدي', '25.00'),
         ('مياه معدنية', '10.00'), ('شاي بالنعناع', '15.00')]
for name, price in items:
    rtl(d, (W - 70, y), name, f)
    d.text((70, y + 4), price, font=f, fill=(20, 20, 20))
    y += 58
y += 6
d.line((50, y, W - 50, y), fill=(120, 120, 120), width=2)
y += 26
for label, value, fnt in [('الإجمالي', '205.00', fb), ('ضريبة القيمة المضافة 14%', '28.70', fs), ('الصافي', '233.70', fb)]:
    rtl(d, (W - 70, y), label, fnt)
    d.text((70, y + 4), value, font=fnt, fill=(20, 20, 20))
    y += 66
rtl(d, (W - 70, y), 'شكرا لزيارتكم', fs)
y += 50
rtl(d, (W - 70, y), 'الأسعار بالجنيه المصري', fs)
img.save('/tmp/receipt_clean.png')

photo = img.transform((W, H), Image.PERSPECTIVE,
                      (1.0, 0.03, 0.0, 0.015, 0.98, 0.0, 0.00006, 0.00002),
                      resample=Image.BICUBIC, fillcolor=(40, 40, 45))
photo = photo.filter(ImageFilter.GaussianBlur(1.1))
px = photo.load()
for yy in range(H):
    k = 0.55 + 0.45 * (yy / H)
    for xx in range(W):
        r, g, b = px[xx, yy]
        n = random.randint(-9, 9)
        px[xx, yy] = (max(0, min(255, int(r * k) + n)),
                      max(0, min(255, int(g * k) + n)),
                      max(0, min(255, int(b * k) + n)))
photo.save('/tmp/receipt_photo.jpg', quality=62)
print('rendered')
