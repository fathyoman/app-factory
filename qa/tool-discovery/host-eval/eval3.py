import json, subprocess, re, time
cases = json.load(open('/tmp/llm/cases.json'))
full = open('/tmp/llm/tools_full.txt').read()
BIN='/tmp/llm/llama-b13171/llama-cli'; MODEL='/tmp/llm/model.gguf'
SYS=("عندك الأدوات دي بس:\n%s\n"
     "ممنوع ترد بكلام عادي. رد بكائن JSON واحد بس: {\"tool\":\"اسم\",\"args\":{...}} أو {\"final\":\"الرد\"}.\n/no_think")
out=open('/tmp/llm/results.jsonl','a')
def ask(system,q):
    p=subprocess.run([BIN,'-m',MODEL,'-sys',system,'-p',q,'-n','48','--temp','0','-c','8192','--no-warmup','-st','--simple-io'],capture_output=True,text=True,timeout=600)
    t=p.stdout
    m=re.findall(r'"tool"\s*:\s*"([a-z_]+)"',t)
    if m: return m[-1]
    if '"final"' in t: return '(final)'
    return '(none)'
for arm in ('full','disc'):
    for i,c in enumerate(cases):
        system=SYS%(full if arm=='full' else c['text'])
        t0=time.time()
        try: got=ask(system,c['q'])
        except Exception as e: got='(error)'
        out.write(json.dumps({'arm':arm,'i':i,'q':c['q'],'want':c['want'],'got':got,'ms':int((time.time()-t0)*1000)},ensure_ascii=False)+'\n'); out.flush()
        print(arm,i,c['want'],'->',got,int(time.time()-t0),flush=True)
print('DONE',flush=True)
