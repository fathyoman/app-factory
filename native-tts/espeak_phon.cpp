/* espeak-ng phonemisation for the KemeTone front-end.
 *
 * Nova already ships espeak-ng: it is linked statically into sherpa-onnx's
 * libsherpa-onnx-c-api.so, and its symbols are exported from there (espeak_Initialize,
 * espeak_SetVoiceByName, espeak_TextToPhonemes, …). So this shim does not build or bundle
 * espeak again — it opens that library, resolves the four functions it needs, and points
 * espeak at the espeak-ng-data directory Nova already extracts on first run.
 *
 * Deliberately tiny: no audio, no synthesis, no state beyond "initialised once". The Java side
 * (KemetoneG2P) does the Cairene rules; this only answers "what phonemes does espeak give for
 * this text".
 */
#include <jni.h>
#include <dlfcn.h>
#include <cstring>
#include <string>

typedef int (*espeak_init_fn)(int, int, const char*, int);
typedef int (*espeak_voice_fn)(const char*);
typedef const char* (*espeak_phon_fn)(void**, int, int);

namespace {
espeak_init_fn p_init = nullptr;
espeak_voice_fn p_voice = nullptr;
espeak_phon_fn p_phon = nullptr;
bool ready = false;
std::string loadedFrom;

/* espeak audio output modes; we only phonemise, so synchronous output is the harmless choice. */
const int AUDIO_OUTPUT_SYNCHRONOUS = 2;
const int ESPEAK_CHARS_UTF8 = 1;
const int ESPEAK_PHONEMES_IPA = 0x02;

bool load(const char* lib, const char* dataDir) {
    if (ready) { return true; }
    if (lib == nullptr || dataDir == nullptr) { return false; }
    void* h = dlopen(lib, RTLD_NOW | RTLD_GLOBAL);
    if (h == nullptr) { return false; }
    p_init = reinterpret_cast<espeak_init_fn>(dlsym(h, "espeak_Initialize"));
    p_voice = reinterpret_cast<espeak_voice_fn>(dlsym(h, "espeak_SetVoiceByName"));
    p_phon = reinterpret_cast<espeak_phon_fn>(dlsym(h, "espeak_TextToPhonemes"));
    if (p_init == nullptr || p_voice == nullptr || p_phon == nullptr) { return false; }
    /* dataDir must outlive espeak: it keeps the pointer. */
    static std::string kept;
    kept = dataDir;
    if (p_init(AUDIO_OUTPUT_SYNCHRONOUS, 0, kept.c_str(), 0) <= 0) { return false; }
    if (p_voice("ar") != 0) { return false; }
    loadedFrom = lib;
    ready = true;
    return true;
}
}  // namespace

extern "C" JNIEXPORT jstring JNICALL
Java_com_builder_htmlapp_NativeG2P_phonemize(JNIEnv* env, jclass, jstring jtext, jstring jdataDir,
                                             jstring jlib) {
    if (jtext == nullptr || jdataDir == nullptr || jlib == nullptr) { return nullptr; }
    const char* text = env->GetStringUTFChars(jtext, nullptr);
    const char* data = env->GetStringUTFChars(jdataDir, nullptr);
    const char* lib = env->GetStringUTFChars(jlib, nullptr);
    std::string out;
    if (load(lib, data)) {
        /* espeak walks the text clause by clause; each call returns the next chunk. */
        void* cursor = const_cast<char*>(text);
        for (int guard = 0; guard < 512; guard++) {
            const char* chunk = p_phon(&cursor, ESPEAK_CHARS_UTF8, ESPEAK_PHONEMES_IPA);
            if (chunk == nullptr || *chunk == '\0') { break; }
            if (!out.empty()) { out.push_back(' '); }
            out.append(chunk);
        }
    }
    env->ReleaseStringUTFChars(jtext, text);
    env->ReleaseStringUTFChars(jdataDir, data);
    env->ReleaseStringUTFChars(jlib, lib);
    if (!ready) { return nullptr; }
    return env->NewStringUTF(out.c_str());
}

/* Why the last load failed, for the diagnostics log. Empty when it worked. */
extern "C" JNIEXPORT jstring JNICALL
Java_com_builder_htmlapp_NativeG2P_lastError(JNIEnv* env, jclass) {
    if (ready) { return env->NewStringUTF(loadedFrom.c_str()); }
    const char* e = dlerror();
    return env->NewStringUTF(e == nullptr ? "not loaded" : e);
}
