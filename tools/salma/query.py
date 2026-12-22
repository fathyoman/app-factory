#!/usr/bin/env python3
"""Reference implementation of the on-device search (mirrors KnowledgeStore.kt).

Two stages:

1. Candidate retrieval. FTS5 over the discipline's own table: the AND match first,
   the OR match only when AND finds nothing. Candidates carry bm25, which is only
   used to pick which 40 passages get rescored.
2. Rescoring, in this file, on the passage text:

       coverage = matched groups / all groups                    (are all the words there)
       rarity   = sum(idf of matched terms) / sum(idf of each group's rarest word)
       prox     = 1 / (1 + span / 120)                            (how close they are)
       phrase   = 1 if the query appears verbatim, else 0

       score = (2.5*coverage + 1.5*rarity + 1.0*prox + 1.5*phrase) / sqrt(1 + len/600)
       conf  = score / 6.5      in [0,1]

   Why those weights: coverage is what stops a passage that repeats one query word
   from beating a passage that has the question; rarity is what makes a hit on
   "الجفر" worth more than a hit on "من"; proximity is what turns a whole book into
   the sentence that answers; the phrase bonus is the only cheap way to prefer the
   exact wording. The length divisor keeps a long rambling passage from winning on
   volume alone.

   The confidence threshold is not a taste: `eval.py` sweeps it over 28 answerable
   questions and 18 unanswerable ones and reports the curve; the number in
   THRESHOLD is the point it picked.
"""
import math, os, sqlite3, sys, time, zlib

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import salma_norm

THRESHOLD = 0.62
CANDIDATES = 40
W_COVERAGE, W_RARITY, W_PROX, W_PHRASE, W_SUPPORT = 2.5, 1.5, 1.0, 1.5, 1.0
MAX_SCORE = W_COVERAGE + W_RARITY + W_PROX + W_PHRASE + W_SUPPORT
COVERAGE_FLOOR = 0.60


