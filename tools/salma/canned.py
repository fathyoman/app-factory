#!/usr/bin/env python3
"""بنك الردود الجاهزة: جدول، مطابقة، حدود، وأسلوب.

البنك بيتحط في القاعدة نفسها (جدول `canned`) وبيتقرأ قبل البحث وقبل أي موديل.
الرد الجاهز بيتطابق على السؤال بعد نفس التطبيع اللي في البحث، ولو مطابقش
بالحرف بيتقاس تشابه الكلمات.

قاعدتان صريحتان:
  * مفيش رد جاهز على سؤال شخصي أو متغير (ميعاد، سعر، حالة جهاز، «عندي»). دي
    بتروح للبحث أو للموديل، والبنك بيقول `personal` ومش بيرد.
  * الرد الجاهز بالمصري وقصير. اللي مبني على كتاب بياخد `source_item_id` و
    `source_passage_ord`، والاقتباس بيتقري من الكتاب وقت العرض مش بيتكتب هنا.
"""
import json, os, re, sqlite3, sys, time

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import salma_norm

# --- الحدود: أسئلة شخصية أو متغيرة ممنوع يرد عليها البنك -------------------
VARIABLE = set("""النهارده النهاردة اليوم بكرة بكره امبارح دلوقتي الان الآن الساعة معاد ميعاد
امتى إمتى سعر بكام كام بكام فلوس رصيد البطارية الشحن النت الشبكة الذاكرة المساحة
الطقس درجة الحرارة عندي بتاعي بتاعتي موبايلي تليفوني حسابي رسايلي مكالماتي
اعمل ابعت احجز اشتري حول وصلني نبهني فكرني""".split())

PERSONAL = re.compile(r"(عندي|بتاعي|بتاعتي|موبايلي|تليفوني|حسابي|رسايلي|مكالماتي|جهازي)")

def is_personal_or_variable(question):
    """True لو السؤال شخصي أو بيتغير مع الوقت — يعني البنك مايردش عليه."""
    toks = salma_norm.tokens(question)
    if not toks:
        return True
    if any(t in VARIABLE for t in toks):
        return True
    return bool(PERSONAL.search(salma_norm.normalize_text(question)))

# --- الأسلوب: مصري، قصير، مش فصحى -----------------------------------------
FORMAL = set("""بالتأكيد بكل سرور يسعدني يمكنك عليك ينبغي يتعين نرجو نود بالتالي
حيث يعد يعتبر تعد إنني سوف سنقوم يرجى الرجاء فضلا تفضل
كذلك أيضا بالإضافة علاوة الضروري الهام الرئيسية المعلومات التالية فيما يخص
بخصوص بالطبع نعم صحيح يتوجب نبذل""".split())

# علامات مصرية: بتتقاس كعبارة في النص المطبَّع، مش ككلمة، عشان «خد بالك» تتلقط.
EGYPTIAN = ['أيوه', 'ايوه', 'معلش', 'خد بالك', 'مافيش', 'مفيش', 'خلاص', 'كده', 'كدا',
            'بص', 'طب', 'يعني', 'عشان', 'كمان', 'دلوقتي', 'شوف', 'بقى', 'لسه', 'اللي',
            'بيقول', 'عندك', 'هقولك', 'عادي', 'براحتك', 'زي', 'فيه', 'ده', 'دي',
            'أنا', 'تحت امرك', 'حاجة', 'بتاع']

def style_check(reply):
    """(ok, reasons). الرد لازم يكون مصري وقصير ومفيهوش صيغة رسمية."""
    reasons = []
    text = (reply or '').strip()
    if not text:
        return False, ['فاضي']
    if text.count('\n') >= 2:
        reasons.append('أكتر من سطرين')
    toks = salma_norm.tokens(text)
    formal = [t for t in toks if t in FORMAL]
    if formal:
        reasons.append('فصحى/رسمي: ' + ','.join(formal[:4]))
    ntext = ' '.join(salma_norm.normalize_text(text).split())
    if 'بناء على' in ntext:
        reasons.append('صيغة رسمية: بناء على')
    if not any(p in ntext for p in EGYPTIAN):
        reasons.append('مفيش علامة مصرية')
    if len(toks) > 28:
        reasons.append('طويل (%d كلمة)' % len(toks))
    return (not reasons), reasons

