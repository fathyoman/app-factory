"""Arabic normalization shared by the Salma build and the query path.

The spec is not invented here: it is read back off the shipped `passages_fts`
index, which was built with it. Probing the sample (200 items, 1789 passages)
with both spellings of every variant showed which side of each pair the index
holds:

    اسلام 3 / إسلام 0      ادم 36 / آدم 0        -> alef forms fold to bare alef
    هدي 8  / هدى 0                                -> alef maqsura folds to ya
    مكه 13 / مكة 0                                -> ta marbuta folds to ha
    مومن 5 / مؤمن 0                               -> waw-hamza folds to waw
    بير 14 / بئر 0                                -> ya-hamza folds to ya
    شيء 80 / شئ 0                                 -> standalone hamza is kept
    allah 36 = Allah 36 = ALLAH 36                -> latin is case-folded
    ٣ 75 / 3 988                                  -> digits are NOT unified

So: fold hamza carriers, fold maqsura and ta marbuta, drop tashkeel, tatweel
and Quranic marks, case-fold latin, and leave digits and standalone hamza
alone. Both the index builder and the query path import this module, and the
Kotlin `ArabicText.kt` implements the same table; `tools/salma/test_search.py`
and `ai-agent/nova-knowledge.test.mjs` both check against
`tools/salma/fixtures/normalization.json`.
"""
import re

VERSION = 1

DIACRITICS = re.compile('[\u064B-\u0652\u0670\u0640\u06D6-\u06ED\u08F0-\u08F2]')
INVISIBLE = re.compile('[\u200B-\u200F\u061C\u202A-\u202E\u2066-\u2069\uFEFF]')
FOLD = {
    '\u0623': '\u0627',  # alef with hamza above -> alef
    '\u0625': '\u0627',  # alef with hamza below -> alef
    '\u0622': '\u0627',  # alef with madda -> alef
    '\u0671': '\u0627',  # alef wasla -> alef
    '\u0672': '\u0627',
    '\u0673': '\u0627',
    '\u0649': '\u064A',  # alef maqsura -> ya
    '\u0626': '\u064A',  # ya with hamza -> ya
    '\u0624': '\u0648',  # waw with hamza -> waw
    '\u0629': '\u0647',  # ta marbuta -> ha
}
_TOKEN = re.compile('[^\\s]+')
_EDGE = re.compile('^[^0-9A-Za-z\u0600-\u06FF]+|[^0-9A-Za-z\u0600-\u06FF]+$')


def normalize_text(text):
    """Whole-string normalization: what gets indexed."""
    out = []
    for ch in text:
        if DIACRITICS.match(ch) or INVISIBLE.match(ch):
            continue
        out.append(FOLD.get(ch, ch.lower() if ch.isascii() else ch))
    return ''.join(out)


def normalize_with_map(text):
    """Normalized string plus, for each normalized char, its index in `text`."""
    chars, pos = [], []
    for i, ch in enumerate(text):
        if DIACRITICS.match(ch) or INVISIBLE.match(ch):
            continue
        chars.append(FOLD.get(ch, ch.lower() if ch.isascii() else ch))
        pos.append(i)
    return ''.join(chars), pos


def tokens(text):
    """Query tokens: normalized, punctuation-trimmed, at least three chars, not digits.

    Two-letter tokens are dropped: in Arabic they are almost always particles
    ("في", "من", "به") and the few real ones ("دم", "يد") are never the topic of a
    question. When a query has nothing else left, they are kept so a two-letter
    question still searches instead of silently returning nothing.
    """
    raw = []
    for w in _TOKEN.findall(normalize_text(text)):
        t = _EDGE.sub('', w)
        if t and not t.isdigit():
            raw.append(t)
    pool = [t for t in raw if len(t) >= 3] or [t for t in raw if len(t) >= 2]
    out = list(pool)
    seen, uniq = set(), []
    for t in out:
        if t not in seen:
            seen.add(t)
            uniq.append(t)
    return uniq


