# مفاتيح تجريبية للحزم

`test-signing.pem` و`test-public.b64` مفتاح **تجريبي** بس: موجود في الريبو عشان تستات
`PkgSignTest` (كوتلن) و`pkg-sign.test.mjs` (نود) تتحقق من نفس التوقيع في الـCI.

**مايتحطّش في `PkgSign.PINNED_PUBLIC_KEY`.** مفتاح الحزم الحقيقي بيتولّد بـ:

    node scripts/pkg-key.mjs generate --out keys/pkg-signing.pem

والمفتاح الخاص بيتحفظ سرّ في GitHub Actions (`PKG_SIGNING_KEY`)، والمفتاح العام اللي الأمر
بيطبعه هو اللي بيتحط في الكود.
