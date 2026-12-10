// Each test runs in its own process so no test can contaminate another.
import { execFileSync } from 'node:child_process';
const tests = {
  t1_stream_ends_early: `
    let r=null; V.say({text:'x',chunks:['a','b'],synth:async()=>pcm(1000)}).then(x=>r=x);
    await sleep(150); if(r) return fail('finished before audio started');
    now=1.0; await sleep(150); if(r) return fail('finished at 1.0s, audio runs to 2.06s');
    now=2.2; await sleep(200); if(!r) return fail('never finished'); if(r.reason!=='clock') return fail('reason '+r.reason);
    pass('finishes on the audio clock, not on the text stream');`,
  t2_sentences_one_finish: `
    let r=null; const s=V.begin('reply');
    V.push('one',async()=>pcm(800)); V.push('two',async()=>pcm(800));
    await sleep(200); if(r||!V.isSpeaking()) return fail('ended before end()');
    V.end().then(x=>r=x);
    now=1.8; await sleep(250); if(!r) return fail('no finish after the last sentence');
    if(r!=='clock') return fail('reason '+r);
    pass('two sentences, one finish, from the clock');`,
  t3_stop_is_not_finish: `
    let r=null; V.say({text:'x',chunks:['a'],synth:async()=>pcm(2000)}).then(x=>r=x);
    await sleep(150); V.stop('user'); await sleep(200);
    if(!r) return fail('stop left the utterance hanging');
    if(r.reason==='clock') return fail('stop reported as a normal finish');
    pass('stop is reported as stop ('+r.reason+')');`,
  t4_engine_state: `
    let on=true,r=null; setTimeout(()=>{on=false;},300);
    V.speakEngine({start:()=>{},isSpeaking:()=>on},'x').then(x=>r=x);
    await sleep(200); if(r) return fail('finished while the engine was still talking');
    await sleep(300); if(!r||r.reason!=='engine') return fail('reason '+(r&&r.reason));
    pass('engine finish follows the engine state');`,
  t5_engine_never_starts: `
    let r=null; V.speakEngine({start:()=>{},isSpeaking:()=>false},'x').then(x=>r=x);
    await sleep(2900); if(!r) return fail('hung'); if(r.reason!=='engine-never-started') return fail('reason '+r.reason);
    pass('engine that never starts says so');`,
  t6_late_part_cannot_land: `
    const s1=V.begin('a'); const p=V.push('late',async()=>pcm(1000));
    const s2=V.begin('b'); await p; await sleep(100);
    if(V._endT()>0.2) return fail('a superseded part was scheduled into the new utterance');
    pass('a late part from an old utterance is dropped');`
};
let bad=0;
for (const [name, body] of Object.entries(tests)) {
  const src = `
let now=0;
class FakeCtx{constructor(){this.state='running';this.destination={};}get currentTime(){return now;}resume(){return Promise.resolve();}createGain(){return{gain:{value:1},connect(){},ctx:this};}createBuffer(c,l,sr){const d=new Float32Array(l);return{duration:l/sr,getChannelData:()=>d};}createBufferSource(){return{buffer:null,onended:null,connect(){},start(){},stop(){}};}}
globalThis.window=globalThis; globalThis.AudioContext=FakeCtx;
await import('/tmp/fin/ai-agent/voice-layer.js');
const V=globalThis.Voice; const pcm=ms=>new Float32Array(Math.round(24000*ms/1000));
const sleep=ms=>new Promise(r=>setTimeout(r,ms));
const pass=m=>{console.log('PASS ${name}: '+m);process.exit(0);};
const fail=m=>{console.log('FAIL ${name}: '+m);process.exit(1);};
(async()=>{
${body}
})();
await sleep(4000); fail('timeout');`;
  try { execFileSync(process.execPath, ['--input-type=module','-e',src], {stdio:'pipe',timeout:15000}); }
  catch(e){ bad++; process.stdout.write(e.stdout?.toString()||''); if(!e.stdout?.length) console.log('FAIL '+name+': '+(e.message||e)); }
}
console.log(bad? ('FAILURES: '+bad) : 'ALL PASS');
process.exit(bad?1:0);