class Knowledge:
    def __init__(self, path):
        self.db = sqlite3.connect("file:%s?mode=ro" % path, uri=True)
        self.db.row_factory = sqlite3.Row
        self._bodies = {}
        self.discs = [(r["slug"], r["name_ar"], r["passages"])
                      for r in self.db.execute("select * from disciplines order by passages desc")]
        self.passages = self.db.execute("select coalesce(sum(passages),0) from disciplines").fetchone()[0] or 1
        self._df = {}
        self._support = {}

    def body(self, item_id):
        b = self._bodies.get(item_id)
        if b is not None:
            return b
        row = self.db.execute("select body from item_text where item_id=?", (item_id,)).fetchone()
        text = zlib.decompress(row["body"]).decode("utf-8") if row else ""
        if len(self._bodies) > 32:
            self._bodies.clear()
        self._bodies[item_id] = text
        return text

    def idf(self, term):
        if term in self._df:
            return self._df[term]
        row = self.db.execute("select df from df where term=?", (term,)).fetchone()
        d = row["df"] if row else 1
        v = math.log(1.0 + self.passages / (1.0 + d))
        self._df[term] = v
        return v

    def _candidates(self, gs, disc):
        out = []
        tables = [disc] if disc else [s for s, _, _ in self.discs]
        for mode in ("and", "or"):
            expr = salma_norm.expression(gs, mode)
            for slug in tables:
                rows = self.db.execute(
                    "select f.rowid as pid from passages_fts_%s f where passages_fts_%s match ? "
                    "order by bm25(passages_fts_%s) limit ?" % (slug, slug, slug),
                    (expr, CANDIDATES)).fetchall()
                out.extend((r["pid"], slug, mode) for r in rows)
            if out and mode == "and":
                break
        return out

    def _span(self, norm_text, alts):
        """Smallest character window holding one occurrence of every group in `alts`."""
        if not alts:
            return 0
        hits = []
        for gi, group in enumerate(alts):
            best = -1
            for t in group:
                at = norm_text.find(t)
                if at >= 0 and (best < 0 or at < best):
                    best = at
            if best < 0:
                return -1
            hits.append(best)
        return max(hits) - min(hits)

    def support(self, item_id, disc, term):
        """How many passages of this book carry the query's rarest word.

        A book that is about something says it more than once; a book that merely
        shares a word with the question says it once. Counting the passages is the
        cheapest way to tell the two apart, and it is why a coincidental match cannot
        outrank a book that is actually on the subject.
        """
        if not term:
            return 0
        key = (item_id, term)
        if key in self._support:
            return self._support[key]
        try:
            n = self.db.execute(
                "select count(*) from passages_fts_%s f join passages p on p.id=f.rowid "
                "where passages_fts_%s match ? and p.item_id=?" % (disc, disc),
                ('"' + term + '"', item_id)).fetchone()[0]
        except Exception:
            n = 0
        if len(self._support) > 512:
            self._support.clear()
        self._support[key] = n
        return n

    def search(self, query, limit=5, disc=None, threshold=THRESHOLD, with_text=True):
        t0 = time.perf_counter()
        gs = salma_norm.groups(query)
        res = {"query": query, "groups": gs, "disc": disc, "mode": None, "hits": [],
               "candidates": 0, "why": None}
        if not gs:
            res["why"] = "no_query_terms"
            res["ms"] = round((time.perf_counter() - t0) * 1000, 2)
            return res
        cands = self._candidates(gs, disc)
        res["candidates"] = len(cands)
        res["mode"] = cands[0][2] if cands else None
        phrase = " ".join(salma_norm.normalize_text(query).split())
        scored = []
        seen = set()
        denom_rarity = sum(max(self.idf(t) for t in g) for g in gs) or 1.0
        for pid, slug, mode in cands:
            if pid in seen:
                continue
            seen.add(pid)
            row = self.db.execute(
                "select p.item_id, p.ord, p.start, p.stop, p.chars, p.disc, i.title, i.author, "
                "i.category, i.language from passages p join items i on i.id=p.item_id where p.id=?",
                (pid,)).fetchone()
            if row is None:
                continue
            text = self.body(row["item_id"])[row["start"]:row["stop"]]
            # Score against the same string the index holds: the book's title, then the
            # passage. Otherwise a question that names the book matches the candidate but
            # then scores as if the title were not there.
            norm = salma_norm.normalize_text((row["title"] or "") + "\n\n" + text)
            matched = [g for g in gs if any(t in norm for t in g)]
            if not matched:
                continue
            # Coverage is weighted by how rare each query word is: a passage that has
            # every common word but misses the one word the question is about ("كبسة",
            # "باتنجلي") is not an answer, while a passage that misses a common word
            # ("للنساء") still is. An absent word carries the largest weight of all.
            weight_sum = 0.0
            matched_weight = 0.0
            for g in gs:
                w = max(self.idf(t) for t in g)
                weight_sum += w
                if g in matched:
                    matched_weight += w
            coverage = matched_weight / (weight_sum or 1.0)
            rarity = sum(max(self.idf(t) for t in g if t in norm) for g in matched) / denom_rarity
            span = self._span(norm, gs)
            prox = 1.0 if span <= 0 else 1.0 / (1.0 + span / 160.0)
            ph = 1.0 if phrase and phrase in norm else 0.0
            rare_matched = max([(self.idf(t), t) for g in matched for t in g if t in norm] or [(0.0, "")])
            sup = min(1.0, self.support(row["item_id"], row["disc"], rare_matched[1]) / 3.0)
            len_factor = (max(len(text), 200) / 600.0) ** 0.25
            score = (W_COVERAGE * coverage + W_RARITY * rarity + W_PROX * prox
                     + W_PHRASE * ph + W_SUPPORT * sup) / len_factor
            conf = score / MAX_SCORE
            # A hit made only of words that are everywhere ("عمل", "كتاب") is not an answer,
            # however many of them it has. Scale by the rarest word the passage matched.
            rarest = max([self.idf(t) for g in matched for t in g if t in norm] or [0.0])
            conf *= 0.55 + 0.45 * min(1.0, rarest / 4.0)
            # A partial match answers a different question; keep it, but behind a full one.
            # Missing query words is the strongest single sign that the passage is about
            # something else; it multiplies the confidence instead of merely subtracting.
            conf *= 0.6 + 0.4 * coverage
            # Under 60% of the question's weight present, the passage is not answering
            # this question; it is a passage that happens to share words with it. It is
            # still returned as "related", but it can never clear the answer threshold.
            if coverage < COVERAGE_FLOOR:
                conf = min(conf, 0.35)
            # One word is not a question. It can still be answered when that word is a
            # name the corpus knows ("الرازي"), but a one-word hit on an ordinary word
            # ("اعمل") is a coincidence, so it is damped instead of trusted.
            if len(gs) == 1:
                conf *= 0.75
                if max(self.idf(t) for t in gs[0]) < 6.0:
                    conf *= 0.7
            conf = max(0.0, min(1.0, conf))
            scored.append({"passage_id": pid, "item_id": row["item_id"], "title": row["title"],
                           "author": row["author"], "category": row["category"], "disc": row["disc"],
                           "disc_name": dict((s, n) for s, n, _ in self.discs).get(row["disc"], ""),
                           "language": row["language"], "ord": row["ord"], "chars": row["chars"],
                           "coverage": round(coverage, 3), "rarity": round(rarity, 3),
                           "prox": round(prox, 3), "phrase": ph, "support": round(sup, 2),
                           "score": round(score, 4),
                           "conf": round(conf, 4),
                           "snippet": salma_norm.snippet(text, [t for g in matched for t in g])})
        scored.sort(key=lambda h: -h["score"])
        res["hits"] = scored[:limit] if with_text else [dict(h) for h in scored[:limit]]
        for h in res["hits"]:
            h.pop("_", None)
        if not scored:
            res["why"] = "no_match"
        elif scored[0]["conf"] < threshold:
            res["why"] = "below_threshold"
            res["best_conf"] = scored[0]["conf"]
        res["ms"] = round((time.perf_counter() - t0) * 1000, 2)
        return res

    def quote(self, hit, width=420):
        """The passage itself, which is what the answer has to show."""
        text = self.body(hit["item_id"])
        row = self.db.execute("select start, stop from passages where id=?", (hit["passage_id"],)).fetchone()
        piece = text[row["start"]:row["stop"]].strip()
        return piece[:width]


if __name__ == "__main__":
    k = Knowledge(sys.argv[1])
    for q in sys.argv[2:]:
        r = k.search(q)
        print("== %s  (%s, %s ms, %d cands, %d hits, why=%s)" % (q, r["mode"], r["ms"], r["candidates"], len(r["hits"]), r["why"]))
        for h in r["hits"]:
            print("   conf=%.2f [%s] %s #%d  %s" % (h["conf"], h["disc"], (h["title"] or "")[:34], h["ord"], h["snippet"][:100]))
