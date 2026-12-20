/* تست مسار صوت جوجل: MediaPlayer، سلسلة المقاطع، والاحتياطي.
 * التشغيل:  node ai-agent/speech-fix.test.mjs
 *
 * اللي بيتأكد منه فعليًا: الشكل اللي الكود مكتوب بيه — إن مفيش prepare() على خيط الواجهة، وإن
 * المستمعين بيتحطوا قبل التحضير، وإن مفيش غير مكان واحد بيفرج عن المشغل، وإن مفيش ملفات مؤقتة،
 * وإن نص الرد مش بيتقال تاني لما مقطع يفشل في النص، وإن كل طلب بيخلص مرة واحدة.
 * اللي مابيتأكدش منه: إن «الوش» اختفى. ده محتاج تليفون فتحي. المشغل نفسه مبيتشتغلش هنا خالص.
 *
 * الشكل المنطقي (مين بيملك السماعة، مين المقطع اللي بعده، إمتى الطلب بيخلص) بيتجرب فعليًا على
 * الجافا في app/src/test/.../SpeechChainScenarios.java.
 */
import { readFileSync } from 'node:fs';
import { fileURLToPath } from 'node:url';
import { dirname, join } from 'node:path';

const here = dirname(fileURLToPath(import.meta.url));
const repo = join(here, '..');
const MA = readFileSync(join(repo, 'app/src/main/java/com/builder/htmlapp/MainActivity.java'), 'utf8');
const NS = readFileSync(join(repo, 'app/src/main/java/com/builder/htmlapp/speech/NovaSpeech.java'), 'utf8');
const SC = readFileSync(join(repo, 'app/src/main/java/com/builder/htmlapp/speech/SpeechChain.java'), 'utf8');
const SCEN = readFileSync(join(repo, 'app/src/test/java/com/builder/htmlapp/speech/SpeechChainScenarios.java'), 'utf8');

let failed = 0;
const ok = m => console.log('PASS: ' + m);
const bad = m => { failed++; console.log('FAIL: ' + m); };
const eq = (a, b, m) => (a === b ? ok(m) : bad(m + ' (expected ' + JSON.stringify(b) + ', got ' + JSON.stringify(a) + ')'));
const has = (src, s, m) => eq(src.indexOf(s) >= 0, true, m);
const lacks = (src, s, m) => eq(src.indexOf(s) < 0, true, m);

/* ---------- 1) the page bridge now has one speech owner ---------- */
{
  has(MA, 'speech().speakSystem(text)', 'the plain speak() call goes to the speech owner');
  has(MA, 'speech().speakGoogle(text)', 'speakNatural() goes to the speech owner');
  has(MA, 'private synchronized com.builder.htmlapp.speech.NovaSpeech speech()', 'there is exactly one owner, made once');
  has(MA, 'try { speech().cancelAll(); } catch (Throwable e) {}', 'a new speaker generation cancels the old one');
  has(MA, 'try { if (speech != null) { speech.shutdown(); } }', 'onDestroy shuts the owner down');
  lacks(MA, 'speakNaturalChain(', 'the old blocking chain is gone from the activity');
  lacks(MA, 'speakChunkOnline(', 'the old downloader is gone from the activity');
  lacks(MA, 'ensureSysTts(', 'the old engine init is gone from the activity');
  lacks(MA, 'sysTtsPending', 'the single-slot pending request is gone');
  lacks(MA, 'translate_tts', 'the Google TTS URL lives in one place now');
  lacks(MA, 'createTempFile("nova", ".mp3"', 'no MP3 temp file is written any more');
}

