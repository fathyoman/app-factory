"""Item- and passage-level text quality filter for the Salma knowledge base.

Build-time only. Works on the decompressed item body + its passages.
No external lexicon: function-word lists are bundled, everything else is
computed from the text itself, so the same code runs on the 2.4 GB corpus.

Signals
  script_ratio  share of letters in the dominant script (Arabic vs Latin)
  junk_ratio    share of characters outside script/space/digits/common punct
  wf_ratio      share of tokens that are pure-script words, 2..20 chars
  stop_ratio    share of tokens that are function words of that script
  ttr           type/token ratio (repeated-glyph loops collapse to ~0)
  hapax_ratio   share of word types seen once
"""
import re
from collections import Counter

AR = '\u0621-\u063A\u0641-\u064A\u0671-\u06D3\u06FA-\u06FF\u0750-\u077F\u08A0-\u08FF'
AR_CHAR = re.compile('[' + AR + ']')
AR_WORD = re.compile('^[' + AR + ']+$')
LAT_WORD = re.compile("^[A-Za-z][A-Za-z'\\-]*$")
DIAC = re.compile('[\u064B-\u0652\u0670\u0640\u06D6-\u06ED]')
RTL = re.compile('[\u200e\u200f\u061c\u202a-\u202e]')
JUNK = re.compile('[^\u0600-\u06FF\u0750-\u077F\u08A0-\u08FF\\sA-Za-z0-9.,;:!?\'"()\\[\\]/{}+=*%$#@&<>|~^_\\-\\u2013\\u2014\\u2026\\u00ab\\u00bb]')
TOK = re.compile('[^\\s\u200e\u200f]+')
EDGE = re.compile('^[^0-9A-Za-z\u0600-\u06FF]+|[^0-9A-Za-z\u0600-\u06FF]+$')

AR_STOP = set('''من في على الى عن ان ما لا هذا هذه ذلك التي الذي كان كانت يكون هو هي هم انا نحن مع عند قد لقد كل بعض غير بين حتى او ثم كما ولكن لكن اذا لم لن هناك فيه فيها به بها له لها عليهم عليه السلام صلى الله رسول كتاب باب فصل قال وقال رحمه تعالى وهو وهي وما ومن ولا فهي فهذا وقد وكان وإن فإن ايضا أيضا فقط جدا ذات ذو يا اي أي بل وان وأن كذلك حين بعد قبل يوم قالوا قلت ذكر عنه منها منه بهم لهم فيها علي وهذا كانت ولم وفي وفيها اليه إليه'''.split())
EN_STOP = set('''the of and to in a is that it was for on as with be by this are or from at not have has had will would can could which their his her its an we you they he she i'''.split())
UR_STOP = set('''کا کی کے ہے ہیں میں اور سے نے کو نہیں یہ وہ تھا تھی ہو گا گی'''.split())
FA_STOP = set('''است که را از با این آن برای می شود کرد'''.split())

def norm(s):
    s = DIAC.sub('', s)
    return (s.replace('\u0623','\u0627').replace('\u0625','\u0627').replace('\u0622','\u0627')
             .replace('\u0671','\u0627').replace('\u0649','\u064A').replace('\u0629','\u0647'))

def tokenize(text):
    out = []
    for w in TOK.findall(RTL.sub('', text)):
        w = EDGE.sub('', w)
        if w: out.append(w)
    return out

def analyse(text):
    n = len(text)
    if not n: return None
    letters = [c for c in text if c.isalpha()]
    nl = len(letters) or 1
    ar_l = sum(1 for c in letters if AR_CHAR.match(c))
    la_l = sum(1 for c in letters if c.isascii())
    toks = tokenize(text)
    nt = len(toks) or 1
    ar_t, la_t = [], []
    for t in toks:
        s = norm(t)
        if AR_WORD.match(s): ar_t.append(s)
        elif LAT_WORD.match(t): la_t.append(t.lower())
    ar_wf = [t for t in ar_t if 2 <= len(t) <= 20 and not re.search(r'(.)\1\1', t)]
    la_wf = [t for t in la_t if 2 <= len(t) <= 20]
    ar_stop = sum(1 for t in ar_t if t in AR_STOP or t in UR_STOP or t in FA_STOP)
    la_stop = sum(1 for t in la_t if t in EN_STOP)
    c = Counter([norm(t).lower() for t in toks])
    hapax = sum(1 for v in c.values() if v == 1)
    lens = [len(t) for t in ar_wf] + [len(t) for t in la_wf]
    ar_dom = ar_l >= la_l
    return dict(
        chars=n, tokens=nt, types=len(c),
        ar_ratio=round(ar_l/nl, 4), lat_ratio=round(la_l/nl, 4),
        script_ratio=round((ar_l if ar_dom else la_l)/nl, 4), arabic_dominant=ar_dom,
        junk_ratio=round(len(JUNK.findall(text))/n, 4),
        wf_ratio=round((len(ar_wf)+len(la_wf))/nt, 4),
        stop_ratio=round((ar_stop if ar_dom else la_stop)/nt, 4),
        ttr=round(len(c)/nt, 4),
        hapax_ratio=round(hapax/(len(c) or 1), 4),
        avg_wl=round(sum(lens)/len(lens), 2) if lens else 0.0,
        ar_tokens=len(ar_t), lat_tokens=len(la_t))

def verdict(m, min_chars=400):
    """(ok, reason). Calibrated on the 200-item sample; see REPORT.md."""
    if m is None: return False, 'empty'
    if m['chars'] < min_chars: return False, 'too_short'
    if m['script_ratio'] < 0.55: return False, 'script_mixed'
    if m['junk_ratio'] > 0.06: return False, 'glyph_junk'
    if m['wf_ratio'] < 0.55: return False, 'token_soup'
    if m['ttr'] < 0.08: return False, 'glyph_loop'
    if not (2.6 <= m['avg_wl'] <= 9.5): return False, 'word_length'
    if m['stop_ratio'] < 0.075: return False, 'no_function_words'
    return True, 'ok'
