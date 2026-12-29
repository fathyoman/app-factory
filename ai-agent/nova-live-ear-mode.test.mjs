import test from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';

const page=fs.readFileSync(new URL('./index.html',import.meta.url),'utf8');
function block(start,end){const a=page.indexOf(start);assert.notEqual(a,-1,'missing '+start);const b=page.indexOf(end,a);assert.notEqual(b,-1,'missing '+end);return page.slice(a,b);}

test('Dedicated Live control is in the composer and legacy mic remains present',()=>{
 const row=block('<div id="inputRow">','</div></div>\n<div id="nvNav">');
 assert.match(row,/id="novaLiveBtn"[^>]*onclick="novaLiveToggle\(\)"/);
 assert.match(row,/id="micBtn" onclick="toggleMic\(\)"/);
 assert.match(page,/window\.novaLiveToggle=function\(\)/);
});

test('Gemini Live requests transcription input and never requests audio, voice or tools',()=>{
 const open=block('async function glOpen(){','\nvar GL_SYS=');
 assert.match(open,/inputAudioTranscription:\{\}/);
 assert.match(open,/responseModalities:\['TEXT'\]/);
 assert.doesNotMatch(open,/responseModalities:\['AUDIO'\]/);
 assert.doesNotMatch(open,/speechConfig/);
 assert.doesNotMatch(open,/outputAudioTranscription/);
 assert.doesNotMatch(open,/tools:/);
 assert.doesNotMatch(open,/glDecls\(/);
});

test('Gemini generated content and tool calls are ignored; only input transcription reaches Nova',()=>{
 const h=block('function glHandle(t){','\nfunction novaLiveLocal(reason){');
 assert.match(h,/sc\.inputTranscription&&sc\.inputTranscription\.text/);
 assert.match(h,/liveSend\(heard\)/);
 assert.match(h,/if\(j\.toolCall\|\|j\.toolCallCancellation\)\{return;\}/);
 assert.doesNotMatch(h,/glTool\(/);
 assert.doesNotMatch(h,/outputTranscription/);
 assert.doesNotMatch(h,/modelTurn/);
 assert.doesNotMatch(h,/glSaveTurn\(/);
});

test('Gemini transcript barge-in stops Nova speech and keeps partial transcript visible',()=>{
 const h=block('function glHandle(t){','\nfunction novaLiveLocal(reason){');
 assert.match(h,/if\(liveState==='speaking'\)\{try\{stopSpeech\(\);\}/);
 assert.match(h,/setCaption\(GL\.inT\)/);
});

test('offline, missing key, websocket failure and 429 fall back to local ASR',()=>{
 const h=block('function glHandle(t){','\nfunction novaLiveLocal(reason){');
 assert.match(h,/code===429/);
 assert.match(h,/RESOURCE_EXHAUSTED/);
 const local=block('function novaLiveLocal(reason){','\nfunction glFail(msg){');
 assert.match(local,/__nvLiveLocalOnly=true/);
 assert.match(local,/nvAsrSt\(\)/);
 assert.match(local,/liveListen\(\)/);
 const fail=block('function glFail(msg){','\nfunction endLiveUI(){');
 assert.match(fail,/novaLiveLocal\(/);
 assert.match(page,/if\(!ok&&!GL\.fellBack\)\{novaLiveLocal\(/);
 assert.match(page,/if\(!key\)/);
});

test('local mode is locked to on-device ASR and provides a way to finish each utterance',()=>{
 assert.match(page,/window\.__nvLiveLocalOnly\?\(ready\?'device':'none'\)/);
 assert.match(page,/Mic\.close\('local-utterance'\)/);
 assert.match(page,/اضغط الدائرة لإنهاء الجملة/);
 assert.match(page,/NovaVoice\.asrCancel\(\)/);
});

test('Nova normal send and speakReply remain the owner of response, tools and voice',()=>{
 const send=block('async function liveSend(text){','\nfunction liveMute(){');
 assert.match(send,/await send\(\)/);
 const speak=block('function speakReply(text){','\nfunction addActs');
 assert.match(speak,/NativeArz\.speak/);
 assert.match(speak,/liveOn\)\{setLiveState\('speaking'\)/);
});
