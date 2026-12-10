#!/usr/bin/env python3
"""
Nova data-processing ruler: a re-runnable harness over the real bundled corpus.

It reproduces, line for line, the two retrieval paths that are live in the app:

  A) "books first" path used before the cloud model
       ai-agent/index.html  nvSufiNorm / nvSufiBare / nvSufiTerms   (JS)
       sufi/NawahSufiIndex.kt  recall / resolveBooks / matchQuery / coverage  (Kotlin)
       reached from the page as Android.sufiRecall(terms, 4)

  B) on-device brain path
       brain/BrainWalk.kt  walk()  (seeds from FTS5, coverage filter, 2 bridge hops)
       reached as NovaBrain.askBooks(question)

Both talk to the same SQLite file the phone ships, so the SQL, the query plans and the
relative costs measured here are the ones the phone runs. Absolute milliseconds on a
phone are larger than on this box; the harness reports its own numbers and the deltas.

Usage:
  python3 nova_eval.py --questions questions.json --db sufi_corpus.db \
      --graph brain_graph.db --path a|b|ab [--variant name] [--repeat N] [--json out.json]
"""
import argparse, json, os, re, sqlite3, statistics, sys, time

# ---------------------------------------------------------------- normalisation (port)
TASHKEEL = re.compile('[\u0610-\u061A\u064B-\u065F\u0670\u06D6-\u06ED]')
NOT_INDEXED = re.compile('[^\u0621-\u064A0-9a-zA-Z]+')
SPACES = re.compile(r'\s+')

STOPWORDS = set("""من في علي الي عن ان انه انها ما لا هو هي هم كان كانت قال قالت قد ثم او ام بل هذا هذه ذلك تلك التي الذي الذين و يا به له منه فيه فيها بها بهم مع كل بعض غير بين حتي اذا كانوا وقال وهو وهي وما ومن وفي وعن وعلي والي ولا كذلك لكن لقد هنا هناك عند حيث كيف لم لن سوي اي ايها الان وقد وكان ولم فان كانا""".split())

PREFIXES = ["وال", "بال", "كال", "فال", "ال", "و", "ف", "ب", "ك", "ل"]
SUFFIXES = ["هما", "كما", "هم", "هن", "كم", "نا", "ها", "ات", "ون", "ين", "ان", "ه", "ي"]


def norm(s):
    if s is None:
        return ''
    s = TASHKEEL.sub('', s).replace('\u0640', '')
    for a, b in (('أ', 'ا'), ('إ', 'ا'), ('آ', 'ا'), ('ٱ', 'ا'), ('ى', 'ي'),
                 ('ة', 'ه'), ('ؤ', 'و'), ('ئ', 'ي')):
        s = s.replace(a, b)
    s = NOT_INDEXED.sub(' ', s)
    return SPACES.sub(' ', s).strip()


def stem(t):
    if len(t) <= 3 or t in STOPWORDS:
        return t
    for p in PREFIXES:
        if t.startswith(p) and len(t) - len(p) >= 3:
            if len(p) == 1 and len(t) < 5:
                continue
            t = t[len(p):]
            break
    for suf in SUFFIXES:
        if t.endswith(suf) and len(t) - len(suf) >= 3:
            t = t[:len(t) - len(suf)]
            break
    return t


# ------------------------------------------------------- JS content-term extraction
NV_SQ = set("""ايه إيه اية ايش وش ليه ليش ازاي إزاي كيف مين منين هو هي هما احنا انا قول قولي قولى قوللي لي ليا احكي احكيلي حكايه احكيلنا اشرح اشرحلي عايز عاوز اعرف ممكن سمحت يا طيب خلاص كمان تاني فيه فيها عنه عنها عنهم كده كدا يعني برضو برضه دايما اللي اللى ده دا دي حاجه شي شيء حدثني كلمني عرفني اعملي اعمل اعمللي لخص لخصلي ملخص تلخيص اكتب اكتبلي وريني قارن قابل حكايات قصه قصص اخبار قاله قالت بيقول بتقول يقول تحكي حكيلنا""".split())
NV_SF = set("""فرق معني تعريف حكم شروط شرط كلام قول اقوال اسباب انواع ماذا كتاب باب فصل صفحه مؤلف صاحب ديوان جزء اذكر اذكرلي ترجمه خبر""".split())


def nv_sufi_norm(s):
    return norm(s)


def nv_sufi_bare(w):
    f = [w]
    x = w
    if len(x) > 4 and x[0] in 'وفبكل':
        f.append(x[1:])
        if x[1:3] == 'ال':
            x = x[1:]
            f.append(x)
    if x.startswith('ال') and len(x) > 4:
        x = x[2:]
        f.append(x)
    return f