# --- المطابقة --------------------------------------------------------------
def dice(a, b):
    """تشابه كلمتين-كلمتين (bigram) — ثابت على الأسئلة القصيرة."""
    A, B = set(a), set(b)
    if not A or not B:
        return 0.0
    return 2.0 * len(A & B) / (len(A) + len(B))

def match(question, entries, threshold=0.75):
    """بيرجع (entry, score, why). why: exact / fuzzy / none / personal."""
    if is_personal_or_variable(question):
        return None, 0.0, 'personal'
    nq = ' '.join(salma_norm.tokens(question))
    if not nq:
        return None, 0.0, 'none'
    for e in entries:
        if e.get('normalized_question') == nq:
            return e, 1.0, 'exact'
    qt = nq.split()
    best, best_s = None, 0.0
    for e in entries:
        pt = (e.get('normalized_question') or '').split()
        # سؤال فيه كلمة زيادة = شرط زيادة («... في رمضان»)، فمش بنك: يروح للبحث.
        # من غير الشرط ده، «حكم الحجامة للنساء في رمضان» بياخد رد «حكم الحجامة
        # للنساء» وهو مش بيسأل نفس السؤال.
        if any(t not in pt for t in qt):
            continue
        sc = dice(qt, pt)
        if sc > best_s:
            best, best_s = e, sc
    if best is not None and best_s >= threshold:
        return best, round(best_s, 3), 'fuzzy'
    return None, round(best_s, 3), 'none'

# --- الجدول ---------------------------------------------------------------
SCHEMA = """
CREATE TABLE IF NOT EXISTS canned(
  id INTEGER PRIMARY KEY,
  normalized_question TEXT NOT NULL UNIQUE,
  pattern TEXT,
  reply TEXT NOT NULL,
  source_item_id INTEGER,
  source_passage_ord INTEGER,
  lang TEXT NOT NULL DEFAULT 'ar-EG',
  kind TEXT NOT NULL DEFAULT 'fixed',
  updated_at TEXT NOT NULL
);
CREATE INDEX IF NOT EXISTS idx_canned_kind ON canned(kind);
"""

def load(db):
    db.row_factory = sqlite3.Row
    try:
        rows = db.execute("select id,normalized_question,pattern,reply,source_item_id,source_passage_ord,"
                          "lang,kind from canned where kind='fixed'").fetchall()
    except sqlite3.OperationalError:
        return []
    return [dict(r) for r in rows]

def install(db, bank, resolve=None, now=None):
    """بيكتب البنك في القاعدة. `resolve(entry)` بيرجع (item_id, ord) أو (None,None)."""
    db.executescript(SCHEMA)
    stamp = now or time.strftime("%Y-%m-%dT%H:%M:%SZ", time.gmtime())
    n = 0
    for e in bank:
        nq = ' '.join(salma_norm.tokens(e['q']))
        if not nq:
            continue
        item_id, ord_ = (None, None)
        if resolve is not None:
            item_id, ord_ = resolve(e)
        db.execute(
            "insert into canned(normalized_question,pattern,reply,source_item_id,source_passage_ord,lang,kind,updated_at) "
            "values(?,?,?,?,?,?,?,?) on conflict(normalized_question) do update set "
            "reply=excluded.reply, source_item_id=excluded.source_item_id, "
            "source_passage_ord=excluded.source_passage_ord, updated_at=excluded.updated_at",
            (nq, e.get('pattern') or e['q'], e['reply'], item_id, ord_, e.get('lang', 'ar-EG'),
             e.get('kind', 'fixed'), stamp))
        n += 1
    db.commit()
    return n
