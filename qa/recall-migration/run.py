#!/usr/bin/env python3
"""فحص ترقية سجل الاسترجاع: قاعدة 1299 فيها السؤال الخام، وبعد الترقية مفيش نص.

بيقرا نفس SQL اللي في SqliteMemoryStore.kt، بيبني قاعدة بالشكل القديم (recall_log فيه عمود query)،
بيحط سطر بسؤال اصطناعي (مش سؤال فتحي)، بيطبّق جمل الترقية، وبعدها بيتأكد:
- الجدول الجديد فيه qh وn ومفيهوش query.
- السطر القديم مش موجود، والنص الخام مش موجود في أي مكان في ملف القاعدة.
- messages و days لسه زي ما هما.

اللي مش بيغطيه: تنفيذ Android نفسه (SQLiteOpenHelper) — ده بيتغطى بالبناء. اللي بيتغطى هنا هو SQL.
"""
import re, sqlite3, sys, tempfile, os

kt = open(os.path.join(os.path.dirname(__file__), '../../app/src/main/java/com/builder/htmlapp/localbrain/SqliteMemoryStore.kt'), encoding='utf-8').read()

def const(name):
    m = re.search(r'const val ' + name + r' =\s*((?:"[^"]*"\s*\+?\s*)+)', kt)
    if not m:
        print('FAIL: ' + name + ' مش موجود'); sys.exit(1)
    return ''.join(re.findall(r'"([^"]*)"', m.group(1)))

recall_sql = const('RECALL_LOG_SQL')
facts_sql = const('FACTS_SQL')
links_sql = const('LINKS_SQL')
if 'qh TEXT NOT NULL' not in recall_sql:
    print('FAIL: الجدول الجديد مش فيه عمود البصمة'); sys.exit(1)
if 'query TEXT' in recall_sql:
    print('FAIL: الجدول الجديد لسه فيه عمود السؤال'); sys.exit(1)
if 'DROP TABLE IF EXISTS recall_log' not in kt:
    print('FAIL: مفيش مسح للجدول القديم في الترقية'); sys.exit(1)

SECRET = 'سؤال اصطناعي فيه اسم شخص ومكان للاختبار فقط'
db_path = tempfile.mktemp(suffix='.db')
db = sqlite3.connect(db_path)
# شكل 1299 (v4)
db.executescript('''
CREATE TABLE messages (id INTEGER PRIMARY KEY AUTOINCREMENT, conv TEXT NOT NULL, hash TEXT NOT NULL,
  role TEXT NOT NULL, content TEXT NOT NULL, ts INTEGER NOT NULL, UNIQUE(conv, hash));
CREATE TABLE days (day TEXT PRIMARY KEY, summary TEXT NOT NULL, updated INTEGER NOT NULL);
CREATE TABLE recall_log (id INTEGER PRIMARY KEY AUTOINCREMENT, ts INTEGER NOT NULL, query TEXT NOT NULL,
  row TEXT NOT NULL, used INTEGER NOT NULL DEFAULT 0);
''')
db.execute("INSERT INTO messages(conv,hash,role,content,ts) VALUES('c0','h1','user','رسالة محفوظة',1)")
db.execute("INSERT INTO days(day,summary,updated) VALUES('2026-12-20','ملخص',1)")
db.execute("INSERT INTO recall_log(ts,query,row,used) VALUES(1,?,'{}',0)", (SECRET,))
db.commit()

# الترقية زي ما هي في الكود
db.execute('DROP TABLE IF EXISTS recall_log')
db.execute(recall_sql)
db.execute(facts_sql)
db.execute(links_sql)
db.commit()

cols = [r[1] for r in db.execute('PRAGMA table_info(recall_log)')]
ok = True
if 'qh' not in cols or 'n' not in cols or 'query' in cols:
    print('FAIL: أعمدة الجدول الجديد غلط: ' + ','.join(cols)); ok = False
if db.execute('SELECT COUNT(*) FROM recall_log').fetchone()[0] != 0:
    print('FAIL: السطور القديمة لسه في الجدول'); ok = False
if db.execute('SELECT COUNT(*) FROM messages').fetchone()[0] != 1:
    print('FAIL: جدول الرسايل اتأثر'); ok = False
if db.execute('SELECT COUNT(*) FROM days').fetchone()[0] != 1:
    print('FAIL: جدول اليوميات اتأثر'); ok = False
db.close()

raw = open(db_path, 'rb').read()
if SECRET.encode('utf-8') in raw:
    print('FAIL: النص الخام لسه موجود في ملف القاعدة بعد الترقية'); ok = False
os.unlink(db_path)

print('PASS: الترقية بتمسح الجدول القديم وتبنيه بـ qh/n، والرسايل واليوميات زي ما هما، والنص الخام مش في الملف' if ok else 'FAIL')
sys.exit(0 if ok else 1)
