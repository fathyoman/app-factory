#!/usr/bin/env python3
"""Measure what building the index costs, and what each column costs in storage.

Re-runnable: python3 build_index.py [--db sufi_corpus.db] [--out /tmp]
Builds, from the passages table alone, the same FTS5 index the phone ships (4 columns), then a
slimmer one without body_norm, and reports wall time and bytes for each.
"""
import argparse, os, shutil, sqlite3, time

def build(src, dst, columns, drop_body_norm=False):
    if os.path.exists(dst):
        os.remove(dst)
    shutil.copy(src, dst)
    db = sqlite3.connect(dst)
    db.execute("PRAGMA journal_mode=OFF")
    db.execute("PRAGMA synchronous=OFF")
    if drop_body_norm:
        db.executescript("""
          CREATE TABLE p2(id INTEGER PRIMARY KEY, book_id INTEGER NOT NULL, ord INTEGER NOT NULL,
            heading TEXT, text TEXT NOT NULL, stem_norm TEXT NOT NULL, heading_norm TEXT,
            heading_ord INTEGER, book_norm TEXT NOT NULL, chunk_start INTEGER, chunk_end INTEGER);
          INSERT INTO p2 SELECT id,book_id,ord,heading,text,stem_norm,heading_norm,heading_ord,
            book_norm,chunk_start,chunk_end FROM passages;
          DROP TABLE passages;
          ALTER TABLE p2 RENAME TO passages;
        """)
    db.execute("DROP TABLE IF EXISTS passages_fts")
    db.execute("CREATE VIRTUAL TABLE passages_fts USING fts5(%s, content='passages', "
               "content_rowid='id', tokenize=\"unicode61 remove_diacritics 2\")" % ','.join(columns))
    t = time.perf_counter()
    db.execute("INSERT INTO passages_fts(passages_fts) VALUES('rebuild')")
    build_ms = (time.perf_counter() - t) * 1000
    db.commit()
    db.execute("VACUUM")
    db.commit()
    sizes = dict(db.execute("select name, sum(pgsize) from dbstat group by name").fetchall())
    total = os.path.getsize(dst)
    db.close()
    return build_ms, sizes, total

def main():
    ap = argparse.ArgumentParser()
    ap.add_argument('--db', default='/tmp/sufi_corpus.db')
    ap.add_argument('--out', default='/tmp')
    a = ap.parse_args()
    cases = [
        ('4 columns, body_norm kept (ships today)',
         ['body_norm', 'stem_norm', 'heading_norm', 'book_norm'], False),
        ('3 columns, no body_norm',
         ['stem_norm', 'heading_norm', 'book_norm'], True),
        ('3 columns, no body_norm, no book_norm',
         ['stem_norm', 'heading_norm'], True),
    ]
    for label, cols, drop in cases:
        dst = os.path.join(a.out, 'idx_test.db')
        ms, sizes, total = build(a.db, dst, cols, drop)
        print('%-42s build %7.0f ms  file %6.1f MB  fts %5.1f MB  passages %6.1f MB' % (
            label, ms, total / 1e6,
            sizes.get('passages_fts_data', 0) / 1e6, sizes.get('passages', 0) / 1e6))
    if os.path.exists(os.path.join(a.out, 'idx_test.db')):
        os.remove(os.path.join(a.out, 'idx_test.db'))

if __name__ == '__main__':
    main()
