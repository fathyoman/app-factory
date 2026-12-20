"""IPA -> ids, for the QA sample script.

Same rule set as the Kotlin in app/src/main/java/com/builder/htmlapp/engine/tts (TinyVocaClean,
TinyVocaTokens, TinyVocaIds), kept here so a WAV can be produced on a build machine without the app.
If the two ever disagree, the Kotlin is the shipped one and this is the bug.

Only one rule of arz_frontend/postprocess.py is applied: Cː -> CC. The rest of that pipeline (one long
vowel per word, CCC repair, article elision, glide, doubled vowels) is NOT ported yet, so a word that
needs it will sound wrong — that is the known gap, not a hidden one.

Usage: ipa2ids.py <espeak-ng binary> <text> <out ids file>
"""
import os, subprocess, sys, re

CONS = ["b","t","d","k","ɡ","q","ʔ","f","v","p","s","z","ʃ","ʒ","x","ɣ","ħ","ʕ","h","m","n","l","r","w","j"]
VOW = ["a","aː","i","iː","u","uː","e","eː","o","oː","ɑ","ɑː"]
STRESS = {"ˈ":1, "ˌ":2}
VOWEL_CHARS = set("aiueoɑ")
CONS_CHARS = set(CONS)

def clean(ipa):
    ipa = re.sub(r"\((?:en|arz)\)", "", ipa)
    for ch in ["ˤ",".","\u032a","[","]","{","}"]:
        ipa = ipa.replace(ch, "")
    return re.sub(r"\s+", " ", ipa).strip()

import re as _re
_V="aiueoɑ"
_GEMINATE=_re.compile(r"([^"+_V+"ː])ː")

def geminates(ipa):
    """Cː -> CC: the model's own postprocess rule (postprocess.py line 17). Only this one rule is
    applied here; the rest of that pipeline is not ported yet."""
    return _GEMINATE.sub(r"\1\1", ipa)

def tokens(ipa):
    out=[]
    for word in ipa.split(" "):
        if not word: continue
        i=0
        while i < len(word):
            ch=word[i]
            if ch in STRESS:
                assert i+1 < len(word) and word[i+1] in VOWEL_CHARS, ("stress", word)
                out.append(ch); i+=1
            elif ch in VOWEL_CHARS:
                if i+1 < len(word) and word[i+1]=="ː":
                    out.append(ch+"ː"); i+=2
                else:
                    out.append(ch); i+=1
            elif ch in CONS_CHARS:
                assert not (i+1 < len(word) and word[i+1]=="ː"), ("length", word)
                out.append(ch); i+=1
            else:
                raise SystemExit("bad symbol %r in %r" % (ch, word))
    return out

SPECIALS=["<pad>","<bos>","<eos>","<sp>","<unk>"]
PUNCT=[",",".","?","!",";",":","…"]
EN_C=["p","b","t","d","k","ɡ","f","v","θ","ð","s","z","ʃ","ʒ","h","m","n","ŋ","l","ɹ","j","w","tʃ","dʒ","ɾ","ʔ"]
EN_V=["ə","ɐ","ɚ","ᵻ","ɪ","i","iː","ɛ","æ","ʌ","ɑː","ɔ","ɔː","ʊ","uː","ɜː","eɪ","aɪ","ɔɪ","oʊ","aʊ","iə","oː","ɑːɹ","ɔːɹ","oːɹ","ɪɹ","ɛɹ","ʊɹ","aɪɚ","aɪə","əl","n̩"]
def uniq(seq):
    seen=set(); out=[]
    for s in seq:
        if s not in seen: seen.add(s); out.append(s)
    return out
CONSONANTS=uniq(CONS+EN_C)
VOWELS=uniq([p for p in VOW+EN_V if p not in CONSONANTS])
SYMBOLS=SPECIALS+PUNCT+CONSONANTS+VOWELS
assert len(SYMBOLS)==84, len(SYMBOLS)
IDS={s:i for i,s in enumerate(SYMBOLS)}

text = sys.argv[2]
BIN = sys.argv[1]
OUT = sys.argv[3]
env = dict(os.environ)
res = subprocess.run([BIN, "-v", "arz", "-q", "--ipa", text], capture_output=True, text=True, env=env)
ipa = res.stdout.strip()
if not ipa:
    raise SystemExit("espeak-ng produced no IPA (check ESPEAK_DATA_PATH): " + res.stderr.strip()[:200])
c = clean(ipa)
c = geminates(c)
t = tokens(c)
ids=[]; stress=[]; pending=0
for tok in t:
    if tok in STRESS: pending=STRESS[tok]; continue
    ids.append(IDS[tok]); stress.append(pending); pending=0
assert pending==0
print("IPA:", ipa)
print("CLEAN:", c)
print("TOKENS:", len(t), "IDS:", len(ids))
open(OUT,"w").write(" ".join(map(str,ids))+"\n"+" ".join(map(str,stress))+"\n")