/* ---------- 2) MediaPlayer: async, prepared off the UI thread, listeners first ---------- */
{
  has(NS, 'p.prepareAsync()', 'preparation is asynchronous');
  eq(/\.prepare\(\)/.test(NS), false, 'prepare() is never called (it blocks the thread it runs on)');
  const prep = NS.indexOf('p.setOnPreparedListener');
  const err = NS.indexOf('p.setOnErrorListener');
  const done = NS.indexOf('p.setOnCompletionListener');
  const start = NS.indexOf('p.prepareAsync()');
  eq(prep > 0 && prep < start, true, 'the prepared listener is set before preparation');
  eq(err > 0 && err < start, true, 'the error listener is set before preparation');
  eq(done > 0 && done < start, true, 'the completion listener is set before preparation');
  has(NS, 'setAudioAttributes', 'the player is given attributes');
  has(NS, 'AudioAttributes.USAGE_MEDIA', 'usage is media');
  has(NS, 'AudioAttributes.CONTENT_TYPE_SPEECH', 'content type is speech');
  eq(/Thread\.sleep|\.join\(|\.wait\(/.test(NS), false, 'no sleep, join or wait anywhere in the new speech path');
  eq(/Thread\.sleep|\.join\(|\.wait\(/.test(SC), false, 'no sleep, join or wait in the chain either');
}

/* ---------- 3) one release path, idempotent, never releases a newer player ---------- */
{
  eq(NS.split('private void releasePlayer(').length - 1, 1, 'there is one releasePlayer');
  eq(NS.split('.release()').length - 1, 1, 'release() is called in exactly one place');
  const rel = NS.slice(NS.indexOf('private void releasePlayer('));
  const body = rel.slice(0, rel.indexOf('\n    }'));
  has(body, 'released.containsKey(p)', 'releasing twice is refused');
  has(body, 'if (p == player)', 'the active slot is only cleared by the player that holds it');
  has(body, 'player = null', 'no player stays active after it is released');
  has(NS, 'releasePlayer(mp, "completed")', 'completion releases the player');
  has(NS, 'releasePlayer(mp, "error")', 'an error releases the player');
  has(NS, 'releasePlayer(armed, "timeout")', 'a timeout releases the player it was armed for');
  has(NS, 'releasePlayer(player, "stop")', 'a cancel releases the player');
  has(NS, 'releasePlayer(player, "finished")', 'the end of a request releases the player');
  has(NS, 'if (mp != player || chain.isFinished(requestId))', 'a late prepare cannot start a player that is no longer the active one');
  has(NS, 'if (playerRequest == requestId) { releasePlayer(player, "stop"); }', 'a late stop cannot release a newer request\'s player');
  has(NS, 'if (playerRequest == requestId) { releasePlayer(player, "finished"); }', 'a late finish cannot release a newer request\'s player');
  has(NS, 'if (armed == null || armed != player)', 'a late watchdog fire cannot touch a newer player');
}

/* ---------- 4) the chunk chain: order, one owner, no repeat ---------- */
{
  has(SC, 'public synchronized int start(', 'the chain is the only place a request starts');
  has(SC, 'host.chainStop(active);', 'a replaced request is stopped');
  has(SC, 'finish(active, false, "replaced")', 'a replaced request is closed exactly once');
  has(SC, 'if (finishedIds.contains(requestId))', 'a finished request cannot act again');
  has(SC, 'private void failChunk(int requestId, int chunkIndex, String why)', 'one failure path');
  has(SC, 'for (int i = chunkIndex; i < chunks.size(); i++)', 'a mid-reply failure speaks from that chunk to the end only');
  lacks(SC, 'speakInternal(text)', 'the chain never re-reads the whole reply');
  has(SC, 'if (playing) { host.chainLog("stale_chunk_busy"', 'two chunks can never play at once');
  /* The chain now plays the chunk equal to next and holds the one after the playing chunk; anything
     else is logged and refused. The behaviour itself is proven in SpeechChainScenarios. */
  has(SC, 'host.chainLog("stale_chunk_index"', 'a chunk out of order is refused');
}

/* ---------- 5) the chunk path: no public endpoint, a refusal the chain can act on ---------- */
{
  /* The download used to fetch the chunk from a public translation endpoint. It is gone: the chain is
     told the chunk cannot come and speaks the rest with the phone's engine. The old assertions here
     pinned that fetch (streams closed, HTTP status, MP3 sniffing); they are replaced by the property
     that matters now: nothing leaves the phone to become audio. */
  lacks(NS, 'openConnection', 'the chunk path opens no connection');
  lacks(NS, 'translate_tts', 'and names no public speech endpoint');
  has(NS, 'chain.chunkFailed(requestId, chunkIndex, "no public voice endpoint")', 'it refuses through the chain, which falls back to the phone engine');
  has(NS, '"chunk_download_refused"', 'the refusal is logged');
  has(NS, 'new BytesSource(audio)', 'the audio reaches the player from memory, not from a file');
  has(NS, 'extends MediaDataSource', 'no temp file, so nothing can be left behind');
}

/* ---------- 6) timeout, focus, logging ---------- */
{
  has(NS, 'ui.postDelayed(watchdog, CHUNK_TIMEOUT_MS)', 'each chunk has a watchdog');
  has(NS, 'ui.removeCallbacks(watchdog)', 'the watchdog is cleared when the chunk ends');
  has(NS, 'requestAudioFocus', 'a reply asks for audio focus');
  has(NS, 'abandonAudioFocusRequest', 'and gives it back');
  has(NS, 'sink.duckMusic(true)', 'the app music is ducked while a reply speaks');
  has(NS, 'sink.duckMusic(false)', 'and restored afterwards');
  has(NS, 'public static final String TAG = "NovaSpeech"', 'the log tag is fixed');
  for (const e of ['request_started', 'chunk_download_refused', 'player_created',
    'player_prepared', 'player_started', 'player_completed', 'player_error', 'player_released',
    'request_cancelled', 'fallback_started', 'request_finished']) {
    has(NS, '"' + e + '"', 'it logs ' + e);
  }
  eq(/log\([^)]*\+\s*text\s*\+/.test(NS), false, 'the spoken text is never logged');
  eq(/log\([^)]*\+\s*ch\s*\+/.test(NS), false, 'a chunk is never logged as text');
}

/* ---------- 7) the phone engine as a fallback: init, queue, one end ---------- */
{
  has(NS, 'if (ttsIniting) { return; }', 'the engine is not used before it is ready');
  has(NS, 'private final LinkedList<SysReq> ttsQueue', 'requests that arrive during init wait in a queue, not a single slot');
  has(NS, 'private void drainTtsQueue()', 'and all of them are served');
  has(NS, 'private static String utteranceId(int requestId) { return "nova-" + requestId; }', 'every request has its own utterance id');
  has(NS, 'if (requestId != sysRequest) { log("tts_stale"', 'a stale onDone cannot end a newer request');
  has(NS, 'public void onStop(String id, boolean interrupted)', 'onStop is handled');
  has(NS, 'public void onError(String id)', 'onError is handled');
  has(NS, 'if (sysFinished.contains(requestId))', 'a request finishes once');
  has(NS, 'tts.shutdown()', 'the engine is shut down with the activity');
}

/* ---------- 8) __onSpeakDone is posted from one place ---------- */
{
  eq(NS.split('sink.postJs("window.__onSpeakDone').length - 1, 2, 'the page is told the reply ended from exactly two places: the player chain and the engine');
  eq(NS.split('sink.postJs(').length - 1, 3, 'all page calls go through the one sink (plus the start hook)');
}

/* ---------- 9) the scenarios that run for real ---------- */
{
  for (const s of ['oneChunk', 'fiveChunks', 'twelveChunks', 'cancelWhilePlaying', 'newRequestDuringOld',
    'downloadFailureMidway', 'playbackErrorMidway', 'timeoutMidway', 'staleCallbacksIgnored',
    'staleChunkIndexIgnored', 'emptyText', 'fallbackFails', 'stopOncePerRequest']) {
    has(SCEN, 'static void ' + s + '()', 'the chain has a scenario for ' + s);
  }
  has(SCEN, 'if (n != null) { failed++;', 'the fake adapter fails the run if a request finishes twice');
  has(SCEN, 'if (inPlay) { failed++;', 'the fake adapter fails the run if two chunks play at once');
}

/* ---------- 10) the old defects are gone, in the places they lived ---------- */
{
  const googlePath = MA.slice(MA.indexOf('speakNatural('), MA.indexOf('speakNatural(') + 400);
  eq(googlePath.indexOf('new Thread'), -1, 'speakNatural no longer blocks a thread on playback');
  has(MA, 'private void speakInternal(final String text) {', 'the remaining engines still have one fallback');
  eq(MA.split('private void speakInternal(').length - 1, 1, 'the fallback is defined once');
}

console.log(failed ? ('\n' + failed + ' FAILED') : '\nALL PASS');
process.exit(failed ? 1 : 0);
