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

test('Gemini Live asks for input transcription, AUDIO first with a TEXT fallback, never voice or tools',()=>{
 const open=block('async function glOpen(){','\nvar GL_SYS=');
 assert.match(open,/inputAudioTranscription:\{\}/);
 /* الموديلات الحديثة (native audio) بترفض TEXT، فالطلب الأول AUDIO — ونوفا بتتجاهل صوت الموديل. */
 assert.match(open,/responseModalities:\[GL\.mods\|\|'AUDIO'\]/,'الطلب الأول مش AUDIO');
 assert.match(open,/GL\.mods='TEXT'/,'مفيش رجوع تلقائي لـTEXT لو السيرفر رفض التركيبة');
 assert.doesNotMatch(open,/maxOutputTokens/,'maxOutputTokens مش مضبوط على وضع الصوت');
 assert.doesNotMatch(open,/speechConfig/);
 assert.doesNotMatch(open,/outputAudioTranscription/);
 assert.doesNotMatch(open,/tools:/);
 assert.doesNotMatch(open,/glDecls\(/);
});

test('Gemini generated content and tool calls are ignored; only input transcription reaches Nova',()=>{
 const h=block('function glHandle(t){','\nfunction novaLiveLocal(reason){');
 assert.match(h,/sc\.inputTranscription&&sc\.inputTranscription\.text/);
 /* الدور بقى بيتسلّم من glQueueInputTurn بعد نافذة استنى فيها التفريغ النهائي،
    مش نداء مباشر لـliveSend من glHandle. */
 const q=block('function glQueueInputTurn(delay){','function glHandle(t){');
 assert.match(h,/glQueueInputTurn\(650\)/,'turnComplete مش بيجدول تسليم الدور');
 assert.match(h,/glQueueInputTurn\(350\)/,'الجزء المتأخر مش بيجدول نافذة تانية');
 assert.match(q,/if\(heard\).*liveSend\(heard\)/s,'التسليم النهائي مش بينادي liveSend');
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
 const speak=block('function speakReply(text){','\nfunction arzSt(');
 assert.match(speak,/NativeArz\.speak/);
 assert.match(speak,/liveOn\)\{setLiveState\('speaking'\)/);
});


test('local Live receives an utterance and closes it through on-device ASR',()=>{
 const local=block('function novaLiveLocal(reason){','\nfunction glFail(msg){');
 const listen=block('function liveListen(){','async function liveSend(text){');
 assert.match(local,/__nvLiveLocalOnly=true/);
 assert.match(local,/nvAsrSt\(\)/);
 assert.match(listen,/mqStart\(\)/);
 assert.match(page,/Mic\.close\('local-utterance'\)/);
 assert.match(page,/setLiveState\('thinking'\)/);
});

test('Nova speech can be interrupted while Live remains active',()=>{
 const barge=block('function nvBargeWindowStart(){','function nvBargeSpeaking(){');
 assert.match(barge,/__nvBargeWin=true/);
 assert.match(page,/if\(liveState==='speaking'\)\{try\{stopSpeech\(\);\}/);
 assert.match(page,/setLiveState\('listening'\)/);
});

test('stopping and restarting Live releases every microphone owner',()=>{
 const close=block('function glClose(){','async function glOpen(){');
 const end=block('window.endLive=endLive=function(){','window.liveMute=liveMute=function(){');
 assert.match(close,/GL\.stream\.getTracks\(\)\.forEach\(function\(t\)\{t\.stop\(\);\}\)/);
 assert.match(end,/Mic\.abort\('live-stop'\)/);
 assert.match(end,/glClose\(\)/);
 assert.match(page,/window\.novaLiveToggle=function\(\)/);
});

test('Gemini-to-local fallback preserves one completed request without duplicate sends',()=>{
 const send=block('async function liveSend(text){','function liveMute(){');
 const handle=block('function glHandle(t){','\nfunction novaLiveLocal(reason){');
 assert.match(send,/__nvLiveQueue/);
 assert.match(send,/__nvLiveLastText/);
 assert.match(send,/await send\(\)/);
 assert.match(handle,/GL\.turnDone/);
 assert.match(page,/GL\.inT='';GL\.outT='';/);
 assert.match(page,/novaLiveLocal\(GLS\.err/);
});


test('Live button exposes the five Arabic states and Ready persists until mic frames arrive',()=>{
 assert.match(page,/LIVE_BTN_TXT=\{ready:'جاهز',listening:'بيسمع',thinking:'بيفكر',speaking:'بيتكلم',muted:'وقف'\}/);
 assert.match(page,/setLiveState\('ready'\);glBadge/);
 assert.doesNotMatch(page,/setTimeout\(glListenState,180\)/);
 assert.match(page,/if\(liveState==='ready'\)\{setLiveState\('listening'\);\}/);
});

test('Gemini Live waits for trailing transcription chunks before finalizing each turn',()=>{
 const h=block('function glOnMsg(ev){','function novaLiveLocal(reason){');
 assert.match(h,/function glQueueInputTurn\(delay\)/);
 assert.match(h,/GL\.turnPending=true/);
 assert.match(h,/glQueueInputTurn\(350\)/);
 assert.match(h,/glQueueInputTurn\(650\)/);
 assert.match(h,/if\(heard\).*liveSend\(heard\)/s);
 assert.doesNotMatch(h,/if\(sc\.turnComplete\)\{\s*var heard=String\(GL\.inT/);
});

test('Gemini Live clears pending turn timers and partial text on close and fresh open',()=>{
 const close=block('function glClose(){','async function glOpen(){');
 const open=block('async function glOpen(){','\nvar GL_SYS=');
 assert.match(close,/clearTimeout\(GL\.turnTimer\)/);
 assert.match(close,/GL\.turnPending=false;GL\.inT=''/);
 assert.match(open,/GL\.turnPending=false;GL\.fellBack=false;GL\.inT=''/);
});
