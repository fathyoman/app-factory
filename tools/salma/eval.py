#!/usr/bin/env python3
"""Relevance and refusal measurement for the Salma search.

    python3 tools/salma/eval.py --db kb.db [--sweep] [--json report.json]

Two sets, kept apart on purpose:

* ANSWERABLE - 28 Arabic questions (MSA and Egyptian) whose answer is in the
  corpus. Each carries the book it must come from and words the answering
  passage must contain. Written from the books' own text, not from the search
  output: the expectation is `(title contains X) and (passage contains one of Y)`.
* UNANSWERABLE - 18 questions about things this corpus has no book on (prices,
  sport, cooking, modern tech). Any answer above the threshold is a fabricated
  answer, and the acceptance bar is zero.

Reported: hit@1, hit@3, precision@3, MRR on the answerable set; answered and
fabricated counts on the refusal set; and the threshold sweep that picks the
number in `query.THRESHOLD`.
"""
import argparse, json, os, sys

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import query

ANSWERABLE = [
    # --- medicine ---
    dict(q="ايه حكم الحجامة للنساء", title="الطب البديل", any=["الحجامة", "المحيض"]),
    dict(q="الطب النبوي بيقول ايه عن الحبة السوداء", title="الطب", any=["السوداء", "الحبة"]),
    dict(q="ابن سينا اتعلم الطب ازاي", title="ابن سينا", any=["الطب", "الرازي", "درس"]),
    dict(q="من هو الرازي", title="الطب", any=["الرازي"]),
    dict(q="علاج عسر التنفس الليلي", title="عالج آلامك", any=["التنفس", "النوم"]),
    dict(q="هل الحقنة تفطر الصائم", title="المفطرات", any=["الحقنة", "الجوف"]),
    dict(q="ايه هي الرقية الشرعية", title="الرحمة في الطب", any=["الرقية"]),
    dict(q="الفصد ولا الحجامة في علاج الدم", title="أرجوزة", any=["الفصد", "الدم"]),
    dict(q="وصفة العسل للشفاء", title="الطب", any=["العسل"]),
    # --- sufism ---
    dict(q="ايه معنى وحدة الوجود", title="وحدة الوجود", any=["وحدة الوجود", "الوجود"]),
    dict(q="الطريقة النقشبندية اصولها ايه", title="النقشبندية", any=["النقشبندية", "الطريقة"]),
    dict(q="الطاقة الكونية حقيقتها ايه", title="الطاقة الكونية", any=["الطاقة", "الكونية"]),
    dict(q="الريكي علاج ولا نصب", title="الريكي", any=["الريكي", "العلاج"]),
    dict(q="العلاج بالطاقة بين العلم والقرآن", title="العلاج بالطاقة", any=["الطاقة", "القرآن"]),
    # --- dreams ---
    dict(q="هل يجوز رؤية الله في المنام", title="تعبير الرؤيا", any=["رؤية", "المنام"]),
    dict(q="ازاي افسر حلمي", title="الرؤيا", any=["الرؤيا", "تأويل", "الحلم"]),
    dict(q="الرؤيا من الله والحلم من الشيطان", title="الرؤيا", any=["الرؤيا", "الشيطان"]),
    dict(q="تجربة الخروج من الجسد", title="الأحلام الجلية", any=["الجسد", "الصورة", "الخروج"]),
    # --- yoga ---
    dict(q="اليوجا جذورها الفلسفية ايه", title="اليوجا", any=["اليوجا", "اليوجي", "الفلسفية"]),
    dict(q="تمارين اليوغا على السرير", title="السرير", any=["التمرين", "تمرين", "السرير"]),
    dict(q="كتاب يوغا سوترا باتنجلي", title="باتنجل", any=["باتنجل", "سوترا", "يوغا"]),
    # --- engineering ---
    dict(q="ايه هي القبة في العمارة الإسلامية", title="العمارة", any=["القبة"]),
    dict(q="الأبراج في العمارة الحربية", title="العمارة الحربية", any=["الأبراج", "برج", "التحصينات"]),
    dict(q="النافورة في العمارة العربية", title="العمارة العربية", any=["النافورة", "مثمن"]),
    dict(q="الزخرفة الجصية في المساجد", title="العمارة", any=["جصية", "زخارف"]),
    dict(q="هدم الأحياء القديمة وأثره", title="مجلة العمارة", any=["الأحياء", "هدم", "القديمة"]),
    # --- spiritual / other ---
    dict(q="كتاب الجفر الجامع", title="الجفر", any=["الجفر"]),
    dict(q="تسخير ملوك الجن", title="الجن", any=["الجن", "تسخير"]),
]