def nv_sufi_terms(text, cap=6):
    n = nv_sufi_norm(text)
    out, seen = [], set()
    for w in n.split(' '):
        if not w or len(w) < 2 or w in seen:
            continue
        f = nv_sufi_bare(w)
        if any((x in STOPWORDS or x in NV_SQ or x in NV_SF) for x in f):
            continue
        seen.add(w)
        out.append(w)
    return out[:cap]


# ------------------------------------------------------- NawahSufiIndex (port)
def term_expr(w, prefix=True, body=True):
    """One query word: its stem in stem_norm and heading_norm, and optionally the word itself
    in body_norm, and optionally the stem as a prefix match."""
    st = stem(w)
    parts = []
    if prefix:
        parts.append('stem_norm : ("%s" OR "%s"*)' % (st, st))
        parts.append('heading_norm : ("%s" OR "%s"*)' % (st, st))
    else:
        parts.append('stem_norm : "%s"' % st)
        parts.append('heading_norm : "%s"' % st)
    if body:
        parts.append('body_norm : "%s"' % w)
    return '(' + ' OR '.join(parts) + ')'


def all_query(terms):
    return ' AND '.join(term_expr(t) for t in terms) if terms else None


def any_query(terms):
    return ' OR '.join(term_expr(t) for t in terms) if terms else None


def df(c, term):
    """How many passages match one term, exactly as BrainWalk.df asks it (BrainWalk.kt:154).

    This used to go through term_expr(term, False), which also matches the *stem* of the word
    against stem_norm and heading_norm. That makes the harness think a word the books never use is
    known: "بياكلوا" reads 18 here and 0 on the phone, so the harness kept words the phone drops and
    refused questions the phone answers. The phone matches the raw token, so this does too.
    """
    try:
        return c.q("select count(*) from passages_fts where passages_fts match ?", (term,))[0][0]
    except sqlite3.Error:
        return 0


def unseen_terms(c, terms):
    return set(t for t in terms if df(c, t) == 0)


def idf_map(c, terms):
    """IDF per term: a word the corpus has never seen dominates the score, which is the point."""
    import math
    n = c.q("select count(*) from passages", ())[0][0]
    out = {}
    for t in terms:
        d = df(c, t)
        out[t] = math.log((n + 1.0) / (d + 1.0))
    return out


def cov_set(terms, text, heading, sub=False):
    """Which of the question's terms the passage actually carries."""
    got = set()
    if sub:
        n = bw_norm(text or '')
        for w in terms:
            if w in n:
                got.add(w)
        return got
    stems = set()
    for t in (norm(text or '') + ' ' + norm(heading or '')).split(' '):
        if t:
            stems.add(stem(t))
    for w in terms:
        if stem(w) in stems:
            got.add(w)
    return got


def gate(terms, got, idfs, unseen):
    """Accept a passage only if it carries the question, judged by weight not by count."""
    r = idf_ratio(terms, got, idfs)
    nmin = 1 if len(terms) == 1 else 2
    if len(got) < nmin:
        return False
    return r >= (0.7 if unseen else 0.5)


def idf_ratio(terms, got, idfs):
    tot = sum(idfs[t] for t in terms)
    if not tot:
        return 0.0
    return sum(idfs[t] for t in got) / tot


