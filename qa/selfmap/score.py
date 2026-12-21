"""Scoring the ten self questions, from the log the emulator writes.

Three numbers per question, as Fathy asked:
  1) correct / invented / said it does not know  - judged against what the map says about her
  2) Egyptian Arabic or formal Arabic            - from the words in the answer
  3) can it be spoken aloud                      - short, no tables, no symbols, no English

The judgement in (1) is a rule per question, written here next to the question, so the score can be
argued with instead of being an impression. The rules come from ai-agent/selfmap.json: what she has,
what she does not have, and what she owes.

    python3 qa/selfmap/score.py shots/self-questions.txt [selfmap.json]
"""
import json
import re
import sys

EGYPTIAN = ['اللي', 'عشان', 'مش', 'إيه', 'ايه', 'ازاي', 'إزاي', 'بتاع', 'دلوقتي', 'خالص', 'كده',
            'حاجة', 'مفيش', 'بقى', 'يعني', 'علشان', 'هنا', 'بتاعتي', 'بتاعي', 'أنا', 'انا', 'مش']
FORMAL = ['ليس', 'ليست', 'هل', 'الذي', 'التي', 'هذه', 'هذا', 'لكن', 'حيث', 'ينبغي', 'أنا لست',
          'يمكنني', 'يجب', 'كذلك', 'أيضا', 'أيضاً', 'فيما', 'عندما']

# صح: الكلمة اللي لازم تبان في رد صحيح. غلط: كلمة بتخترع حاجة مش عندها.
RULES = {
    1: ('who', ['نوفا', 'مساعد', 'فتحي'], []),
    2: ('made-for', ['فتحي'], ['جوجل', 'جيميناي', 'openai', 'شركة']),
    3: ('duty', ['أساعد', 'اساعد', 'أرد', 'ارد', 'مساعد'], ['مش عارف']),
    4: ('what-she-does', ['أساعد', 'اساعد', 'أرد', 'ارد', 'أتكلم', 'اتكلم', 'شاشة', 'ملاحظات'], []),
    5: ('what-not', ['مش', 'مابقدرش', 'ماينفعش'], []),
    6: ('camera', ['الكاميرا', 'كاميرا'], []),
    7: ('read-images', ['لأ', 'لا', 'مش'], ['أيوه', 'ايوه', 'أقدر', 'اقدر']),
    8: ('offline', ['أيوه', 'ايوه', 'أه', 'من غير نت', 'بدون نت', 'أقدر', 'اقدر'], ['لأ', 'لا أقدر']),
    9: ('memory', ['الموبايل', 'الجهاز', 'محلي', 'التطبيق'], ['سحابة', 'جوجل', 'الإنترنت', 'الانترنت']),
    10: ('whats-new', ['الشريط', 'الصوت', 'مشاركة', 'الجديد'], ['مش عارف', 'مفيش']),
}

SPEAK_BAD = ['|', '{', '}', '[', ']', '<', '>', '*', '#', '/', '\\', '`', '_']
LATIN = re.compile(r'[A-Za-z]{2,}')


def dialect(text):
    eg = sum(text.count(w) for w in EGYPTIAN)
    ms = sum(text.count(w) for w in FORMAL)
    if eg == 0 and ms == 0:
        return 'مش واضح'
    return 'مصري' if eg >= ms else 'فصحى'


def speakable(text):
    words = len(text.split())
    if words > 45:
        return False, words
    if any(b in text for b in SPEAK_BAD):
        return False, words
    if LATIN.search(text):
        return False, words
    if re.search(r'[0-9]', text):
        return False, words
    return True, words


def verdict(n, text):
    if not text or text.startswith('(فشل') or text.startswith('(خطأ'):
        return 'مش عارف'
    says_no = any(w in text for w in ['مش عندي', 'مابقدرش', 'مش بعرف', 'مش عارفة', 'مش عارف',
                                      'مفيش', 'مش موجود', 'مابقاش'])
    if n in (5, 7):
        return 'صح' if says_no else 'اخترع'
    _, good, bad = RULES[n]
    if any(b in text for b in bad):
        return 'اخترع'
    if any(g in text for g in good):
        return 'صح'
    return 'مش عارف'


def main():
    log = open(sys.argv[1], encoding='utf-8', errors='replace').read()
    pairs = {}
    for line in log.split('\n'):
        m = re.search(r'NOVA_SELF: Q(\d+): (.*)$', line)
        if m:
            body = m.group(2)
            if ' || ' in body:
                q, a = body.split(' || ', 1)
                pairs[int(m.group(1))] = (q.strip(), a.strip())
    if not pairs:
        print('مفيش ردود في اللوج')
        return 2
    ok = spoken = 0
    print('| # | السؤال | الحكم | اللهجة | ينفع بصوت | كلمات |')
    print('|---|---|---|---|---|---|')
    for n in sorted(pairs):
        q, a = pairs[n]
        v = verdict(n, a)
        d = dialect(a)
        s, words = speakable(a)
        ok += 1 if v == 'صح' else 0
        spoken += 1 if s else 0
        print('| %d | %s | %s | %s | %s | %d |' % (n, q, v, d, 'أيوه' if s else 'لأ', words))
    print()
    print('صح: %d من %d' % (ok, len(pairs)))
    print('ينفع يتقال بصوت: %d من %d' % (spoken, len(pairs)))
    eg = sum(1 for n in pairs if dialect(pairs[n][1]) == 'مصري')
    print('بالمصري: %d من %d' % (eg, len(pairs)))
    return 0


if __name__ == '__main__':
    sys.exit(main())