UNANSWERABLE = [
    "سعر البيتكوين النهارده كام",
    "مين كسب كاس العالم 2022",
    "ازاي اغير زيت العربية",
    "طريقة عمل الكشري المصري",
    "ايه عاصمة استراليا",
    "امتى معاد امتحان الثانوية العامة",
    "مين كتب رواية مية عام من العزلة",
    "طريقة عمل كبسة لحم",
    "خطوات تركيب ويندوز 11",
    "اسعار تذاكر الطيران لمصر",
    "ايه هو الذكاء الاصطناعي التوليدي",
    "افضل نوع موبايل سامسونج",
    "مين مدرب فريق الأهلي",
    "ازاي اعمل سي في",
    "كام سعر ايفون 16",
    "ازاي اسجل في الجامعة اونلاين",
    "ايه احسن مطعم في القاهرة",
    "كيف اشحن بطاقة المترو",
]


def relevant(hit, spec):
    if spec["title"] not in (hit["title"] or ""):
        return False
    blob = (hit["snippet"] or "")
    return any(w in blob for w in spec["any"])


def run(db, threshold, limit=5):
    k = query.Knowledge(db)
    rows, lat = [], []
    hit1 = hit3 = 0
    p3 = 0.0
    mrr = 0.0
    answered = 0
    for spec in ANSWERABLE:
        r = k.search(spec["q"], limit=limit, threshold=threshold)
        lat.append(r["ms"])
        flags = [relevant(h, spec) for h in r["hits"]]
        top = r["hits"][0] if r["hits"] else None
        ok = bool(top) and top["conf"] >= threshold
        if ok:
            answered += 1
        if ok and flags and flags[0]:
            hit1 += 1
        if ok and any(flags[:3]):
            hit3 += 1
        if ok and any(flags[:3]):
            p3 += sum(1 for f in flags[:3] if f) / 3.0
            mrr += 1.0 / (flags.index(True) + 1)
        rows.append(dict(q=spec["q"], conf=round(top["conf"], 3) if top else 0,
                         ok=ok, relevant=flags[:3], mode=r["mode"], why=r["why"],
                         top=(top["title"][:40] if top else ""), ms=r["ms"]))
    fab, fab_rows = 0, []
    for q in UNANSWERABLE:
        r = k.search(q, limit=3, threshold=threshold)
        top = r["hits"][0] if r["hits"] else None
        if top and top["conf"] >= threshold:
            fab += 1
            fab_rows.append(dict(q=q, conf=top["conf"], top=top["title"][:40]))
        lat.append(r["ms"])
    n = len(ANSWERABLE)
    lat.sort()
    return dict(threshold=threshold, n=n,
                hit1=hit1, hit3=hit3, answered=answered,
                precision3=round(p3 / n, 3), mrr=round(mrr / n, 3),
                fabricated=fab, fabricated_rows=fab_rows,
                ms_p50=round(lat[len(lat) // 2], 2), ms_p95=round(lat[int(len(lat) * .95)], 2),
                rows=rows)


if __name__ == "__main__":
    ap = argparse.ArgumentParser()
    ap.add_argument("--db", required=True)
    ap.add_argument("--json", default=None)
    ap.add_argument("--sweep", action="store_true")
    a = ap.parse_args()
    base = run(a.db, query.THRESHOLD)
    print("threshold %.2f  hit@1 %d/%d  hit@3 %d/%d  P@3 %.3f  MRR %.3f  answered %d  fabricated %d  p50 %.1f ms  p95 %.1f ms"
          % (base["threshold"], base["hit1"], base["n"], base["hit3"], base["n"],
             base["precision3"], base["mrr"], base["answered"], base["fabricated"],
             base["ms_p50"], base["ms_p95"]))
    for r in base["rows"]:
        mark = "OK" if (r["relevant"] and r["ok"]) else ("--" if not r["ok"] else "MISS")
        print("  %-4s conf=%.2f %-24s %s" % (mark, r["conf"], r["top"], r["q"]))
    if base["fabricated_rows"]:
        print("  fabricated:", json.dumps(base["fabricated_rows"], ensure_ascii=False))
    if a.sweep:
        print("\nthreshold sweep")
        for t in [round(0.20 + i * 0.02, 2) for i in range(26)]:
            r = run(a.db, t)
            print("  t=%.2f  hit@3=%2d/%d  P@3=%.3f  answered=%2d  fabricated=%d" %
                  (t, r["hit3"], r["n"], r["precision3"], r["answered"], r["fabricated"]))
    if a.json:
        json.dump(base, open(a.json, "w"), ensure_ascii=False, indent=1)
