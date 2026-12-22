// Each test runs in its own process so no test can contaminate another.
import { execFileSync } from 'node:child_process';
const VOICE_LAYER = new URL('./voice-layer.js', import.meta.url).href;
const tests = {
  t1_stream_ends_early: `
    let r=null; V.say({text:'x',chunks:['a','b'],synth:async()=>pcm(1000)}).then(x=>r=x);
    await sleep(150); if(r) return fail('finished before audio started');
    now=1.0; await sleep(150); if(r) return fail('finished at 1.0s, audio runs to 2.06s');
    now=2.35; await sleep(200); if(!r) return fail('never finished'); if(r.reason!=='clock') return fail('reason '+r.reason);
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
    pass('a late part from an old utterance is dropped');`,
  t7_hold_keeps_the_engine_utterance_open: `
    let r=null; V.hold('engine');
    await sleep(150);
    if(!V.isSpeaking()) return fail('the layer said it was not speaking while the phone voice was');
    now=5; await sleep(150);
    if(!V.isSpeaking()) return fail('the audio clock settled an utterance the engine still owns');
    const rel=V.release('engine'); await sleep(120);
    if(!rel) return fail('release reported nothing to release');
    if(V.isSpeaking()) return fail('still speaking after the engine said it finished');
    pass('a phone-voice utterance stays open until the engine reports it finished');`,
  t8_release_without_a_hold_is_a_no_op: `
    const a=V.release('engine'); const b=V.release('engine');
    if(a||b) return fail('release without a hold claimed to release something');
    pass('release with nothing held changes nothing');`,
  t10_finish_waits_for_the_output_latency: `
    lat=0.12;
    V.begin('x'); V.schedule(pcm(1000),24000,true);
    let r=null; V.end().then(x=>{r=x;});
    now=1.09; await sleep(200);
    if(r) return fail('finished at the scheduled end, before the device had played it');
    now=1.40; await sleep(200);
    if(!r) return fail('never finished after the output latency and the 150ms floor had passed');
    if(r!=='clock') return fail('reason '+r);
    pass('the finish waits for the output latency, so the last word is heard');`,
  t11_a_momentary_suspension_is_not_the_end: `
    lat=0;
    V.begin('x'); V.schedule(pcm(3000),24000,true);
    let r=null; V.end().then(x=>{r=x;});
    now=0.5; state='suspended'; await sleep(300);
    if(r) return fail('a suspended context was reported as the end of the utterance');
    state='running'; now=3.45; await sleep(400);
    if(!r||r!=='clock') return fail('did not finish after the context came back: '+(r||'none'));
    pass('a momentary suspension is survived, not treated as the end');`,
  t9_last_part_carries_its_tail: `
    V.begin('x');
    V.schedule(pcm(500),24000,false);
    const mid=__bufs[__bufs.length-1];
    V.schedule(pcm(500),24000,true);
    const last=__bufs[__bufs.length-1];
    /* الذيل بقى ١٢٠ مللي مش ٣٠: الموبايل بيمسك آخر الكلام في السماعة بعد ما ساعة الصوت تقول خلص. */
    const wantMid=12000/24000, wantLast=(12000+Math.round(0.120*24000))/24000;
    if(Math.abs(mid.duration-wantMid)>1e-6) return fail('a middle part was scheduled '+mid.duration.toFixed(3)+'s, expected '+wantMid.toFixed(3)+'s');
    if(Math.abs(last.duration-wantLast)>1e-6) return fail('the last part was scheduled '+last.duration.toFixed(3)+'s, expected '+wantLast.toFixed(3)+'s (its 30ms tail is missing)');
    pass('the last part is scheduled whole, with its tail: '+last.duration.toFixed(3)+'s');`
};
let bad=0;
for (const [name, body] of Object.entries(tests)) {
  const src = `
let now=0, lat=0, state='running';
globalThis.__bufs=[];
class FakeCtx{constructor(){this.destination={};}get state(){return state;}get outputLatency(){return lat;}get currentTime(){return now;}resume(){return Promise.resolve();}createGain(){return{gain:{value:1},connect(){},ctx:this};}createBuffer(c,l,sr){const d=new Float32Array(l);const b={duration:l/sr,getChannelData:()=>d};globalThis.__bufs.push(b);return b;}createBufferSource(){return{buffer:null,onended:null,connect(){},start(){},stop(){}};}}
globalThis.window=globalThis; globalThis.AudioContext=FakeCtx;
await import(${JSON.stringify(VOICE_LAYER)});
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
