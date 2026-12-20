#!/usr/bin/env python3
"""Measured gap between the phone's chain and the reference front end.

    python3 qa/arz/parity.py <arz_phon_lines> <espeak-data> <ref-repo> [corpus]

One line per sentence that differs, then the word-level numbers. The phone's chain is
the fork's espeak (libarzphon) plus ArzPost; the reference is the Python front end that
adds homographs, gender agreement and sandhi. Numbers measured here, not estimated.
"""
import subprocess
import sys

JAVA = "java"
ARZPOST = "/tmp/arzpost-cli/arzpost.jar"
ARZNUMBERS = "/tmp/nums-cli/arznums.jar"

def main():
    binary, data, ref_repo = sys.argv[1], sys.argv[2], sys.argv[3]
    corpus = sys.argv[4] if len(sys.argv) > 4 else "qa/arz/corpus.txt"
    lines = [l.strip() for l in open(corpus, encoding="utf-8") if l.strip()]
    # The phone's chain starts before espeak: the counted numeral is rewritten first (ArzNumbers).
    spoken = subprocess.run([JAVA, "-jar", ARZNUMBERS], input="\n".join(lines) + "\n",
                            capture_output=True, text=True, check=True).stdout.splitlines()
    raw = subprocess.run([binary, data], input="\n".join(spoken) + "\n",
                         capture_output=True, text=True, check=True).stdout
    pairs = [l.split("\t", 1) for l in raw.splitlines() if "\t" in l]
    post = subprocess.run([JAVA, "-jar", ARZPOST], input="".join("%s\t%s\n" % (t, i) for t, i in pairs),
                          capture_output=True, text=True, check=True).stdout.splitlines()
    ours = [p for p in post]
    sys.path.insert(0, ref_repo + "/code")
    from arz_frontend import text_to_phonemes
    total = same_words = same_sent = 0
    for i, text in enumerate(lines):
        want = text_to_phonemes(text, espeak_root=__import__("os").path.dirname(data))
        got = ours[i] if i < len(ours) else ""
        tw, gw = want.split(), got.split()
        total += len(tw)
        same_words += sum(1 for a, b in zip(gw, tw) if a == b)
        if want.strip() == got.strip():
            same_sent += 1
            continue
        print("SENT  " + text)
        print("  ours " + got)
        print("  ref  " + want)
    print()
    print("sentences: %d/%d identical" % (same_sent, len(lines)))
    print("words:     %d/%d identical (%.1f%%)" % (same_words, total, 100.0 * same_words / max(1, total)))

if __name__ == "__main__":
    main()
