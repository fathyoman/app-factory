/* Gemini TTS on a desktop JVM: the same class the phone runs, measured.
 *
 *   qa/gemini-voice/run.sh
 *
 * Three cases, and only one of them needs a key:
 *  1. no key            -> the app's offline answer: no socket, no wait.
 *  2. a key that is not valid -> the real failure path: HTTP status and how long the fallback took.
 *  3. GEMINI_API_KEY in the environment -> a real utterance: time to first byte, total, audio length,
 *     and the cost of that audio at the prices on Google's pricing page (quoted in the README).
 *
 * The key is never printed. It is read from the environment, passed in, and nothing here echoes it.
 */
package qa.geminivoice;

import com.builder.htmlapp.speech.GeminiVoice;

public final class GeminiVoiceCheck {

    /* The sentence the app proves a voice with, so the numbers are comparable with the KemeTone ones. */
    static final String SENTENCE =
            "\u0625\u0632\u064a\u0643 \u064a\u0627 \u0641\u062a\u062d\u064a\u060c \u0623\u0646\u0627 \u0646\u0648\u0641\u0627. "
            + "\u0627\u0644\u0646\u0647\u0627\u0631\u062f\u0629 \u0627\u0644\u062c\u0648 \u062d\u0644\u0648\u060c "
            + "\u0648\u0627\u0644\u0633\u0627\u0639\u0629 3 \u0648\u0646\u0635\u060c "
            + "\u0647\u0633\u0627\u0639\u062f\u0643 \u0641\u064a \u064a\u0648\u0645\u0643.";

    public static void main(String[] args) {
        int failures = 0;

        /* 1. no key: the offline answer must be immediate, and must not open a socket. */
        long t0 = System.nanoTime();
        GeminiVoice.Result none = GeminiVoice.speak(SENTENCE, "", GeminiVoice.DEFAULT_VOICE,
                GeminiVoice.DEFAULT_MODEL, 4000, 20000);
        long noKeyMs = (System.nanoTime() - t0) / 1_000_000L;
        System.out.println("1) no key: ok=" + none.ok() + " error=" + none.error + " in " + noKeyMs + " ms");
        if (none.ok()) { System.out.println("FAIL: audio came back with no key"); failures++; }
        if (noKeyMs > 50) { System.out.println("FAIL: the offline answer waited " + noKeyMs + " ms"); failures++; }

        /* 2. a key that is not valid: the fallback path the app relies on when a key is dead. */
        long t1 = System.nanoTime();
        GeminiVoice.Result bad = GeminiVoice.speak(SENTENCE, "AIzaSyINVALIDKEYFORTHEFALLBACKTEST0000000000",
                GeminiVoice.DEFAULT_VOICE, GeminiVoice.DEFAULT_MODEL, 4000, 20000);
        long badMs = (System.nanoTime() - t1) / 1_000_000L;
        System.out.println("2) bad key: ok=" + bad.ok() + " http=" + bad.httpCode + " error=" + bad.error
                + " total=" + bad.totalMs + " ms (measured " + badMs + " ms)");
        if (bad.ok()) { System.out.println("FAIL: audio came back with an invalid key"); failures++; }
        /* No route to Google is not a failure of this code: say so instead of turning a network
           outage into a red build. */
        if (bad.httpCode <= 0) {
            System.out.println("   SKIP: no route to the API in this run (" + bad.error + "),"
                    + " so the rejection path was not exercised.");
        }

        /* 3. a real key, if the environment has one. Nothing is printed about the key itself. */
        String key = System.getenv("GEMINI_API_KEY");
        if (key == null || key.trim().isEmpty()) {
            System.out.println("3) real call: SKIP — GEMINI_API_KEY is not in the environment.");
            System.out.println("   Nothing about the live path was measured in this run.");
        } else {
            GeminiVoice.Result real = GeminiVoice.speak(SENTENCE, key, GeminiVoice.DEFAULT_VOICE,
                    GeminiVoice.DEFAULT_MODEL, 4000, 30000);
            System.out.println("3) real call: ok=" + real.ok() + " http=" + real.httpCode
                    + " error=" + real.error + " firstByte=" + real.firstByteMs + " ms"
                    + " total=" + real.totalMs + " ms"
                    + String.format(" audio=%.2f s", real.seconds()));
            if (!real.ok()) {
                failures++;
            } else {
                /* Prices read off https://ai.google.dev/gemini-api/docs/pricing on 2026-12-30, for
                   gemini-3.8-flash-tts: $9.00 per 1M audio tokens, 25 audio tokens per second,
                   $0.50 per 1M text tokens until 2026-12-31 ($1.00 after). */
                double audioTokens = real.seconds() * 25.0;
                double audioUsd = audioTokens / 1_000_000.0 * 9.00;
                double textUsd = (SENTENCE.length() / 4.0) / 1_000_000.0 * 0.50;
                double perMinute = 60.0 * 25.0 / 1_000_000.0 * 9.00;
                System.out.printf("   this utterance: %.2f s of audio, %.0f audio tokens, $%.6f audio + $%.7f text%n",
                        real.seconds(), audioTokens, audioUsd, textUsd);
                System.out.printf("   at $9.00 / 1M audio tokens and 25 tokens per second: $%.4f per minute of speech%n",
                        perMinute);
            }
        }

        if (failures > 0) { System.out.println("FAILURES: " + failures); System.exit(1); }
        System.out.println("ALL OK");
    }
}