def match_expression(tokens_, mode='and'):
    """FTS5 MATCH string. Every token is quoted, so no input can be read as syntax."""
    if not tokens_:
        return ''
    quoted = ['"' + t.replace('"', '') + '"' for t in tokens_]
    joiner = ' AND ' if mode == 'and' else ' OR '
    return joiner.join(quoted)


def snippet(text, norm_tokens, width=90):
    """A window of the original passage around the first token hit, diacritics kept."""
    if not text:
        return ''
    norm, pos = normalize_with_map(text)
    at, hit = -1, ''
    for t in norm_tokens:
        at = norm.find(t)
        if at >= 0:
            hit = t
            break
    if at < 0:
        return text[:width * 2].strip()
    start = pos[at]
    end = pos[min(at + max(len(hit), 1), len(pos) - 1)]
    lo = max(0, start - width)
    hi = min(len(text), end + width)
    cut = text[lo:hi].strip()
    return ('…' if lo > 0 else '') + cut + ('…' if hi < len(text) else '')


# --- query-side only -------------------------------------------------------
# The corpus is MSA. A question typed or spoken in Egyptian Arabic does not
# contain the words the books use, so the same question that means one thing
# would return nothing. These two tables are the smallest thing that fixes it:
# question words that carry no topic are dropped, and the handful of Egyptian
# words that do carry a topic are expanded to the MSA word the books use.
# They never touch the index: they run on the query before MATCH is built.
STOP = set("""ايه إيه ازاي إزاي ليه فين امتى إمتى كام هل ولا مش يعني عايز عاوز بتاع بتاعت
كده كدا دلوقتي كمان عشان بس زي يا بقى ده دي دا هو هي انا أنا انت أنت ممكن لو سمحت
طب كده كدة بقا معلش خلاص مين بيقول بقول بتقول اقول
في من عن على الى إلى مع ان أن إن ما لا هذا هذه ذلك التي الذي كان كانت يكون
او أو ثم كما ولكن لكن اذا إذا لم لن قد لقد كل بعض غير بين حتى هناك فيه فيها
شي حاجه عاوزة عايزة
""".split())

EXPAND = {
    "ازاي": ["كيف"], "ايه": ["ما"], "ليه": ["لماذا"], "فين": ["اين"], "امتى": ["متى"],
    "عايز": ["اريد"], "عاوز": ["اريد"], "حاجه": ["شيء"], "حاجة": ["شيء"],
    "دلوقتي": ["الان"], "كمان": ["ايضا"], "عشان": ["لان"], "زي": ["مثل"],
    "افسر": ["تفسير", "فسر", "تاويل"], "افسرلي": ["تفسير", "تاويل"],
    "حلمي": ["حلم", "رؤيا", "رويا"], "حلم": ["رؤيا", "رويا"], "احلامي": ["احلام", "رؤيا"],
    "الرقيه": ["رقيه", "رقية", "شرعيه"], "بتاع": [], "بتاعت": [],
    "مش": ["ليس"], "حكم": ["حكم", "حلال", "حرام"],
    "حلال": ["حلال", "حرام", "يجوز"], "حرام": ["حرام", "حلال", "يجوز"],
}


def groups(text):
    """Query tokens as AND-groups of alternatives, after stopwords and expansion."""
    out, seen = [], set()
    for t in tokens(text):
        if t in STOP:
            continue
        alts = [t] + [a for a in EXPAND.get(t, []) if a != t]
        key = tuple(sorted(alts))
        if key in seen:
            continue
        seen.add(key)
        out.append(alts)
    return out


def expression(gs, mode='and'):
    """FTS5 MATCH string for AND-groups, or a flat OR over every alternative."""
    if not gs:
        return ''
    q = lambda t: '"' + t.replace('"', '') + '"'
    if mode == 'or':
        flat = []
        for g in gs:
            for t in g:
                if t not in flat:
                    flat.append(t)
        return ' OR '.join(q(t) for t in flat)
    parts = []
    for g in gs:
        parts.append(q(g[0]) if len(g) == 1 else '(' + ' OR '.join(q(t) for t in g) + ')')
    return ' AND '.join(parts)
