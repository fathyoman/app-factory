#!/usr/bin/env python3
"""تستات بنك الردود: المطابقة، الحدود، الأسلوب، والأولوية.

    python3 tools/salma/test_canned.py [--db kb.db]
"""
import argparse, json, os, sqlite3, sys

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import canned, salma_norm, query

HERE = os.path.dirname(os.path.abspath(__file__))
BANK = json.load(open(os.path.join(HERE, 'canned_sample.json')))

NEAR_MISS = [
    "ايه هي الرقية الشرعية في المنام وأحكامها عند الفقهاء",
    "الطاقة الكونية والريكي واليوجا كلهم في كتاب واحد",
    "حكم الحجامة للنساء في رمضان",
    "الكتب اللي عندك عن العمارة الحربية في الأندلس",
]

PERSONAL = [
    "كام سعر ايفون النهارده",
    "امتى معاد الصلاة",
    "البطارية فيها كام",
    "عندي صداع اعمل ايه",
    "فكرني بكرة الساعة ٩",
]

fail = 0
def ok(m): print("PASS:", m)
def bad(m):
    global fail
    fail += 1
    print("FAIL:", m)


def main(db_path):
    entries = [dict(e, normalized_question=' '.join(salma_norm.tokens(e['q']))) for e in BANK]

    e, s, why = canned.match("ايه هي الرقية الشرعية", entries)
    (ok if why == 'exact' else bad)("تطابق حرفي: %s" % why)

    for variant in ["ايه هي الرقيه الشرعيه", "ايه هي الرَّقية الشرعيَّة", "ايه هى الرقيه الشرعيه"]:
        e, s, why = canned.match(variant, entries)
        (ok if why in ('exact', 'fuzzy') and e and 'الرقية' in e['q'] else bad)(
            "تطبيع: %r -> %s %.2f" % (variant, why, s))

    e, s, why = canned.match("الرقيه الشرعيه ايه", entries)
    (ok if why == 'fuzzy' and e and 'الرقية' in e['q'] else bad)("عامية مقلوبة -> %s %.2f" % (why, s))

    for q in NEAR_MISS:
        e, s, why = canned.match(q, entries)
        (ok if e is None else bad)("قريب مش مطابق (%s) -> %s %.2f" % (q[:28], why, s))

    for q in PERSONAL:
        e, s, why = canned.match(q, entries)
        (ok if why == 'personal' else bad)("شخصي/متغير (%s) -> %s" % (q[:26], why))

    e, s, why = canned.match("مين انت", entries)
    if e is None:
        bad("الرد بلا مصدر مالوش تطابق")
    else:
        nq = ' '.join(salma_norm.tokens(e['q']))
        row = next((r for r in canned.load(sqlite3.connect(db_path)) if r['normalized_question'] == nq), None)
        if row is None:
            bad("الرد بلا مصدر مش في القاعدة")
        elif row['source_item_id'] is not None:
            bad("رد بلا مصدر طلع له مصدر مخترع")
        else:
            ok("رد بلا مصدر: source_item_id = NULL")

    style_bad = [e['q'] for e in BANK if not canned.style_check(e['reply'])[0]]
    (ok if not style_bad else bad)("أسلوب: %d رد، %d مخالف" % (len(BANK), len(style_bad)))
    if style_bad:
        print("   ", style_bad[:6])

    k = query.Knowledge(db_path)
    qs = [e['q'] for e in BANK] + NEAR_MISS + PERSONAL
    bank_hits = search_hits = model_hits = 0
    for q in qs:
        e, s, why = canned.match(q, entries)
        if e is not None and why != 'personal':
            bank_hits += 1
            continue
        r = k.search(q, limit=1)
        if r['hits'] and r['hits'][0]['conf'] >= query.THRESHOLD:
            search_hits += 1
        else:
            model_hits += 1
    print("\nالأولوية على %d سؤال: بنك %d · بحث %d · موديل %d"
          % (len(qs), bank_hits, search_hits, model_hits))

    import eval as E
    ev = [s['q'] for s in E.ANSWERABLE] + list(E.UNANSWERABLE)
    served = 0
    for q in ev:
        e, s, why = canned.match(q, entries)
        if e is not None and why != 'personal':
            served += 1
    print("أسئلة التقييم %d: قبل البنك كلهم للموديل (%d)، بعده %d للبنك و%d للبحث/الموديل"
          % (len(ev), len(ev), served, len(ev) - served))
    print("تغطية البنك على أسئلة التقييم: %.0f%%" % (100.0 * served / len(ev)))

    print("\nFAILURES: %d" % fail)
    return 1 if fail else 0


if __name__ == '__main__':
    ap = argparse.ArgumentParser()
    ap.add_argument('--db', default='/workspace/salma/kb.db')
    a = ap.parse_args()
    sys.exit(main(a.db))
