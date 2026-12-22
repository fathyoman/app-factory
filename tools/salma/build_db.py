#!/usr/bin/env python3
"""Build the on-device knowledge database from a Salma dump.

    python3 tools/salma/build_db.py --in dump.db --out salma_knowledge.db [--scale N]

Pipeline, in order:

1. Decompress every `item_text.body` (zlib) and score the item (quality.py).
   Items whose text is not readable are dropped here, whole.
2. Cut the surviving text into ~500-char passages on sentence boundaries.
3. Score every passage on its own and drop the unreadable ones, so a book with a
   garbage cover keeps its body.
4. Write one database the client reads:
     items, passages, item_text(zlib), df, disciplines, meta
     passages_fts_<discipline>   -- one FTS5 table per discipline
   Searching inside a discipline only ever opens that discipline's table, so the
   medicine table cannot answer a sufism question by accident.

`--scale N` writes N copies of the surviving corpus, which is how the latency
numbers in docs/SALMA-KNOWLEDGE.md were measured at corpus scale.

Only stdlib (sqlite3, zlib); no network, no pip.
"""
import argparse, collections, hashlib, json, os, sqlite3, sys, time, zlib

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import canned, quality, salma_norm

CHUNK_MIN, CHUNK_MAX = 420, 640
SENT_END = "\u061F\u061B.!?\n\u06D4"   # ؟ ؛ . ! ? newline ۔

DISCIPLINES = [
    ("sufism",     "\u0627\u0644\u062a\u0635\u0648\u0641"),
    ("spiritual",  "\u0627\u0644\u0639\u0644\u0648\u0645 \u0627\u0644\u0631\u0648\u062d\u0627\u0646\u064a\u0629 \u0648\u0627\u0644\u0637\u0631\u0642"),
    ("dreams",     "\u062a\u0641\u0633\u064a\u0631 \u0627\u0644\u0623\u062d\u0644\u0627\u0645"),
    ("yoga",       "\u0627\u0644\u064a\u0648\u062c\u0627"),
    ("medicine",   "\u0627\u0644\u0637\u0628"),
    ("engineering","\u0627\u0644\u0647\u0646\u062f\u0633\u0629"),
    ("other",      "\u0627\u0644\u0628\u0627\u0642\u064a"),
]

SCHEMA = """
CREATE TABLE items(id INTEGER PRIMARY KEY, key TEXT, title TEXT, title_alt TEXT, author TEXT,
  category TEXT, subcategory TEXT, language TEXT, year INTEGER, source TEXT, source_url TEXT,
  rights_status TEXT, text_chars INTEGER, sha256 TEXT, disc TEXT, quality TEXT);
CREATE TABLE item_text(item_id INTEGER PRIMARY KEY, body BLOB);
CREATE TABLE passages(id INTEGER PRIMARY KEY, item_id INTEGER, ord INTEGER, start INTEGER,
  stop INTEGER, chars INTEGER, disc TEXT);
CREATE TABLE df(term TEXT PRIMARY KEY, df INTEGER);
CREATE TABLE disciplines(slug TEXT PRIMARY KEY, name_ar TEXT, items INTEGER, passages INTEGER, chars INTEGER);
CREATE TABLE meta(k TEXT PRIMARY KEY, v TEXT);
CREATE INDEX idx_passages_item ON passages(item_id, ord);
CREATE INDEX idx_passages_disc ON passages(disc, item_id, ord);
"""


def slug_for(category):
    for slug, name in DISCIPLINES:
        if category == name:
            return slug
    return "other"


