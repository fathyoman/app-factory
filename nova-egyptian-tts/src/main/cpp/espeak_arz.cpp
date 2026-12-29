/* Egyptian Arabic phonemisation, from the espeak-ng fork that has the arz voice.
 *
 * The other shim (espeak_phon.cpp) resolves espeak out of the sherpa-onnx library, which carries
 * upstream espeak-ng. Upstream has no arz voice, so that path can only answer with `ar` -- Modern
 * Standard Arabic: dʒ for ج, q for ق, ð for ذ. It works, and it is the wrong dialect, which is the
 * worst kind of wrong. This file is the same calls against a fork linked in at build time, and it
 * refuses rather than answering with another voice.
 *
 * No audio, no state beyond "initialised once": the question is only "what phonemes does the arz
 * voice give for this text". The Cairene surface rules are Kotlin (ArzPost), not here.
 *
 * arz_phonemize is plain C so a desktop test can call it without a JVM; the JNI export below is the
 * thin wrapper Android uses.
 */
/* The JNI entry points exist only in the Android build; the desktop proof compiles this file as plain
 * C++ so it can call arz_phonemize without a JVM or an NDK. */
#ifdef __ANDROID__
#include <jni.h>
#endif
#include <cstring>
#include <string>

extern "C" {
#include "espeak-ng/speak_lib.h"
}

namespace {

bool ready = false;
std::string keptDataDir;
std::string lastError;
std::string result;

}  // namespace

/** Why the last call failed, or "" when it did not. */
extern "C" const char* arz_phonemize_error(void) {
    return lastError.c_str();
}

/**
 * @param text    Arabic text, UTF-8
 * @param dataDir absolute path to a compiled espeak-ng-data that contains the arz voice
 * @return IPA, or nullptr with arz_phonemize_error() set
 */
extern "C" const char* arz_phonemize(const char* text, const char* dataDir) {
    if (text == nullptr || dataDir == nullptr) {
        lastError = "no text or no data dir";
        return nullptr;
    }
    if (!ready) {
        /* espeak keeps the pointer, so the string has to outlive this call. */
        keptDataDir = dataDir;
        if (espeak_Initialize(AUDIO_OUTPUT_SYNCHRONOUS, 0, keptDataDir.c_str(), 0) <= 0) {
            lastError = std::string("espeak_Initialize failed for ") + keptDataDir;
            return nullptr;
        }
        if (espeak_SetVoiceByName("arz") != 0) {
            /* Never fall back to `ar`: it answers, and it is not Egyptian. */
            lastError = "no arz voice in this espeak-ng-data";
            return nullptr;
        }
        ready = true;
    }
    /* One call answers one clause and walks the cursor; the line is the whole loop. Stopping at the
       first clause was a real bug: it dropped the rest of the sentence, and the unfinished clause
       leaked into the next call (الجمعة came back with a stray "aaː" in front). */
    const void* cursor = text;
    result.clear();
    while (true) {
        const char* ipa = espeak_TextToPhonemes(&cursor, espeakCHARS_UTF8, espeakPHONEMES_IPA);
        if (ipa == nullptr || ipa[0] == '\0') { break; }
        if (!result.empty()) { result += ' '; }
        result += ipa;
        if (result.size() > 16384) { break; }
    }
    if (result.empty()) {
        lastError = "espeak_TextToPhonemes returned nothing";
        return nullptr;
    }
    lastError.clear();
    return result.c_str();
}

#ifdef __ANDROID__
extern "C" JNIEXPORT jstring JNICALL
Java_com_nova_egyptian_tts_ArzPhon_phonemizeNative(JNIEnv* env, jclass, jstring jtext,
                                                 jstring jdataDir) {
    if (jtext == nullptr || jdataDir == nullptr) { return nullptr; }
    const char* text = env->GetStringUTFChars(jtext, nullptr);
    const char* data = env->GetStringUTFChars(jdataDir, nullptr);
    const char* ipa = arz_phonemize(text, data);
    jstring out = (ipa == nullptr) ? nullptr : env->NewStringUTF(ipa);
    env->ReleaseStringUTFChars(jtext, text);
    env->ReleaseStringUTFChars(jdataDir, data);
    return out;
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_nova_egyptian_tts_ArzPhon_errorNative(JNIEnv* env, jclass) {
    return env->NewStringUTF(lastError.c_str());
}
#endif  // __ANDROID__
