package com.builder.htmlapp.speech;

import android.content.Context;
import android.content.SharedPreferences;
import android.media.AudioAttributes;
import android.media.AudioManager;
import android.media.MediaDataSource;
import android.media.MediaPlayer;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.speech.tts.TextToSpeech;
import android.speech.tts.UtteranceProgressListener;
import android.util.Log;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.LinkedList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * The one place the app speaks. The chunked voice plays through the phone's engine; there is no
 * MediaPlayer, and the phone's own engine is the fallback.
 *
 * Every rule that matters is in {@link SpeechChain}: who owns the speaker, which chunk is next,
 * and that a request ends exactly once. This class does the parts that need Android: downloading,
 * one MediaPlayer per chunk with prepareAsync, and the audio focus a spoken reply needs.
 *
 * There are no temp files any more. The MP3 lives in memory and reaches MediaPlayer through a
 * MediaDataSource, so there is nothing left behind on cancel, on error or on completion.
 *
 * Every log line goes through {@link #log} under the fixed tag NovaSpeech. The text being spoken is
 * never logged, only its length.
 */
public final class NovaSpeech implements SpeechChain.Host {

    public static final String TAG = "NovaSpeech";

    /** How long one chunk may take from download start to playback end before the chain gives up. */
    private static final int CHUNK_TIMEOUT_MS = 30000;

    /** How often a prepared chunk looks at the media mute again, and how long it waits for it. */
    private static final long MUTE_POLL_MS = 150L;
    private static final long MUTE_WAIT_MAX_MS = 2000L;
    /** Chunk size that keeps a reply flowing between the engine and the player. */
    private static final int CHUNK_CHARS = 180;

    /** What the speech layer needs from the activity. */
    public interface Sink {
        /** Runs js on the page, on the UI thread. */
        void postJs(String js);
        /** Duck the app's own music player while a reply speaks. */
        void duckMusic(boolean on);
        void toast(String msg);
        /** Playback really finished: the owner may safely release the microphone. */
        default void onSpeakDone() { }
    }

    private final Context ctx;
    private final Sink sink;
    private final SpeechChain chain;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final ExecutorService io = Executors.newSingleThreadExecutor();

    /* ---- the player: one at a time, created and released on the UI thread only ---- */
    private MediaPlayer player;
    private int playerRequest = 0;
    private int playerChunk = -1;
    private long playerPreparedAt = 0;
    private final IdentityHashMap<MediaPlayer, Boolean> released = new IdentityHashMap<MediaPlayer, Boolean>();
    /** The player the watchdog was armed for, so a late fire can never hit a newer one. */
    private MediaPlayer watchdogFor = null;
    private final Runnable watchdog = new Runnable() {
        public void run() {
            final MediaPlayer armed = watchdogFor;
            if (armed == null || armed != player) {
                log("player_timeout_stale", playerRequest, playerChunk, "armed=" + (armed == null ? "none" : "other"));
                return;
            }
            final int req = playerRequest;
            final int idx = playerChunk;
            log("player_timeout", req, idx, "ms=" + CHUNK_TIMEOUT_MS);
            releasePlayer(armed, "timeout");
            chain.chunkTimeout(req, idx);
        }
    };

    /* ---- audio focus: only because the in-app music player really does play over a reply ---- */
    private boolean focusHeld = false;
    private Object focusRequest = null;

    /* ---- the phone's own engine: the fallback, and the plain speak() path ---- */
    /* Read from the voice-list worker as well as the UI thread: the lists are built off the UI
       thread now, so these two are published to it rather than kept to one thread. */
    private volatile TextToSpeech tts;
    private volatile boolean ttsReady = false;
    private boolean ttsIniting = false;

    /* The lists the settings screen reads. See VoiceListCache: the caller never waits, and the read
       runs on its own thread. Before this, one Settings open waited up to twelve seconds. */
    private final VoiceListCache arabicVoicesCache = new VoiceListCache(
        () -> readArabicVoices(),
        r -> { Thread t = new Thread(r, "nova-voice-list"); t.setDaemon(true); t.start(); return kotlin.Unit.INSTANCE; },
        "[]",
        () -> System.nanoTime() / 1_000_000L);
    private final VoiceListCache enginesCache = new VoiceListCache(
        () -> readEngines(),
        r -> { Thread t = new Thread(r, "nova-engine-list"); t.setDaemon(true); t.start(); return kotlin.Unit.INSTANCE; },
        "[]",
        () -> System.nanoTime() / 1_000_000L);
    private final LinkedList<SysReq> ttsQueue = new LinkedList<SysReq>();
    private volatile String ttsState = "none";
    private volatile String ttsErr = "";
    private volatile int ttsSpoken = 0;
    /* What the last request actually did, for the voice-paths probe on the diagnosis screen. The
       numbers are the app's own: wall time while the engine said it was speaking, and how long the
       tail kept playing after the engine said it was done. No audio clock exists for the phone
       engine, so this is not the length of a file and the probe says so. */
    private volatile String lastKind = "";
    private volatile int lastChars = 0;
    private volatile long lastStartMs = 0;
    private volatile long lastSpokenMs = -1;
    private volatile long lastTailMs = -1;
    private volatile String lastWhy = "";
    private int sysRequest = 0;
    private final java.util.HashSet<Integer> sysFinished = new java.util.HashSet<Integer>();

    private static final class SysReq {
        final int request;
        final String text;
        final boolean fallback;
        SysReq(int request, String text, boolean fallback) {
            this.request = request; this.text = text; this.fallback = fallback;
        }
    }

    /** The engine he picked, or "" for the phone's default. Kept in the app's own preferences. */
    private static final String PREF = "nova_tts";
    private static final String PREF_ENGINE = "engine";

    /** True once the chosen engine was dropped for this start, so the fallback cannot loop. */
    private boolean engineFellBack;

    private String enginePref() {
        try {
            return ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE).getString(PREF_ENGINE, "");
        } catch (Throwable t) { return ""; }
    }

    public NovaSpeech(Context ctx, Sink sink) {
        this.ctx = ctx.getApplicationContext();
        this.sink = sink;
        this.chain = new SpeechChain(this);
    }

    /**
     * Every engine installed on this phone, as JSON, so the screen can offer the choice.
     *
     * Never waits: this is called from the WebView bridge, and a bridge call that waits is a frozen
     * screen (23 December, Settings hung until the app was force-closed). The list is read on a
     * worker thread and cached; the caller gets "[]" until the first read lands.
     */
    public String enginesJson() {
        return enginesCache.get();
    }

    /** The engines read itself. Runs on the voice-list worker, never on the caller's thread. */
    private String readEngines() {
        TextToSpeech e = readyEngine();
        if (e == null) { try { ensureTts(); } catch (Throwable ignored) { } return null; }
        String pref = enginePref();
        String def = "";
        try { def = e.getDefaultEngine(); } catch (Throwable ignored) { }
        StringBuilder b = new StringBuilder("[");
        boolean first = true;
        for (android.speech.tts.TextToSpeech.EngineInfo info : e.getEngines()) {
            if (!first) { b.append(","); }
            b.append("{\"name\":\"").append(info.name.replace("\"", "")).append("\",")
             .append("\"label\":\"").append(String.valueOf(info.label).replace("\"", "").replace("\n", " ")).append("\",")
             .append("\"def\":").append(info.name.equals(def)).append(",")
             .append("\"on\":").append(info.name.equals(pref)).append("}");
            first = false;
        }
        b.append("]");
        return b.toString();
    }

    /** Choose an engine by name, or "" to go back to the phone's default. Re-creates the engine. */
    public void setEngine(final String name) {
        ui.post(new Runnable() {
            public void run() {
                try {
                    ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit()
                        .putString(PREF_ENGINE, name == null ? "" : name).apply();
                    engineFellBack = false;
                    if (tts != null) { try { tts.shutdown(); } catch (Throwable ignored) {} }
                    tts = null;
                    ttsReady = false;
                    /* The old list said which engine was on; that answer just changed. */
                    try { arabicVoicesCache.clear(); enginesCache.clear(); } catch (Throwable ignored) { }
                    ttsState = "init";
                    log("tts_engine_chosen", -1, -1, "engine=" + (name == null || name.isEmpty() ? "default" : name));
                    ensureTts();
                } catch (Throwable t) {
                    ttsErr = String.valueOf(t);
                }
            }
        });
    }

    /* ===================== the two public ways to speak ===================== */

    /** The phone voice, chunked through the chain; a chunk that cannot be fetched falls back to
     *  the engine itself, never to a public endpoint. */
    public void speakGoogle(String text) {
        List<String> parts = chunkText(text, CHUNK_CHARS);
        noteStart("chain", text);
        int id = chain.start(text, parts);
        log("request_started", id, -1, "engine=google chunks=" + parts.size());
    }

    /** The phone's own engine, whole. */
    public void speakSystem(final String text) {
        noteStart("engine", text);
        chain.cancelAll();
        ui.post(new Runnable() {
            public void run() {
                sysFinished.clear();
                int id = ++sysRequest;
                ttsQueue.add(new SysReq(id, text, false));
                ensureTts();
            }
        });
    }

    public void cancelAll() {
        chain.cancelAll();
        ui.post(new Runnable() {
            public void run() {
                sysRequest++;
                try { if (tts != null && ttsReady) { tts.stop(); } } catch (Throwable ignored) {}
            }
        });
    }

    public void shutdown() {
        cancelAll();
        ui.post(new Runnable() {
            public void run() {
                releasePlayer(player, "shutdown");
                try { if (tts != null) { tts.shutdown(); } } catch (Throwable ignored) {}
                tts = null;
                ttsReady = false;
                dropFocus("shutdown");
            }
        });
        try { io.shutdownNow(); } catch (Throwable ignored) {}
    }

    public void probe() { ensureTts(); }

    /** The Arabic voices this phone can actually speak offline, as a JSON array. */
    /**
     * The Arabic voices this phone can speak offline, as JSON.
     *
     * Same rule as {@link #enginesJson()}: the caller never waits. Four of these in one Settings
     * open, each waiting three seconds on a latch while the engine was queried on the UI thread,
     * is what froze the screen on 23 December.
     */
    public String arabicVoicesJson() {
        return arabicVoicesCache.get();
    }

    /** The voices read itself. Runs on the voice-list worker, never on the caller's thread. */
    private String readArabicVoices() {
        TextToSpeech e = readyEngine();
        if (e == null) { try { ensureTts(); } catch (Throwable ignored) { } return null; }
        java.util.Set<android.speech.tts.Voice> vs = e.getVoices();
        if (vs == null) { return null; }
        StringBuilder b = new StringBuilder("[");
        boolean first = true;
        for (android.speech.tts.Voice v : vs) {
            if (v.getLocale() != null && v.getLocale().getLanguage() != null
                && v.getLocale().getLanguage().startsWith("ar") && !v.isNetworkConnectionRequired()) {
                if (!first) { b.append(","); }
                b.append("\"").append(v.getName().replace("\"", "")).append("\"");
                first = false;
            }
        }
        b.append("]");
        return b.toString();
    }

    /**
     * The engine when it is ready, or null when it is not there yet — never a wait.
     *
     * A read that is not ready starts the engine and comes back empty; the init callback below
     * refreshes the list the moment the engine reports ready. The speech path has no sleep, join or
     * wait in it (a test holds that), and this is why it does not need one.
     */
    private TextToSpeech readyEngine() {
        TextToSpeech e = tts;
        return (ttsReady && e != null) ? e : null;
    }

    public String state() { return ttsState; }
    public String error() { return ttsErr; }
    public int spokenCount() { return ttsSpoken; }

    /** The last request's own numbers, as JSON, for the voice-paths probe. */
    public String lastReportJson() {
        return "{\"kind\":\"" + lastKind + "\",\"chars\":" + lastChars
            + ",\"spokenMs\":" + lastSpokenMs + ",\"tailMs\":" + lastTailMs
            + ",\"why\":\"" + lastWhy.replace("\"", "") + "\"}";
    }

    private void noteStart(String kind, String text) {
        lastKind = kind;
        lastChars = text == null ? 0 : text.length();
        lastStartMs = System.currentTimeMillis();
        lastSpokenMs = -1;
        lastTailMs = -1;
        lastWhy = "";
    }

    private void noteEnd(String why) {
        if (lastStartMs > 0) { lastSpokenMs = System.currentTimeMillis() - lastStartMs; }
        lastWhy = why == null ? "" : why;
    }

    /** The engine that will actually speak: the one he picked, or the phone's default. */
    public String engineName() {
        String pref = enginePref();
        if (!pref.isEmpty()) { return pref; }
        try {
            TextToSpeech t = tts;
            if (t != null) { return String.valueOf(t.getDefaultEngine()); }
        } catch (Throwable ignored) {}
        return "";
    }

    /** How many engines this phone reports, or -1 before the engine exists. */
    public int engineCount() {
        try {
            TextToSpeech t = tts;
            if (t != null) { return t.getEngines().size(); }
        } catch (Throwable ignored) {}
        return -1;
    }

    private static final String PREF_RATE = "rate";
    private static final float RATE_MIN = 0.5f;
    private static final float RATE_MAX = 2f;

    /** The speaking speed he chose, 1.0 when he never touched it. Clamped to what engines accept. */
    public float speechRate() {
        try {
            float r = ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE).getFloat(PREF_RATE, 1f);
            if (r < RATE_MIN) { return RATE_MIN; }
            if (r > RATE_MAX) { return RATE_MAX; }
            return r;
        } catch (Throwable t) { return 1f; }
    }

    /** Set the speaking speed, 0.5 (slow) to 2.0 (fast). Applied before the next utterance. */
    public void setRate(final float rate) {
        final float r = rate < RATE_MIN ? RATE_MIN : (rate > RATE_MAX ? RATE_MAX : rate);
        ui.post(new Runnable() {
            public void run() {
                try {
                    ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit().putFloat(PREF_RATE, r).apply();
                    if (tts != null) { try { tts.setSpeechRate(r); } catch (Throwable ignored) {} }
                    log("tts_rate_chosen", -1, -1, "rate=" + r);
                } catch (Throwable t) {
                    ttsErr = String.valueOf(t);
                }
            }
        });
    }

    /* ===================== SpeechChain.Host ===================== */

    public void chainDownload(final int requestId, final int chunkIndex, final String text) {
        io.execute(new Runnable() {
            public void run() {
                download(requestId, chunkIndex, text);
            }
        });
    }

    public void chainPlay(final int requestId, final int chunkIndex, final byte[] audio) {
        ui.post(new Runnable() {
            public void run() {
                if (chain.isFinished(requestId)) { return; }
                play(requestId, chunkIndex, audio);
            }
        });
    }

    public void chainStop(final int requestId) {
        ui.post(new Runnable() {
            public void run() {
                log("request_cancelled", requestId, playerChunk, "state=stopping");
                ui.removeCallbacks(watchdog);
                watchdogFor = null;
                /* Only the player this request owns. A newer request may already be playing. */
                if (playerRequest == requestId) { releasePlayer(player, "stop"); }
                try { if (tts != null && ttsReady) { tts.stop(); } } catch (Throwable ignored) {}
                dropFocus("stop");
            }
        });
    }

    public void chainFallback(final int requestId, final int chunkIndex, final String text, final boolean remainder) {
        log("fallback_started", requestId, chunkIndex, "remainder=" + remainder + " chars=" + text.length());
        ui.post(new Runnable() {
            public void run() {
                releasePlayer(player, "fallback");
                sysFinished.clear();
                int sysId = ++sysRequest;
                ttsQueue.add(new SysReq(sysId, text, true));
                ensureTts();
            }
        });
    }

    public void chainFinished(final int requestId, boolean ok, final String why) {
        ui.post(new Runnable() {
            public void run() {
                ui.removeCallbacks(watchdog);
                watchdogFor = null;
                if (playerRequest == requestId) { releasePlayer(player, "finished"); }
                if (player == null) { released.clear(); }
                dropFocus(ok ? "done" : "failed");
                noteEnd(why);
                log("request_finished", requestId, -1, "ok=" + ok + " why=" + why);
                sink.postJs("window.__onSpeakDone && window.__onSpeakDone()");
                sink.onSpeakDone();
            }
        });
    }

    public void chainLog(String event, int requestId, int chunkIndex, String detail) {
        log(event, requestId, chunkIndex, detail);
    }

    /* ===================== downloading ===================== */

    /**
     * The chunk the chain asked for.
     *
     * This used to fetch the chunk from a public translation endpoint, so the reply text went out as
     * a URL on its way to being heard, with no key and no notice. That endpoint is
     * gone from the app: the chain is told the chunk cannot come, and its own fallback speaks the rest
     * with the phone's engine. The Egyptian voice and Gemini TTS (with the owner's key) are unaffected.
     */
    private void download(int requestId, int chunkIndex, String text) {
        log("chunk_download_refused", requestId, chunkIndex, "chars=" + (text == null ? 0 : text.length()));
        chain.chunkFailed(requestId, chunkIndex, "no public voice endpoint");
    }

    /* ===================== playing ===================== */

    private void play(final int requestId, final int chunkIndex, final byte[] audio) {
        takeFocus(requestId);
        releasePlayer(player, "before_new_chunk");
        final MediaPlayer p = new MediaPlayer();
        player = p;
        playerRequest = requestId;
        playerChunk = chunkIndex;
        playerPreparedAt = 0;
        log("player_created", requestId, chunkIndex, "bytes=" + audio.length + " state=idle");
        try {
            AudioAttributes attrs = new AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                .build();
            p.setAudioAttributes(attrs);
            /* Listeners before preparation: a player that fails immediately must still be heard. */
            p.setOnPreparedListener(new MediaPlayer.OnPreparedListener() {
                public void onPrepared(MediaPlayer mp) {
                    if (mp != player || chain.isFinished(requestId)) {
                        log("player_released", requestId, chunkIndex, "reason=stale_prepared");
                        releasePlayer(mp, "stale_prepared");
                        return;
                    }
                    playerPreparedAt = System.currentTimeMillis();
                    log("player_prepared", requestId, chunkIndex, "state=prepared");
                    startWhenAudible(mp, requestId, chunkIndex, 0L);
                }
            });
            p.setOnCompletionListener(new MediaPlayer.OnCompletionListener() {
                public void onCompletion(MediaPlayer mp) {
                    ui.removeCallbacks(watchdog);
                    log("player_completed", requestId, chunkIndex,
                        "ms=" + (playerPreparedAt == 0 ? -1 : System.currentTimeMillis() - playerPreparedAt));
                    releasePlayer(mp, "completed");
                    chain.chunkPlayed(requestId, chunkIndex);
                }
            });
            p.setOnErrorListener(new MediaPlayer.OnErrorListener() {
                public boolean onError(MediaPlayer mp, int what, int extra) {
                    ui.removeCallbacks(watchdog);
                    log("player_error", requestId, chunkIndex, "what=" + what + " extra=" + extra);
                    releasePlayer(mp, "error");
                    chain.chunkError(requestId, chunkIndex, "what=" + what + " extra=" + extra);
                    return true;
                }
            });
            p.setOnInfoListener(new MediaPlayer.OnInfoListener() {
                public boolean onInfo(MediaPlayer mp, int what, int extra) {
                    log("player_info", requestId, chunkIndex, "what=" + what + " extra=" + extra);
                    return false;
                }
            });
            p.setDataSource(new BytesSource(audio));
            p.prepareAsync();
        } catch (Throwable t) {
            log("player_error", requestId, chunkIndex, "setup:" + t.getClass().getSimpleName());
            releasePlayer(p, "setup_failed");
            chain.chunkError(requestId, chunkIndex, "setup " + t.getClass().getSimpleName());
        }
    }

    /**
     * Starts the chunk once the temporary mute has been lifted.
     *
     * Nova mutes the music stream for about 1.6 s while the recogniser opens (MicQuiet), and this
     * voice plays on USAGE_MEDIA, which is that stream. A reply that began inside that window played
     * with nothing coming out of the speaker while the log said player_started. The mute itself is
     * not touched here - the beep protection stays exactly as it is - the reply waits for it to end,
     * for at most two seconds, and then speaks anyway so a phone whose media is muted on purpose is
     * not left silent with no explanation.
     */
    private void startWhenAudible(final MediaPlayer mp, final int requestId, final int chunkIndex, final long waited) {
        if (mp != player || chain.isFinished(requestId)) {
            log("player_released", requestId, chunkIndex, "reason=stale_start");
            releasePlayer(mp, "stale_start");
            return;
        }
        if (waited < MUTE_WAIT_MAX_MS && mediaMuted()) {
            if (waited == 0L) { log("player_waits_for_mute", requestId, chunkIndex, "media stream muted"); }
            ui.postDelayed(new Runnable() {
                public void run() { startWhenAudible(mp, requestId, chunkIndex, waited + MUTE_POLL_MS); }
            }, MUTE_POLL_MS);
            return;
        }
        try {
            mp.start();
            log("player_started", requestId, chunkIndex, "state=started");
            ui.removeCallbacks(watchdog);
            watchdogFor = mp;
            ui.postDelayed(watchdog, CHUNK_TIMEOUT_MS);
            sink.postJs("window.__onSpeakStart && window.__onSpeakStart()");
        } catch (Throwable t) {
            log("player_error", requestId, chunkIndex, "start:" + t.getClass().getSimpleName());
            releasePlayer(mp, "start_failed");
            chain.chunkError(requestId, chunkIndex, "start failed");
        }
    }

    /** True while the media stream is muted, which is what a silent but "started" reply looked like. */
    private boolean mediaMuted() {
        try {
            android.media.AudioManager am =
                (android.media.AudioManager) ctx.getSystemService(Context.AUDIO_SERVICE);
            return am != null && am.isStreamMute(android.media.AudioManager.STREAM_MUSIC);
        } catch (Throwable t) {
            return false;
        }
    }

    /** In-memory MP3 for MediaPlayer, so nothing is written to disk and nothing has to be deleted. */
    private static final class BytesSource extends MediaDataSource {
        private final byte[] data;
        BytesSource(byte[] data) { this.data = data; }
        public int readAt(long position, byte[] buffer, int offset, int size) {
            if (position >= data.length) { return -1; }
            int n = (int) Math.min(size, data.length - position);
            System.arraycopy(data, (int) position, buffer, offset, n);
            return n;
        }
        public long getSize() { return data.length; }
        public void close() { }
    }

    /**
     * The one way a player goes away. Idempotent, and it only clears the active slot when the
     * player being released is the one in it, so a late callback can never release a newer player.
     */
    private void releasePlayer(final MediaPlayer p, final String reason) {
        if (p == null) { return; }
        if (released.containsKey(p)) {
            log("player_released", -1, -1, "reason=" + reason + " already=1");
            return;
        }
        released.put(p, Boolean.TRUE);
        final boolean wasActive = (p == player);
        final int req = playerRequest;
        final int idx = playerChunk;
        try { p.setOnPreparedListener(null); } catch (Throwable ignored) {}
        try { p.setOnCompletionListener(null); } catch (Throwable ignored) {}
        try { p.setOnErrorListener(null); } catch (Throwable ignored) {}
        try { p.setOnInfoListener(null); } catch (Throwable ignored) {}
        try { if (p.isPlaying()) { p.stop(); } } catch (Throwable ignored) {}
        try { p.reset(); } catch (Throwable ignored) {}
        try { p.release(); } catch (Throwable ignored) {}
        if (p == player) {
            player = null;
            playerRequest = 0;
            playerChunk = -1;
            playerPreparedAt = 0;
            ui.removeCallbacks(watchdog);
        }
        log("player_released", req, idx, "reason=" + reason + " active=" + (wasActive ? 1 : 0));
    }

    /* ===================== audio focus ===================== */

    private void takeFocus(int requestId) {
        if (focusHeld) { return; }
        try {
            AudioManager am = (AudioManager) ctx.getSystemService(Context.AUDIO_SERVICE);
            if (am == null) { return; }
            if (Build.VERSION.SDK_INT >= 26) {
                android.media.AudioFocusRequest r = new android.media.AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
                    .setAudioAttributes(new AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
                    .setWillPauseWhenDucked(false)
                    .build();
                focusRequest = r;
                focusHeld = am.requestAudioFocus(r) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED;
            } else {
                focusHeld = am.requestAudioFocus(null, AudioManager.STREAM_MUSIC,
                    AudioManager.AUDIOFOCUS_GAIN_TRANSIENT) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED;
            }
        } catch (Throwable t) {
            focusHeld = false;
        }
        sink.duckMusic(true);
        log("focus_taken", requestId, -1, "granted=" + focusHeld);
    }

    private void dropFocus(String why) {
        if (!focusHeld && focusRequest == null) { return; }
        try {
            AudioManager am = (AudioManager) ctx.getSystemService(Context.AUDIO_SERVICE);
            if (am != null) {
                if (Build.VERSION.SDK_INT >= 26 && focusRequest instanceof android.media.AudioFocusRequest) {
                    am.abandonAudioFocusRequest((android.media.AudioFocusRequest) focusRequest);
                } else {
                    am.abandonAudioFocus(null);
                }
            }
        } catch (Throwable ignored) {
        }
        focusRequest = null;
        focusHeld = false;
        sink.duckMusic(false);
        log("focus_released", -1, -1, "why=" + why);
    }

    /* ===================== the phone's own engine ===================== */

    private void ensureTts() {
        ui.post(new Runnable() {
            public void run() {
                if (ttsReady && tts != null) { drainTtsQueue(); return; }
                if (ttsIniting) { return; }
                ttsIniting = true;
                ttsState = "init";
                log("tts_init_started", -1, -1, "state=init");
                try {
                    createTts(enginePref());
                } catch (Throwable t) {
                    noEngine(-1, enginePref(), t);
                }
            }
        });
    }

    /**
     * Build the phone engine with a named one, or with the phone's default when the name is empty.
     * One attempt only: a chosen engine that will not start is dropped once (see noEngine), never retried.
     */
    private void createTts(final String want) {
        TextToSpeech.OnInitListener init = new TextToSpeech.OnInitListener() {
            public void onInit(int status) {
                if (status == TextToSpeech.SUCCESS && tts != null) {
                    ttsIniting = false;
                    engineFellBack = false;
                    int r = tts.setLanguage(new Locale("ar"));
                    ttsState = (r == TextToSpeech.LANG_MISSING_DATA || r == TextToSpeech.LANG_NOT_SUPPORTED)
                        ? "ar-missing" : "ok";
                    tts.setOnUtteranceProgressListener(new UtteranceProgressListener() {
                        public void onStart(String id) { }
                        public void onDone(String id) { sysUtteranceDone(id, true, ""); }
                        public void onStop(String id, boolean interrupted) { sysUtteranceDone(id, false, "stopped"); }
                        public void onError(String id) { sysUtteranceDone(id, false, "engine error"); }
                    });
                    applyVoice();
                    ttsReady = true;
                    /* The engine is up: the lists are read now, on the worker, never here. */
                    try { arabicVoicesCache.refresh(); enginesCache.refresh(); } catch (Throwable ignored) { }
                    log("tts_init_done", -1, -1, "state=" + ttsState);
                    drainTtsQueue();
                } else {
                    noEngine(status, want, null);
                }
            }
        };
        /* His engine when he picked one, the phone's default when he did not. */
        tts = want.isEmpty() ? new TextToSpeech(ctx, init) : new TextToSpeech(ctx, init, want);
    }

    /**
     * No engine came up. If that was the one he picked - uninstalled, disabled, or broken - say so
     * once and fall back to the phone's default, instead of reporting "no engine" on a phone that
     * still has a working voice. The choice is cleared so the next start does not try it again.
     */
    private void noEngine(int status, String want, Throwable thrown) {
        ttsIniting = false;
        ttsState = "no-engine";
        ttsErr = thrown != null ? String.valueOf(thrown) : ("init status " + status);
        ttsReady = false;
        try { if (tts != null) { tts.shutdown(); } } catch (Throwable ignored) {}
        tts = null;
        log("tts_init_done", -1, -1, "state=no-engine status=" + status + " want=" + (want == null ? "" : want));
        if (want != null && !want.isEmpty() && !engineFellBack) {
            engineFellBack = true;
            try { ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit().remove(PREF_ENGINE).apply(); } catch (Throwable ignored) {}
            log("tts_engine_gone", -1, -1, "engine=" + want);
            ttsIniting = true;
            ttsState = "init";
            try {
                createTts("");
                return;
            } catch (Throwable t2) {
                ttsIniting = false;
                ttsState = "no-engine";
                ttsErr = String.valueOf(t2);
                tts = null;
            }
        }
        failTtsQueue("no engine");
    }

    /**
     * Every request that arrived while the engine was starting, in order. A single slot used to
     * mean the second request silently replaced the first and neither finished.
     */
    private void drainTtsQueue() {
        while (!ttsQueue.isEmpty()) {
            SysReq r = ttsQueue.poll();
            if (r.request != sysRequest) {
                sysFinish(r.request, false, "replaced");
                continue;
            }
            startUtterance(r);
        }
    }

    private void failTtsQueue(String why) {
        while (!ttsQueue.isEmpty()) {
            SysReq r = ttsQueue.poll();
            sysFinish(r.request, false, why);
        }
    }

    private void startUtterance(SysReq r) {
        if (tts == null || !ttsReady) { sysFinish(r.request, false, "no engine"); return; }
        if (r.request != sysRequest) { sysFinish(r.request, false, "replaced"); return; }
        applyVoice();
        int rc = tts.speak(r.text, TextToSpeech.QUEUE_FLUSH, null, utteranceId(r.request));
        log("tts_speak", r.request, -1, "rc=" + rc + " chars=" + r.text.length() + " fallback=" + r.fallback);
        if (rc != TextToSpeech.SUCCESS) {
            sysFinish(r.request, false, "speak rc " + rc);
            return;
        }
        ttsSpoken++;
    }

    private static String utteranceId(int requestId) { return "nova-" + requestId; }

    /** Only the request that owns the id may end on it, so a stale onDone cannot end a newer one. */
    private void sysUtteranceDone(String id, boolean ok, String why) {
        int requestId = parseUtterance(id);
        if (requestId <= 0) { log("tts_stale", -1, -1, "id=" + id); return; }
        if (requestId != sysRequest) { log("tts_stale", requestId, -1, "id=" + id + " active=" + sysRequest); return; }
        if (!ok && why.length() > 0) { ttsErr = why; }
        if (!ok) { sysFinish(requestId, false, why.length() == 0 ? "done" : why); return; }
        /* The engine's onDone says it finished handing text to the mixer, not that the last word has
           left the speaker: on this phone the tail plays after the callback, and Live used to open the
           mic on top of it. The request is finished only once the engine says it is no longer
           speaking, with a cap so an engine that never answers cannot hold the turn open. */
        waitForTail(requestId, why, System.currentTimeMillis());
    }

    /** How often the engine is asked whether it is still speaking, and for how long at most. */
    private static final long TAIL_POLL_MS = 80;
    private static final long TAIL_MAX_MS = 2500;

    private void waitForTail(int requestId, String why, long started) {
        boolean speaking = false;
        try { speaking = tts != null && tts.isSpeaking(); } catch (Throwable ignored) { }
        long waited = System.currentTimeMillis() - started;
        if (speaking && waited < TAIL_MAX_MS) {
            ui.postDelayed(new Runnable() {
                public void run() { waitForTail(requestId, why, started); }
            }, TAIL_POLL_MS);
            return;
        }
        if (waited > 0) { log("tts_tail", requestId, (int) Math.min(waited, Integer.MAX_VALUE), "still_speaking=" + speaking); }
        lastTailMs = waited;
        sysFinish(requestId, true, why.length() == 0 ? "done" : why);
    }

    private static int parseUtterance(String id) {
        if (id == null || !id.startsWith("nova-")) { return -1; }
        try { return Integer.parseInt(id.substring(5)); } catch (Throwable t) { return -1; }
    }

    /** The fallback and the plain path both end here, exactly once per request. */
    private void sysFinish(int requestId, boolean ok, String why) {
        if (sysFinished.contains(requestId)) {
            log("finish_ignored", requestId, -1, "tts");
            return;
        }
        sysFinished.add(requestId);
        log("request_finished", requestId, -1, "engine=system ok=" + ok + " why=" + why);
        noteEnd(why);
        if (requestId != sysRequest) { return; }
        boolean fromChain = chain.activeRequest() != 0 && !chain.isFinished(chain.activeRequest());
        if (fromChain) {
            if (ok) { chain.fallbackDone(chain.activeRequest()); }
            else { chain.fallbackFailed(chain.activeRequest(), why); }
        } else {
            sink.postJs("window.__onSpeakDone && window.__onSpeakDone()");
                sink.onSpeakDone();
        }
    }

    private void applyVoice() {
        try {
            if (tts == null) { return; }
            /* Speed is his setting, not the engine's: applied on every utterance, named voice or not. */
            try { tts.setSpeechRate(speechRate()); } catch (Throwable ignored) {}
            SharedPreferences p = ctx.getSharedPreferences("nova", 0);
            String name = p.getString("ttsVoice", "");
            if (name == null || name.length() == 0) { return; }
            java.util.Set<android.speech.tts.Voice> vs = tts.getVoices();
            if (vs == null || vs.isEmpty()) { return; }
            for (android.speech.tts.Voice v : vs) {
                if (name.equals(v.getName())) { tts.setVoice(v); return; }
            }
            /* الصوت المحفوظ مش في المحرك الحالي: المحرك اتغيّر أو الصوت اتشال من الجهاز.
               من غير ما نمسحه، الإعداد بيفضل شكله متظبط وهو مش بيعمل حاجة. */
            try { p.edit().remove("ttsVoice").apply(); } catch (Throwable ignored) {}
            log("tts_voice_gone", -1, -1, "voice=" + name);
        } catch (Throwable ignored) {}
    }

    /* ===================== text to chunks ===================== */

    static List<String> chunkText(String text, int max) {
        List<String> out = new ArrayList<String>();
        String t = text == null ? "" : text.replace("*", "").replace("#", "").replace("`", "").trim();
        while (t.length() > max) {
            int cut = t.lastIndexOf(' ', max);
            /* A boundary that exists always wins over a hard cut: cutting mid-word makes the engine
               pronounce a fragment. The hard cut is only for the case with no boundary in the window,
               and the floor only stops a boundary that would emit a single character. */
            if (cut < 2) { cut = max; }
            String head = t.substring(0, cut).trim();
            if (head.length() > 0) { out.add(head); }
            t = t.substring(cut).trim();
        }
        if (t.length() > 0) { out.add(t); }
        return out;
    }

    /* ===================== logging ===================== */

    private void log(String event, int requestId, int chunkIndex, String detail) {
        try {
            Log.i(TAG, event + " requestId=" + requestId + " chunkIndex=" + chunkIndex
                + " gen=" + chain.activeRequest() + " state=" + playerState() + " " + detail);
        } catch (Throwable ignored) {}
    }

    private String playerState() {
        MediaPlayer p = player;
        if (p == null) { return "none"; }
        try { return p.isPlaying() ? "playing" : "idle"; } catch (Throwable t) { return "unknown"; }
    }
}