def need_for(n):
    return 1 if n <= 1 else max(2, (6 * n + 9) // 10)


def coverage(terms, text, heading):
    s = set()
    for t in (norm(text or '') + ' ' + norm(heading or '')).split(' '):
        if t:
            s.add(stem(t))
    if not s:
        return 0
    return sum(1 for w in terms if stem(w) in s)


COLUMNS = ("SELECT b.short_title, b.author, p.heading, p.ord, p.heading_ord, "
           "p.chunk_start, p.chunk_end, p.text ")
SCORE = ", bm25(passages_fts, 1.0, 1.5, 2.0, 0.4) AS score "
WEIGHTS = {'head4': '1.0, 1.5, 4.0, 0.4', 'head6': '1.0, 1.5, 6.0, 0.4', 'head4lowbody': '0.6, 1.5, 4.0, 0.4'}
ROWS_FROM = ("FROM passages_fts f JOIN passages p ON p.id = f.rowid "
             "JOIN books b ON b.id = p.book_id WHERE passages_fts MATCH ?")


class Corpus:
    """The phone's database, opened once, the way SufiStore keeps one connection."""

    def __init__(self, path):
        self.path = path
        self.db = None
        self.opens = 0
        self.book_rows = None
        self.book_index = None
        self.stats = {'sql': 0, 'rows': 0}

    def open(self):
        if self.db is None:
            t = time.perf_counter()
            self.db = sqlite3.connect(self.path)
            self.db.execute('PRAGMA query_only=1')
            self.db.execute('SELECT count(*) FROM sqlite_master').fetchone()
            self.opens += 1
            self.open_ms = (time.perf_counter() - t) * 1000
        return self.db

    def q(self, sql, args):
        self.stats['sql'] += 1
        cur = self.db.execute(sql, args)
        rows = cur.fetchall()
        self.stats['rows'] += len(rows)
        return rows

    def books(self):
        if self.book_rows is None:
            self.book_rows = self.q("SELECT id, short_title, title, author FROM books", ())
        return self.book_rows

    def book_keys(self):
        if self.book_index is None:
            idx = []
            for bid, short, title, author in self.books():
                key = norm(' '.join([x for x in (short or '', title or '', author or '') if x]))
                toks = set(t for t in key.split(' ') if t)
                idx.append({'id': bid, 'tokens': toks, 'stems': set(stem(t) for t in toks),
                            'shortNorm': norm(short or '')})
            self.book_index = idx
        return self.book_index


def resolve_books(c, query, exact=False):
    qn = norm(query)
    qt = [t for t in qn.split(' ') if t]
    if not qt:
        return [], []
    covs = []
    for b in c.book_keys():
        cov = sum(1 for t in qt if t in b['tokens'] or stem(t) in b['stems'])
        if len(qt) == 1:
            single = cov == 1 and (qn == b['shortNorm'] or qn in b['tokens'])
            covs.append(1 if single else 0)
            continue
        need = max(2, (len(qt) * 3 + 4) // 5)
        covs.append(cov if cov >= need else 0)
    if exact:
        # a query word that IS a book's short title names that book, whatever the rest scores
        hit = [b for b in c.book_keys() if b['shortNorm'] in qt and b['shortNorm']]
        if hit:
            consumed = set()
            for b in hit:
                for t in qt:
                    if t in b['tokens'] or stem(t) in b['stems']:
                        consumed.add(t)
            return [b['id'] for b in hit], [t for t in qt if t not in consumed]
    best = max(covs) if covs else 0
    if best == 0:
        return [], qt
    chosen = [b for b, cv in zip(c.book_keys(), covs) if cv == best]
    consumed = set()
    for b in chosen:
        for t in qt:
            if t in b['tokens'] or stem(t) in b['stems']:
                consumed.add(t)
    return [b['id'] for b in chosen], [t for t in qt if t not in consumed]


def rows(c, sql, args):
    out = []
    for r in c.q(sql, args):
        out.append({'book': r[0], 'author': r[1], 'heading': r[2], 'ord': r[3],
                    'headingOrd': r[4], 'chunkStart': r[5], 'chunkEnd': r[6],
                    'text': r[7], 'score': (r[8] if len(r) > 8 else 0.0)})
    return out


def rows_sql(ids, weights=None):
    score = (', bm25(passages_fts, %s) AS score ' % weights) if weights else SCORE
    sql = COLUMNS + score + ROWS_FROM
    if ids:
        sql += " AND p.book_id IN (" + ','.join(str(i) for i in ids) + ")"
    return sql + " ORDER BY score LIMIT ?"


def recall(c, query, limit=4, variant=()):
    """NawahSufiIndex.recall, statement for statement, with stage timings."""
    t = {}
    st = time.perf_counter()
    terms = [x for x in norm(query).split(' ') if x]
    t['terms'] = (time.perf_counter() - st) * 1000
    if not terms:
        return {'kind': 'none', 'hits': [], 'stage': t, 'terms': terms}
    st = time.perf_counter()
    ids, remaining = resolve_books(c, query, exact=('bookexact' in variant))
    t['resolve'] = (time.perf_counter() - st) * 1000
    target = remaining if ids else terms
    if ids and not remaining:
        sql = COLUMNS + ", 0.0 AS score FROM passages p JOIN books b ON b.id = p.book_id " \
              "WHERE p.book_id IN (" + ','.join(str(i) for i in ids) + ") ORDER BY p.id LIMIT ?"
        st = time.perf_counter()
        r = rows(c, sql, (limit,))
        t['browse'] = (time.perf_counter() - st) * 1000
        return {'kind': 'browse', 'hits': r, 'stage': t, 'terms': terms}
    if not target:
        return {'kind': 'none', 'hits': [], 'stage': t, 'terms': terms}
    t['and'] = 0.0
    t['or'] = 0.0
    t['cover'] = 0.0
    pre = ('noprefix' not in variant)
    body = ('nobody' not in variant)
    wt = next((WEIGHTS[k] for k in WEIGHTS if k in variant), None)
    a = ' AND '.join(term_expr(t, pre, body) for t in target) if target else None
    if 'and3' in variant and len(target) > 3:
        st = time.perf_counter()
        ranked0 = sorted(target, key=lambda t: df(c, t))
        t['df'] = (time.perf_counter() - st) * 1000
        a3 = ' AND '.join(term_expr(x, pre, body) for x in ranked0[:3])
    else:
        a3 = None
    if a:
        st = time.perf_counter()
        r = rows(c, rows_sql(ids, wt), (a, limit))
        t['and'] = (time.perf_counter() - st) * 1000
        if r and 'and3' not in variant:
            return {'kind': 'books', 'hits': r, 'stage': t, 'terms': terms}
        if a3:
            st2 = time.perf_counter()
            r3 = rows(c, rows_sql(ids, wt), (a3, limit * 5))
            t['and'] = t.get('and', 0) + (time.perf_counter() - st2) * 1000
            if r3:
                need3 = need_for(len(target))
                kept3 = sorted(((h, coverage(target, h['text'], h['heading'])) for h in r3),
                               key=lambda p: (-p[1], p[0]['score']))
                kept3 = [h for h, cv in kept3 if cv >= need3][:limit]
                if kept3:
                    return {'kind': 'books', 'hits': kept3, 'stage': t, 'terms': terms}
    if len(target) < 2:
        return {'kind': 'none', 'hits': [], 'stage': t, 'terms': terms}
    an = ' OR '.join(term_expr(t, pre) for t in target) if target else None
    if 'rare' in variant and len(target) > 3:
        st = time.perf_counter()
        ranked = sorted(target, key=lambda t: df(c, t))
        t['df'] = (time.perf_counter() - st) * 1000
        k = 4 if 'rare4' in variant else 3
        an = ' OR '.join(term_expr(x, pre, body) for x in ranked[:k])
    need = need_for(len(target))
    if 'need75' in variant:
        need = max(2, -(-3 * len(target) // 4))
    wide = min(limit * 5, 60)
    if 'wide30' in variant:
        wide = min(limit * 5, 30)
    st = time.perf_counter()
    cand = rows(c, rows_sql(ids, wt), (an, wide))
    t['or'] = (time.perf_counter() - st) * 1000
    st = time.perf_counter()
    if 'idf' in variant:
        idfs = idf_map(c, target)
        unseen = unseen_terms(c, target)
        scored = []
        for h in cand:
            got = cov_set(target, h['text'], h['heading'])
            rr = idf_ratio(target, got, idfs)
            scored.append((h, len(got), rr, gate(target, got, idfs, unseen)))
        if 'zerogate' in variant:
            kept = [h for h, nm, r, ok in sorted(scored, key=lambda p: (-p[2], p[0]['score']))
                    if ok][:limit]
        else:
            need2 = 1 if len(target) == 1 else 2
            kept = [h for h, nm, r, _ok in sorted(scored, key=lambda p: (-p[2], p[0]['score']))
                    if nm >= need2 and r >= 0.5][:limit]
    else:
        kept = sorted(((h, coverage(target, h['text'], h['heading'])) for h in cand),
                      key=lambda p: (-p[1], p[0]['score']))
        kept = [h for h, cv in kept if cv >= need][:limit]
    t['cover'] = (time.perf_counter() - st) * 1000
    if not kept:
        return {'kind': 'none', 'hits': [], 'stage': t, 'terms': terms}
    return {'kind': 'books', 'hits': kept, 'stage': t, 'terms': terms}


# --------------------------------------------------------------- BrainWalk (port)
ARABIC = re.compile('[\u0621-\u064A]+')
# The phone's own filter, copied verbatim from BrainWalk.kt (STOP at :31, QWORDS at :44).
# The old jsq flag used the page's lists plus suffix stripping, which drops words the phone keeps
# ("عند", "قال"), so it scored a term list the phone never builds. kstop is the exact port.
BW_STOP_KT = set("""من في على الى إلى عن مع هذا هذه ذلك التي الذي ان أن كان كانت ما لا هو هي ثم قد كل بعض غير بين كيف ماذا هل لماذا اين أين متى""".split())
BW_QWORDS_KT = set("""ايه اية ايش وش ليه ليش ازاي مين منين احنا انا قول قولي قوللي ليا احكي احكيلي حكايه اشرح اشرحلي عايز عاوز اعرف ممكن سمحت يا طيب خلاص كمان تاني كده كدا يعني برضو برضه دايما اللي ده دا دي حاجه شي شيء حدثني كلمني عرفني اعملي اعمل اعمللي لخص لخصلي ملخص تلخيص اكتب اكتبلي وريني قارن قابل حكايات قصه قصص اخبار قاله قالت بيقول بتقول يقول تحكي حكيلنا فرق معني تعريف حكم شروط شرط كلام اقوال اسباب انواع كتاب باب فصل صفحه مؤلف صاحب ديوان جزء اذكر اذكرلي ترجمه خبر كام فين امتي""".split())

BW_STOP = set("""من في على الى إلى عن مع هذا هذه ذلك التي الذي ان أن كان كانت ما لا هو هي ثم قد كل بعض غير بين كيف ماذا هل لماذا اين أين متى""".split())
MIN_COVERAGE = 0.5
SEEDS = 8
HOPS = 2
PER_NODE = 3


def bw_norm(s):
    if not s:
        return ''
    out = []
    for ch in s:
        o = ord(ch)
        if 0x064B <= o <= 0x0652 or o in (0x0670, 0x0640):
            continue
        if ch in 'أإآ':
            out.append('ا')
        elif ch == 'ى':
            out.append('ي')
        elif ch == 'ة':
            out.append('ه')
        elif ch == 'ؤ':
            out.append('و')
        elif ch == 'ئ':
            out.append('ي')
        else:
            out.append(ch)
    return ''.join(out)


def bw_terms(q, jsq=False, kstop=False):
    n = bw_norm(q)
    out = []
    for m in ARABIC.findall(n):
        if len(m) <= 2 or m in BW_STOP or m in out:
            continue
        if kstop:
            if m in BW_STOP_KT or m in BW_QWORDS_KT:
                continue
        elif jsq:
            # the page's own content-word filter, which the brain path never got
            if m in NV_SQ or m in NV_SF:
                continue
            if any(x in STOPWORDS or x in NV_SQ or x in NV_SF for x in nv_sufi_bare(m)):
                continue
        out.append(m)
    return out[:12]


def bw_coverage(text, terms):
    if not terms:
        return 0.0
    n = bw_norm(text)
    return sum(1 for t in terms if t in n) / len(terms)


def b_accept(text, terms, mode, ctx):
    """Whether a passage carries enough of the question, and by how much.

    mode 'base' is BrainWalk.accept, line for line (BrainWalk.kt:209): count the terms that appear
    as substrings of the normalised passage, refuse when fewer than two of a multi-term question
    appear, then require min_cov, or 0.75 while an unknown word is in the question. This used to be
    a plain bw_coverage >= min_cov, which is why the harness disagreed with the phone on every
    variant that was not the default: padded 48 in-questions read 37.5/62.5 here against 20.8/22.9
    from the Kotlin driver. 'idf' and 'unseen' stay for reproducing old archaeology.
    """
    if mode == 'base':
        if not terms:
            return False, 0.0
        n = bw_norm(text)
        hit = sum(1 for x in terms if x in n)
        if hit < 2 and len(terms) > 1:
            return False, 0.0
        cov = hit / len(terms)
        need = max(ctx['min_cov'], 0.75) if ctx['unseen'] else ctx['min_cov']
        return cov >= need, cov
    got = cov_set(terms, text, '', sub=True)
    if mode == 'idf':
        cv = idf_ratio(terms, got, ctx['idfs'])
        return gate(terms, got, ctx['idfs'], ctx['unseen']), cv
    cv = (len(got) / len(terms)) if terms else 0.0
    nmin = 1 if len(terms) == 1 else 2
    return (len(got) >= nmin and cv >= (0.75 if ctx['unseen'] else 0.5)), cv


def eg_forms(c, terms):
    """Mirror of BrainWalk.egyptianForms: an Egyptian present-tense بـ form the books never use is
    asked again without the prefix before it is called unknown. The corpus is not touched."""
    out = []
    for w in terms:
        if df(c, w) > 0:
            out.append(w)
            continue
        stem = None
        if len(w) > 4 and (w.startswith('بت') or w.startswith('بي')):
            stem = w[2:]
        elif len(w) > 3 and w.startswith('ب'):
            stem = w[1:]
        out.append(stem if stem and df(c, stem) > 0 else w)
    return list(dict.fromkeys(out))


def title_query(c, question, known):
    """Mirror of BrainWalk.titleQuery: a book title or a fragment of one is never refused."""
    if not known:
        return False
    q = bw_norm(question)
    titles = [bw_norm(r[0]) for r in c.q("select title from books", ())]
    titles = [t for t in titles if len(t) >= 3]
    if any(t in q for t in titles):
        return True
    return any(all(term in t.split(' ') or term in t for term in known) for t in titles)


def brainwalk(c, g, question, min_cov=MIN_COVERAGE, hops=HOPS, seeds=SEEDS, per_node=PER_NODE,
              variant=()):
    """BrainWalk.walk, including its per-node graph queries and per-edge corpus lookups."""
    t = {}
    st = time.perf_counter()
    terms = bw_terms(question, jsq=('jsq' in variant), kstop=('nojsq' not in variant and 'jsq' not in variant))
    t['terms'] = (time.perf_counter() - st) * 1000
    if 'noegprefix' not in variant and terms:
        terms = eg_forms(c, terms)
    if 'nosplit' not in variant and terms:
        # mirror of BrainWalk.walk: a word the books never use is the subject or filler, not a
        # scoring penalty. Refuse when it is half the question or more; otherwise drop it. A book
        # title or title fragment is never refused, because that is how a book gets found.
        unknown = [x for x in terms if df(c, x) == 0]
        known = [x for x in terms if x not in unknown]
        if len(unknown) * 2 >= len(terms):
            if 'notitleguard' in variant or not title_query(c, question, known):
                return {'hits': [], 'notInBooks': True, 'reason': 'not-in-books', 'terms': terms, 'stage': t}
        terms = known
    if not terms:
        return {'hits': [], 'notInBooks': True, 'reason': 'no-terms', 'terms': terms, 'stage': t}
    if 'need2' in variant:
        min_cov = max(min_cov, 2.0 / len(terms)) if len(terms) > 1 else min_cov
    expr = ' OR '.join(terms)
    if 'andfirst' in variant:
        expr = ' AND '.join(terms)
    if 'rare6' in variant and len(terms) > 6:
        st = time.perf_counter()
        ranked = sorted(terms, key=lambda t: df(c, t))
        t['df'] = (time.perf_counter() - st) * 1000
        expr = ' OR '.join(ranked[:6])
    if 'dfseed' in variant:
        st = time.perf_counter()
        ranked = sorted(terms, key=lambda t: df(c, t))
        t['df'] = (time.perf_counter() - st) * 1000
        expr = ' AND '.join(ranked[:3])
    st = time.perf_counter()
    try:
        rows_ = c.q("select p.id, p.heading, b.short_title, p.text from passages_fts "
                    "join passages p on p.id = passages_fts.rowid "
                    "join books b on b.id = p.book_id "
                    "where passages_fts match ? order by bm25(passages_fts) limit %d" % seeds, (expr,))
    except sqlite3.Error as e:
        t['seed'] = (time.perf_counter() - st) * 1000
        return {'hits': [], 'notInBooks': True, 'reason': 'search-failed: %s' % e,
                'terms': terms, 'stage': t}
    t['seed'] = (time.perf_counter() - st) * 1000
    st = time.perf_counter()
    seeded = {}
    mode = 'base'
    if 'idf' in variant:
        mode = 'idf'
    elif 'unseengate' in variant:
        mode = 'unseen'
    ctx = {'min_cov': min_cov,
           'idfs': idf_map(c, terms) if mode == 'idf' else None,
           # BrainWalk sets unseen = false once the split rule has dropped the unknown words, and
           # computes it from the raw list only when the split rule is off.
           'unseen': unseen_terms(c, terms) if (mode in ('idf', 'unseen') or 'nosplit' in variant) else set()}
    for r in rows_:
        pid = int(r[0]); text = r[3] or ''
        ok, cv = b_accept(text, terms, mode, ctx)
        if ok:
            seeded[pid] = {'id': pid, 'book': r[2], 'heading': r[1], 'text': text,
                           'coverage': cv, 'how': 'seed', 'via': ''}
    t['cover_seed'] = (time.perf_counter() - st) * 1000
    if ('andfirst' in variant or 'dfseed' in variant) and not seeded and len(terms) > 1:
        st = time.perf_counter()
        expr2 = ' OR '.join(terms)
        rows_ = c.q("select p.id, p.heading, b.short_title, p.text from passages_fts "
                    "join passages p on p.id = passages_fts.rowid "
                    "join books b on b.id = p.book_id "
                    "where passages_fts match ? order by bm25(passages_fts) limit %d" % seeds, (expr2,))
        for r in rows_:
            pid = int(r[0]); text = r[3] or ''
            ok3, cv = b_accept(text, terms, mode, ctx)
            if ok3:
                seeded[pid] = {'id': pid, 'book': r[2], 'heading': r[1], 'text': text,
                               'coverage': cv, 'how': 'seed', 'via': ''}
        t['seed'] += (time.perf_counter() - st) * 1000
    t['hop'] = 0.0
    if not seeded:
        return {'hits': [], 'notInBooks': True, 'reason': 'not-in-books', 'terms': terms, 'stage': t}
    allh = dict(seeded)
    if g is not None:
        st = time.perf_counter()
        frontier = list(seeded)
        hop = 1
        batch = 'batch' in variant
        while hop <= hops and frontier:
            nxt = []
            if batch:
                marks = ','.join('?' * len(frontier))
                all_edges = g.q("select src, dst, via from edge where src in (%s) and kind = 'bridge' "
                                "order by src, weight desc" % marks,
                                tuple(str(p) for p in frontier))
                by_src = {}
                for s_, d_, v_ in all_edges:
                    lst = by_src.setdefault(int(s_), [])
                    if len(lst) < per_node:
                        lst.append((d_, v_))
                edges_for = [(p, by_src.get(p, [])) for p in frontier]
            else:
                edges_for = [(p, g.q("select dst, via from edge where src = ? and kind = 'bridge' "
                                     "order by weight desc limit %d" % per_node, (str(p),)))
                             for p in frontier]
            for pid, edges in edges_for:
                for e in edges:
                    dst = int(e[0])
                    if dst in allh:
                        continue
                    found = c.q("select p.heading, b.short_title, p.text from passages p "
                                "join books b on b.id = p.book_id where p.id = ?", (str(dst),))
                    if not found:
                        continue
                    hd, bk, tx = found[0]
                    ok2, cv = b_accept(tx or '', terms, mode, ctx)
                    if ok2:
                        allh[dst] = {'id': dst, 'book': bk, 'heading': hd, 'text': tx or '',
                                     'coverage': cv, 'how': 'hop%d:bridge' % hop, 'via': e[1] or ''}
                        nxt.append(dst)
            frontier = nxt
            hop += 1
        t['hop'] = (time.perf_counter() - st) * 1000
    hits = sorted(allh.values(), key=lambda h: (0 if h['how'] != 'seed' else 1, h['coverage']),
                  reverse=True)
    return {'hits': hits, 'notInBooks': False, 'reason': 'found', 'terms': terms, 'stage': t}


# ------------------------------------------------------------------- the runner
def prompt_chars(hits, clip=900, cap=4):
    """What nvSufiPrompt puts in front of the model: up to 4 passages clipped to 900 chars."""
    total = 0
    for h in hits[:cap]:
        total += len((h['text'] or '')[:clip])
    return total


def run(questions, db, graph, path, variant=None, repeat=1, warm=True):
    c = Corpus(db)
    c.open()
    g = None
    if graph and path in ('b', 'ab'):
        g = Corpus(graph)
        g.open()

    META.clear(); ORD2ID.clear()
    for pid, book, hd, od in c.q("select p.id, b.short_title, p.heading, p.ord from passages p "
                                 "join books b on b.id=p.book_id", ()):
        META[pid] = (book, hd)
        ORD2ID[(book, od)] = pid

    vset = set(x for x in (variant or '').split(',') if x)
    if warm:
        # one throwaway query so the page cache is not the story for question 1
        recall(c, 'الصبر والشكر', 4, vset) if path == 'a' else brainwalk(c, g, 'الصبر والشكر', variant=vset)

    out = []
    for q in questions:
        rec = {'id': q['id'], 'q': q['q'], 'kind': q.get('kind', 'in'),
               'gold': q.get('gold', []), 'tier': q.get('tier', ''), 'src': q.get('src', ''),
               'runs': []}
        for _ in range(repeat):
            c.stats = {'sql': 0, 'rows': 0}
            t0 = time.perf_counter()
            if path == 'a':
                js = nv_sufi_terms(q['q'])
                r = recall(c, ' '.join(js), 4, vset) if js else {'kind': 'skip', 'hits': [], 'stage': {}, 'terms': []}
                ids = [h['ord'] for h in r['hits']]
                hit_ids = [passage_id_of(c, h) for h in r['hits']]
            else:
                r = brainwalk(c, g, q['q'], variant=vset)
                hit_ids = [h['id'] for h in r['hits']]
                ids = []
            ms = (time.perf_counter() - t0) * 1000
            _sql, _rows = c.stats['sql'], c.stats['rows']
            rec['runs'].append({'ms': ms, 'stage': r['stage'], 'n': len(r['hits']),
                                'sql': _sql, 'rows': _rows,
                                'kind': r.get('kind', 'walk'),
                                'reason': r.get('reason', ''),
                                'hits': hit_ids, 'terms': r['terms'],
                                'prompt_chars': prompt_chars(r['hits']),
                                'top': [(h.get('book'), (h.get('heading') or '')[:40])
                                        for h in r['hits'][:4]]})
        out.append(rec)
    return out


_pid_cache = {}
META = {}
ORD2ID = {}


def passage_id_of(c, h):
    """NawahSufiIndex.Hit carries ord, not id; map (book, ord) back to the passage id."""
    key = (h['book'], h['ord'])
    if key in ORD2ID:
        return ORD2ID[key]
    if key not in _pid_cache:
        r = c.q("select p.id from passages p join books b on b.id=p.book_id "
                "where b.short_title=? and p.ord=?", key)
        _pid_cache[key] = r[0][0] if r else None
    return _pid_cache[key]


def metrics(records):
    lat, sqls, rowsn, pchars = [], [], [], []
    hit1 = hit4 = 0
    chap4 = 0
    mrr = 0.0
    pos_hit1 = pos_hit4 = 0
    neg_ok = 0
    neg = 0
    pos = 0
    for r in records:
        run_ = r['runs'][0]
        lat.append(run_['ms']); sqls.append(run_['sql']); rowsn.append(run_['rows'])
        pchars.append(run_['prompt_chars'])
        gold = set(str(x) for x in r['gold'])
        got = [str(x) for x in run_['hits']]
        if r['kind'] == 'out':
            neg += 1
            if not got:
                neg_ok += 1
            continue
        pos += 1
        rank = None
        for i, pid in enumerate(got[:4]):
            if pid in gold:
                rank = i + 1
                break
        if rank is None:
            gchap = set(META.get(int(g), (None, None)) for g in gold)
            for i, pid in enumerate(got[:4]):
                try:
                    if META.get(int(pid)) in gchap and META.get(int(pid))[1]:
                        r['chapter_rank'] = i + 1
                        break
                except (TypeError, ValueError):
                    pass
        if rank == 1:
            hit1 += 1
        if rank:
            hit4 += 1
            mrr += 1.0 / rank
        if rank or r.get('chapter_rank'):
            chap4 += 1
    def pct(a, b):
        return round(100.0 * a / b, 1) if b else 0.0
    lat_sorted = sorted(lat)
    return {
        'n': len(records), 'positives': pos, 'negatives': neg,
        'hit@1': pct(hit1, pos), 'hit@4': pct(hit4, pos),
        'chapter@4': pct(chap4, pos),
        'mrr@4': round(mrr / pos, 3) if pos else 0.0,
        'refusal_acc': pct(neg_ok, neg),
        'ms_median': round(statistics.median(lat), 1),
        'ms_p95': round(lat_sorted[int(len(lat_sorted) * 0.95) - 1], 1) if lat_sorted else 0,
        'ms_max': round(max(lat), 1) if lat else 0,
        'sql_median': statistics.median(sqls) if sqls else 0,
        'rows_median': statistics.median(rowsn) if rowsn else 0,
        'prompt_chars_median': statistics.median(pchars) if pchars else 0,
    }


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument('--questions', required=True)
    ap.add_argument('--db', default='/tmp/sufi_corpus.db')
    ap.add_argument('--graph', default='/tmp/brain_graph.db')
    ap.add_argument('--path', default='a')
    ap.add_argument('--variant', default='')
    ap.add_argument('--repeat', type=int, default=1)
    ap.add_argument('--json', default='')
    ap.add_argument('--verbose', action='store_true')
    a = ap.parse_args()
    # jsq is not a variant any more: it is the phone's own term filter, so it is always on.
    # --variant nojsq turns it off only to reproduce an old, wrong measurement.
    _v = [x for x in (a.variant or '').split(',')
          if x and x not in ('jsq', 'kstop', 'split', 'egprefix', 'titleguard', 'unseensplit')]
    if 'nojsq' not in _v and 'jsq' not in _v:
        _v.append('kstop')
    for on, off in (('split', 'nosplit'), ('egprefix', 'noegprefix'), ('titleguard', 'notitleguard')):
        if off not in _v:
            _v.append(on)
    a.variant = ','.join(_v)
    print('# path=%s variant=%s' % (a.path, a.variant))
    # No warning needed any more: b_accept is BrainWalk.accept line for line, and every variant row
    # below was checked against the Kotlin driver (nosplit clean 39.6/66.7 refusal 6/6, padded
    # 20.8/22.9 refusal 6/6, default clean and padded 39.6/66.7 refusal 5/6, noegprefix 39.6/68.8
    # refusal 5/6). If a future change breaks that, put the warning back rather than shipping the row.
    qs = json.load(open(a.questions))
    recs = run(qs, a.db, a.graph, a.path, a.variant, a.repeat)
    m = metrics(recs)
    m['path'] = a.path
    m['variant'] = a.variant
    tiers = {}
    for tier in ('eg', 'orig'):
        sub = [r for r in recs if r.get('tier') == tier]
        if sub:
            tiers[tier] = metrics(sub)
    if tiers:
        m['tiers'] = tiers
        head = tiers.get('eg') or next(iter(tiers.values()))
        print('# headline tier=%s hit@1=%s hit@4=%s n=%s' % (
            'eg' if 'eg' in tiers else next(iter(tiers)), head['hit@1'], head['hit@4'], head['positives']))
    print(json.dumps(m, ensure_ascii=False))
    if a.verbose:
        for r in recs:
            run_ = r['runs'][0]
            gold = set(str(x) for x in r['gold'])
            got = [str(x) for x in run_['hits']]
            rank = next((i + 1 for i, p in enumerate(got[:4]) if p in gold), None)
            print('%-3s %-6s %6.1fms %2dsql %-6s rank=%s | %s' % (
                r['id'], r['kind'], run_['ms'], run_['sql'], run_['kind'], rank, r['q'][:60]))
            if rank is None and r['kind'] == 'in':
                print('      gold=%s got=%s top=%s' % (sorted(gold), got[:4], run_['top'][:2]))
    if a.json:
        json.dump({'metrics': m, 'records': recs}, open(a.json, 'w'), ensure_ascii=False, indent=1)


if __name__ == '__main__':
    main()