def chunk(text, lo=CHUNK_MIN, hi=CHUNK_MAX):
    """Cut into passages of lo..hi chars, ending on a sentence boundary when one is near."""
    out = []
    n = len(text)
    start = 0
    while start < n:
        end = min(start + hi, n)
        if end < n:
            cut = -1
            for i in range(end, max(start + lo // 2, start), -1):
                if text[i - 1] in SENT_END:
                    cut = i
                    break
            if cut > 0 and cut - start >= lo:
                end = cut
            else:
                sp = text.rfind(" ", max(start + lo // 2, start), end)
                if sp > 0:
                    end = sp
        piece = text[start:end]
        if piece.strip():
            out.append((start, end, piece))
        start = end
        while start < n and text[start].isspace():
            start += 1
    return out


def build(src, out, scale=1, min_item_chars=400, min_passage_chars=120, stats_path=None,
          canned_bank=None):
    t0 = time.time()
    s = sqlite3.connect(src)
    s.row_factory = sqlite3.Row
    if os.path.exists(out):
        os.remove(out)
    d = sqlite3.connect(out)
    d.executescript(SCHEMA)
    d.executescript(canned.SCHEMA)
    for slug, _ in DISCIPLINES:
        d.execute(
            "CREATE VIRTUAL TABLE passages_fts_%s USING fts5(x, content='', detail=full, "
            "tokenize=\"unicode61 remove_diacritics 2\")" % slug)

    st = {"items_in": 0, "items_kept": 0, "items_dropped": {}, "passages_in": 0,
          "passages_kept": 0, "chars_in": 0, "chars_kept": 0, "reasons": {},
          "per_disc": collections.Counter()}
    next_item = next_passage = 1
    df = collections.Counter()

    for copy in range(scale):
        for it in s.execute("select * from items order by id"):
            if copy == 0:
                st["items_in"] += 1
            row = s.execute("select body from item_text where item_id=?", (it["id"],)).fetchone()
            if row is None:
                if copy == 0:
                    st["items_dropped"]["no_text"] = st["items_dropped"].get("no_text", 0) + 1
                continue
            try:
                text = zlib.decompress(row["body"]).decode("utf-8")
            except Exception:
                if copy == 0:
                    st["items_dropped"]["undecodable"] = st["items_dropped"].get("undecodable", 0) + 1
                continue
            m = quality.analyse(text)
            ok, why = quality.verdict(m, min_item_chars)
            if copy == 0:
                st["chars_in"] += len(text)
            if not ok:
                if copy == 0:
                    st["items_dropped"][why] = st["items_dropped"].get(why, 0) + 1
                continue
            if copy == 0:
                st["items_kept"] += 1
                st["chars_kept"] += len(text)
            disc = slug_for(it["category"])
            iid = next_item
            next_item += 1
            d.execute(
                "insert into items(id,key,title,title_alt,author,category,subcategory,language,year,"
                "source,source_url,rights_status,text_chars,sha256,disc,quality) "
                "values(?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)",
                (iid, it["key"], it["title"], it["title_alt"], it["author"], it["category"],
                 it["subcategory"], it["language"], it["year"], it["source"], it["source_url"],
                 it["rights_status"], len(text), it["sha256"], disc, "ok"))
            d.execute("insert into item_text(item_id, body) values(?,?)",
                      (iid, zlib.compress(text.encode("utf-8"), 6)))
            for ord_, (a, b, piece) in enumerate(chunk(text)):
                st["passages_in"] += 1 if copy == 0 else 0
                pm = quality.analyse(piece)
                pok, pwhy = quality.verdict(pm, min_passage_chars)
                if not pok:
                    if copy == 0:
                        st["reasons"][pwhy] = st["reasons"].get(pwhy, 0) + 1
                    continue
                pid = next_passage
                next_passage += 1
                d.execute("insert into passages(id,item_id,ord,start,stop,chars,disc) values(?,?,?,?,?,?,?)",
                          (pid, iid, ord_, a, b, b - a, disc))
                # The book's title is indexed with every one of its passages: a question
                # that names the book ("الطريقة النقشبندية") then reaches the book even
                # when the body never repeats the title. Two newlines keep the title out
                # of any phrase that would span into the passage.
                norm = salma_norm.normalize_text((it["title"] or "") + "\n\n" + piece)
                d.execute("insert into passages_fts_%s(rowid, x) values(?,?)" % disc, (pid, norm))
                for w in set(salma_norm.tokens(norm)):
                    df[w] += 1
                st["passages_kept"] += 1
                st["per_disc"][disc] += 1

    d.executemany("insert into df(term, df) values(?,?)",
                  [(w, c) for w, c in df.items() if c >= 2])
    for slug, name in DISCIPLINES:
        d.execute("insert into disciplines(slug,name_ar,items,passages,chars) values(?,?,?,?,?)",
                  (slug, name,
                   d.execute("select count(*) from items where disc=?", (slug,)).fetchone()[0],
                   d.execute("select count(*) from passages where disc=?", (slug,)).fetchone()[0],
                   d.execute("select coalesce(sum(chars),0) from passages where disc=?", (slug,)).fetchone()[0]))
    for k, v in (("schema", "2"), ("norm_version", str(salma_norm.VERSION)),
                 ("built_at", time.strftime("%Y-%m-%dT%H:%M:%SZ", time.gmtime())),
                 ("source_sha256", hashlib.sha256(open(src, "rb").read()).hexdigest()),
                 ("chunk", "%d-%d" % (CHUNK_MIN, CHUNK_MAX)),
                 ("items", str(next_item - 1)), ("passages", str(next_passage - 1)),
                 ("scale", str(scale)), ("terms", str(len(df)))):
        d.execute("insert into meta(k,v) values(?,?)", (k, v))
    d.commit()
    if canned_bank:
        # بنك الردود الجاهزة: كل رد بيتحل لمقطع حقيقي لو البنك بيقول من كتاب،
        # واللي مالوش مصدر بيفضل source_item_id = NULL صريح.
        bank = json.load(open(canned_bank))
        resolved = []
        for e in bank:
            find = e.get("find")
            if not find:
                resolved.append((None, None))
                continue
            hit = None
            try:
                import query as _q
                r = _q.Knowledge(out).search(e["q"], limit=5)
                for h in r["hits"]:
                    if find["title"] in (h["title"] or "") and find["kw"] in (h["snippet"] or ""):
                        hit = h
                        break
                if hit is None:
                    for h in r["hits"]:
                        if find["title"] in (h["title"] or ""):
                            hit = h
                            break
            except Exception:
                hit = None
            resolved.append((hit["item_id"], hit["ord"]) if hit else (None, None))
        st["canned"] = canned.install(d, bank, resolve=lambda e: resolved[bank.index(e)])
    d.commit()
    for slug, _ in DISCIPLINES:
        d.execute("insert into passages_fts_%s(passages_fts_%s) values('optimize')" % (slug, slug))
    d.commit()
    st["per_disc"] = dict(st["per_disc"])
    st["seconds"] = round(time.time() - t0, 1)
    st["bytes"] = os.path.getsize(out)
    st["items_out"] = next_item - 1
    st["passages_out"] = next_passage - 1
    st["terms"] = len(df)
    if stats_path:
        json.dump(st, open(stats_path, "w"), ensure_ascii=False, indent=1)
    return st


if __name__ == "__main__":
    ap = argparse.ArgumentParser()
    ap.add_argument("--in", dest="src", required=True)
    ap.add_argument("--out", dest="out", required=True)
    ap.add_argument("--scale", type=int, default=1)
    ap.add_argument("--stats-out", default=None)
    ap.add_argument("--canned", default=None, help="JSON bank of ready replies")
    a = ap.parse_args()
    print(json.dumps(build(a.src, a.out, a.scale, stats_path=a.stats_out, canned_bank=a.canned),
                     ensure_ascii=False, indent=1))
