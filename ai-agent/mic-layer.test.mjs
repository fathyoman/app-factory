import { execFileSync } from 'node:child_process';
// The layer is imported by a path built from this file's own location, so the
// test runs wherever the repo is checked out.
const MIC_LAYER = new URL('./mic-layer.js', import.meta.url).href;
const tests = {
  t1_one_transcript: `
    const got=[]; M.on('transcript',r=>got.push(r));
    let H=null; M.register({name:'a',available:()=>true,start:h=>{H=h;setTimeout(()=>h.onResult('اهلا'),20);},stop(){}});
    M.open(); await sleep(80);
    if(got.length!==1||!got[0].ok) return fail('expected one ok transcript, got '+JSON.stringify(got));
    if(M.state()!=='idle') return fail('state '+M.state());
    pass('one capture, one transcript, back to idle');`,
  t2_late_result_dropped: `
    const got=[]; M.on('transcript',r=>got.push(r));
    let H1=null,H2=null;
    M.register({name:'a',available:()=>true,start:h=>{H1=h;},stop(){}});
    M.open(); await sleep(10);
    M.abort('restart');
    M.register({name:'a',available:()=>true,start:h=>{H2=h;setTimeout(()=>h.onResult('جديد'),20);},stop(){}});
    M.open(); await sleep(60);
    H1.onResult('قديم'); await sleep(30);
    if(got.length!==1) return fail('got '+got.length+' transcripts, a late one leaked');
    if(got[0].text!=='جديد') return fail('wrong text '+got[0].text);
    pass('a late result from the closed capture is dropped');`,
  t3_never_while_speaking: `
    let speaking=true; M.setSpeakCheck(()=>speaking);
    let started=0; M.register({name:'a',available:()=>true,start(){started++;},stop(){}});
    const ok1=M.open(); await sleep(20);
    if(ok1||started) return fail('opened the mic while speaking');
    if(!/بتكلم/.test(M.lastError())) return fail('reason: '+M.lastError());
    speaking=false; const ok2=M.open(); await sleep(20);
    if(!ok2||started!==1) return fail('did not open once speaking stopped');
    pass('refuses while speaking, opens after, with a plain reason');`,
  t4_quiet_always_restored: `
    let muted=0,restored=0;
    M.setQuiet({mute:()=>muted++,restore:()=>restored++});
    M.register({name:'a',available:()=>true,start:h=>{setTimeout(()=>h.onError('engine-failed','boom'),20);},stop(){}});
    const errs=[]; M.on('error',e=>errs.push(e.code));
    M.open(); await sleep(80);
    if(muted!==1||restored<1) return fail('mute '+muted+' restore '+restored);
    if(errs[0]!=='engine-failed') return fail('error code '+errs[0]);
    if(M.state()!=='idle') return fail('stuck in '+M.state());
    pass('MicQuiet muted and restored around an error, state back to idle');`,
  t5_no_speech_has_a_reason: `
    const got=[]; M.on('transcript',r=>got.push(r));
    M.register({name:'a',available:()=>true,start:h=>{setTimeout(()=>h.onEnd(),20);},stop(){}});
    M.open(); await sleep(80);
    if(got.length!==1||got[0].ok) return fail('got '+JSON.stringify(got));
    if(!/مسمعتش/.test(got[0].reason)) return fail('reason '+got[0].reason);
    pass('silence is reported as no-speech in Arabic, not as silence');`,
  t6_open_timeout: `
    const got=[]; M.on('transcript',r=>got.push(r));
    M.register({name:'a',available:()=>true,start(){},stop(){}});
    M.open({openTimeoutMs:60}); await sleep(160);
    if(got.length!==1||got[0].code!=='open-timeout') return fail('got '+JSON.stringify(got));
    pass('an engine that never opens reports a timeout instead of hanging');`,
  t7_busy_refused: `
    M.register({name:'a',available:()=>true,start(){},stop(){}});
    const first=M.open(); const second=M.open();
    if(!first) return fail('first open failed');
    if(second) return fail('a second capture was allowed to start');
    pass('a second capture is refused while one is open');`,
  /* A capture the layer has given up on must be dead: told to stop, and unable to come back through
     a late onOpen/onResult. Before this, a timeout left the engine running and the transcript of the
     abandoned capture was still delivered. */
  t8_timeout_releases_the_capture: `
    const got=[]; M.on('transcript',r=>got.push(r));
    let H=null, stopped=0;
    M.register({name:'a',available:()=>true,start:h=>{H=h;},stop(){stopped++;}});
    M.open({openTimeoutMs:50}); await sleep(140);
    if(got.length!==1||got[0].code!=='open-timeout') return fail('no timeout: '+JSON.stringify(got));
    if(stopped!==1) return fail('the backend was never told to stop ('+stopped+')');
    H.onOpen(); await sleep(20);
    if(M.state()!=='idle') return fail('a late onOpen brought it back to '+M.state());
    H.onResult('متأخر'); await sleep(40);
    if(got.length!==1) return fail('a late result after a timeout was delivered: '+JSON.stringify(got));
    pass('a timeout stops the capture and a late open or result cannot bring it back');`,
  /* One transcript per capture, as the file's own rule says: a second result from the same capture
     used to be delivered as a second utterance. */
  t9_one_result_per_capture: `
    const got=[]; M.on('transcript',r=>got.push(r));
    let H=null;
    M.register({name:'a',available:()=>true,start:h=>{H=h;},stop(){}});
    M.open(); await sleep(20);
    H.onResult('اول'); H.onResult('تاني'); await sleep(40);
    if(got.length!==1) return fail('two results from one capture produced '+got.length+' transcripts');
    if(got[0].text!=='اول') return fail('wrong text '+got[0].text);
    pass('a second result from the same capture is dropped');`
};
let bad=0;
for (const [name, body] of Object.entries(tests)) {
  const src = `
globalThis.window=globalThis;
await import('${MIC_LAYER}');
const M=globalThis.Mic;
const sleep=ms=>new Promise(r=>setTimeout(r,ms));
const pass=m=>{console.log('PASS ${name}: '+m);process.exit(0);};
const fail=m=>{console.log('FAIL ${name}: '+m);process.exit(1);};
(async()=>{
${body}
})();
await sleep(4000); fail('timeout');`;
  try { execFileSync(process.execPath, ['--input-type=module','-e',src], {stdio:'pipe',timeout:15000}); }
  catch(e){ bad++; process.stdout.write(e.stdout?.toString()||''); if(!e.stdout?.length) console.log('FAIL '+name+': '+e.message); }
}
console.log(bad? ('FAILURES: '+bad) : 'ALL PASS');
process.exit(bad?1:0);
