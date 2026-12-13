// JNI shim for llama.cpp (MIT, https://github.com/ggml-org/llama.cpp, pinned in scripts/build-llama-android.sh).
// Glues the llama C API to com.builder.htmlapp.engine.LlamaNative. CPU only, no network.
#include <jni.h>
#include <stdint.h>
#include <stdlib.h>
#include <string.h>
#include <ctype.h>
#include <dlfcn.h>
#include <limits.h>
#include <sys/stat.h>
#include <android/log.h>
#include "llama.h"
#include "ggml-backend.h"

#define TAG "NOVA_LLAMA"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, TAG, __VA_ARGS__)

// Phones share one pool of RAM between CPU and GPU, so an offload copies the weights into GPU
// buffers instead of mapping the file. A partial offload only adds copies, so it is all or
// nothing: 99 means "every layer", llama.cpp clamps it to the block count of the model.
#define NOVA_ALL_LAYERS 99
// The copy is not the only cost: the KV cache, the compute buffers and the driver grow on top.
// 1.25x the model file, the same headroom PrivateLM uses.
#define NOVA_RAM_HEADROOM 1.25
// Below this there is no room for GPU buffers plus a driver, whatever the model size.
#define NOVA_MIN_FREE_MB 1024

static int g_gpu_allowed = 1;
static char g_lib_dir[PATH_MAX];
static int g_cpu_loaded = 0;
static int g_gpu_loaded = 0;

/* ---------------- runtime backend loading (GGML_BACKEND_DL) ---------------- */

// The app's native library dir, found from this library's own path: no Context has to be
// handed in from Kotlin, and it works for any install location.
static void resolve_lib_dir(void) {
    if (g_lib_dir[0] != '\0') return;
    Dl_info info;
    if (dladdr((void *) &resolve_lib_dir, &info) != 0 && info.dli_fname != NULL) {
        snprintf(g_lib_dir, sizeof(g_lib_dir), "%s", info.dli_fname);
        char *slash = strrchr(g_lib_dir, '/');
        if (slash != NULL) *slash = '\0';
        else g_lib_dir[0] = '\0';
    }
}

// ggml_backend_load() refuses a module whose ggml_backend_score() is 0, i.e. one this CPU
// cannot run, so trying the variants best first stops at the fastest supported one.
static int load_backend(const char *file) {
    char path[PATH_MAX];
    resolve_lib_dir();
    if (g_lib_dir[0] != '\0') {
        snprintf(path, sizeof(path), "%s/%s", g_lib_dir, file);
        if (ggml_backend_load(path) != NULL) { LOGI("backend loaded: %s", path); return 1; }
    }
    if (ggml_backend_load(file) != NULL) { LOGI("backend loaded from the search path: %s", file); return 1; }
    return 0;
}

// One CPU module per Arm generation is built; names come from ggml/src/CMakeLists.txt
// (ggml_add_cpu_backend_variant(android_armv8.*)). A future llama.cpp that renames them is
// caught by the check in scripts/build-llama-android.sh, not silently at runtime.
static void ensure_cpu_backend(void) {
    if (g_cpu_loaded) return;
    static const char *const variants[] = {
        "libggml-cpu-android_armv8.6_1.so",  // dotprod + fp16 + i8mm
        "libggml-cpu-android_armv8.2_2.so",  // dotprod + fp16
        "libggml-cpu-android_armv8.2_1.so",  // dotprod
        "libggml-cpu-android_armv8.0_1.so",  // plain armv8
    };
    for (size_t i = 0; i < sizeof(variants) / sizeof(variants[0]); i++) {
        if (load_backend(variants[i])) { g_cpu_loaded = 1; return; }
    }
    // Not a GGML_BACKEND_DL build (x86_64 emulator, or -DNOVA_VULKAN=OFF): the CPU backend is
    // linked into libllama and registered already.
    LOGI("no separate CPU module found; assuming a linked-in CPU backend");
    g_cpu_loaded = 1;
}

static int ensure_gpu_backend(void) {
    if (g_gpu_loaded) return 1;
    if (!load_backend("libggml-vulkan.so")) {
        LOGI("Vulkan backend module not available");
        return 0;
    }
    if (ggml_backend_dev_by_type(GGML_BACKEND_DEVICE_TYPE_GPU) == NULL) {
        LOGI("Vulkan module loaded but reports no GPU device");
        return 0;
    }
    g_gpu_loaded = 1;
    return 1;
}

/* ---------------- device facts ---------------- */

// MemAvailable is what the kernel thinks a new allocation can still get without pushing the
// app out. /proc/meminfo reports kB.
static long mem_available_mb(void) {
    FILE *f = fopen("/proc/meminfo", "r");
    if (f == NULL) return -1;
    char line[256];
    long kb = -1;
    while (fgets(line, sizeof(line), f) != NULL) {
        if (strncmp(line, "MemAvailable:", 13) == 0) {
            if (sscanf(line + 13, "%ld", &kb) != 1) kb = -1;
            break;
        }
    }
    fclose(f);
    return kb < 0 ? -1 : kb / 1024;
}

static long file_mb(const char *path) {
    if (path == NULL || path[0] == '\0') return 0;
    struct stat st;
    if (stat(path, &st) != 0) return -1;
    return (long) ((st.st_size + (1024 * 1024) - 1) / (1024 * 1024));
}

// GPU drivers whose Vulkan path breaks llama.cpp: PowerVR/IMG, Mali Midgard (pre-2016) and
// Adreno older than 640. The same list as PrivateLM's Kotlin gate. The name is only known
// after the module is registered, so the cheaper SoC/API gate that keeps the riskiest phones
// away from the driver lives on the Kotlin side (GpuGuard.kt).
static int gpu_blocked(const char *name) {
    char lower[128];
    size_t i = 0;
    for (; name[i] != '\0' && i < sizeof(lower) - 1; i++) {
        lower[i] = (char) tolower((unsigned char) name[i]);
    }
    lower[i] = '\0';
    if (strstr(lower, "powervr") != NULL || strstr(lower, "img ") != NULL) return 1;
    if (strstr(lower, "mali-t") != NULL) return 1;
    const char *adreno = strstr(lower, "adreno");
    if (adreno != NULL) {
        const char *p = adreno + 6;
        while (*p != '\0' && (*p < '0' || *p > '9')) p++;
        if (*p != '\0' && atoi(p) < 640) return 1;
    }
    return 0;
}

static void gpu_name(char *out, size_t n) {
    out[0] = '\0';
    ggml_backend_dev_t dev = ggml_backend_dev_by_type(GGML_BACKEND_DEVICE_TYPE_GPU);
    if (dev == NULL) return;
    const char *desc = ggml_backend_dev_description(dev);
    if (desc == NULL) desc = ggml_backend_dev_name(dev);
    snprintf(out, n, "%s", desc != NULL ? desc : "unknown");
}

/* ---------------- the decision ---------------- */

// Layers to put on the GPU for this device and this model: 0 (CPU only) or NOVA_ALL_LAYERS.
// `extra_mb` is room for a vision projector when one is loaded next to the model (0 today).
// `why` gets a one-line reason for the log, so a CPU run on a GPU phone is explainable.
static int layers_for_device(const char *model_path, long extra_mb, char *why, size_t why_n) {
    if (!g_gpu_allowed) {
        snprintf(why, why_n, "cpu: gpu disabled by the app");
        return 0;
    }
    if (!ensure_gpu_backend()) {
        snprintf(why, why_n, "cpu: no Vulkan device");
        return 0;
    }
    char name[128];
    gpu_name(name, sizeof(name));
    if (gpu_blocked(name)) {
        snprintf(why, why_n, "cpu: blocked GPU driver (%s)", name);
        return 0;
    }
    long model = file_mb(model_path);
    if (model <= 0) {
        snprintf(why, why_n, "cpu: model size unknown");
        return 0;
    }
    long need = (long) (((double) (model + extra_mb)) * NOVA_RAM_HEADROOM);
    long free_mb = mem_available_mb();
    if (free_mb < 0) {
        snprintf(why, why_n, "cpu: free RAM unknown");
        return 0;
    }
    if (free_mb < NOVA_MIN_FREE_MB) {
        snprintf(why, why_n, "cpu: only %ldMB free", free_mb);
        return 0;
    }
    if (need > free_mb) {
        snprintf(why, why_n, "cpu: needs ~%ldMB, %ldMB free", need, free_mb);
        return 0;
    }
    snprintf(why, why_n, "gpu: %s, needs ~%ldMB, %ldMB free", name, need, free_mb);
    return NOVA_ALL_LAYERS;
}


/* How many stop sequences one call may carry. The Qwen3 template needs three. */
#define NOVA_MAX_STOP 8
/* Longest stop sequence kept for text matching, in bytes. */
#define NOVA_MAX_STOP_LEN 64

typedef struct {
    struct llama_model *model;
    struct llama_context *ctx;
    const struct llama_vocab *vocab;
    int n_ctx;
    int n_batch;
    /* Layers the loaded model actually runs on; 0 means the CPU. */
    int n_gpu_layers;
    /* The tokens this context has already evaluated. Kept so the next call can hold on to the part
       of the prompt that did not change instead of paying for it again. Owned here. */
    llama_token *kv;
    int n_past;
    int kv_cap;
    /* What the last call actually did, so the counter on the screen reports measured numbers. */
    int last_eval;
    int last_keep;
    int last_trim;
} NovaLlama;

/* Where the loop has to stop, resolved once per call from the strings the chat template names.
   A stop the tokenizer turns into a single token is enforced on the token id, which ends the turn
   before the marker is ever written. Anything longer is matched on the text as it arrives, because
   the loop can only see one token at a time. */
typedef struct {
    llama_token ids[NOVA_MAX_STOP];
    int n_ids;
    char text[NOVA_MAX_STOP][NOVA_MAX_STOP_LEN];
    int text_len[NOVA_MAX_STOP];
    int n_text;
} NovaStopSet;

static void nova_stop_add(NovaStopSet *set, const struct llama_vocab *vocab, const char *s) {
    if (set == NULL || s == NULL || s[0] == '\0') return;
    int len = (int) strlen(s);
    llama_token tok = 0;
    int n = llama_tokenize(vocab, s, len, &tok, 1, false, true);
    if (n == 1 && tok >= 0) {
        if (set->n_ids < NOVA_MAX_STOP) set->ids[set->n_ids++] = tok;
        return;
    }
    if (set->n_text < NOVA_MAX_STOP && len < NOVA_MAX_STOP_LEN) {
        memcpy(set->text[set->n_text], s, (size_t) len + 1);
        set->text_len[set->n_text] = len;
        set->n_text++;
    }
}

JNIEXPORT jlong JNICALL
Java_com_builder_htmlapp_engine_LlamaNative_nativeInit(JNIEnv *env, jclass clazz, jstring model_path, jint n_ctx, jint threads) {
    if (model_path == NULL) return 0;
    const char *path = (*env)->GetStringUTFChars(env, model_path, NULL);
    if (path == NULL) return 0;
    // A backend has to be registered before llama_backend_init(), otherwise it calls
    // ggml_backend_load_all() and drags the Vulkan module in on phones that never asked for it.
    ensure_cpu_backend();
    llama_backend_init();

    char why[192];
    int n_gpu_layers = layers_for_device(path, 0, why, sizeof(why));
    LOGI("gpu plan: %s -> n_gpu_layers=%d", why, n_gpu_layers);

    struct llama_model_params mp = llama_model_default_params();
    mp.n_gpu_layers = (int32_t) n_gpu_layers;
    // Weights stay file-backed and evictable: the 1.1 GB model must never become a heap copy.
    // mmap is llama.cpp's default; it is set here explicitly so the build cannot drift to a load
    // that copies the tensors into anonymous memory on a phone that cannot spare it.
    /* At the pinned llama.cpp (616c931e) the two booleans are gone: loading is an enum, and mlock
       is a capability query. MMAP keeps exactly what the comment above asks for - file-backed,
       evictable, never copied into anonymous memory - and never asks for mlock. */
    mp.load_mode = LLAMA_LOAD_MODE_MMAP;
    struct llama_model *model = llama_model_load_from_file(path, mp);
    if (model == NULL && n_gpu_layers > 0) {
        // The driver accepted the device but not the buffers: keep the app usable on the CPU.
        LOGI("GPU model load failed, retrying on the CPU");
        mp.n_gpu_layers = 0;
        model = llama_model_load_from_file(path, mp);
        if (model != NULL) n_gpu_layers = 0;
    }
    (*env)->ReleaseStringUTFChars(env, model_path, path);
    if (model == NULL) { LOGI("model load failed"); return 0; }
    struct llama_context_params cp = llama_context_default_params();
    cp.n_ctx = (uint32_t) n_ctx;
    cp.n_batch = 512;
    cp.n_threads = threads;
    cp.n_threads_batch = threads;
    struct llama_context *ctx = llama_init_from_model(model, cp);
    if (ctx == NULL) { llama_model_free(model); LOGI("context init failed"); return 0; }
    NovaLlama *h = (NovaLlama *) calloc(1, sizeof(NovaLlama));
    if (h == NULL) { llama_free(ctx); llama_model_free(model); return 0; }
    h->model = model;
    h->ctx = ctx;
    h->vocab = llama_model_get_vocab(model);
    h->n_ctx = n_ctx;
    h->n_batch = 512;
    h->n_gpu_layers = n_gpu_layers;
    LOGI("model loaded n_ctx=%d threads=%d gpu_layers=%d", n_ctx, threads, n_gpu_layers);
    return (jlong)(intptr_t) h;
}

// Called before nativeInit. false pins every load to the CPU: the app uses it after a GPU
// reply never came back (GpuGuard.kt).
JNIEXPORT void JNICALL
Java_com_builder_htmlapp_engine_LlamaNative_nativeSetGpuAllowed(JNIEnv *env, jclass clazz, jboolean allowed) {
    g_gpu_allowed = allowed ? 1 : 0;
}

// Layers this handle actually runs on: 0 means the CPU, so the app knows whether a reply is
// the first one on the GPU.
JNIEXPORT jint JNICALL
Java_com_builder_htmlapp_engine_LlamaNative_nativeGpuLayers(JNIEnv *env, jclass clazz, jlong ptr) {
    NovaLlama *h = (NovaLlama *)(intptr_t) ptr;
    return h == NULL ? 0 : (jint) h->n_gpu_layers;
}

// One line for the log and the benchmark: what the device offered and what was chosen.
JNIEXPORT jstring JNICALL
Java_com_builder_htmlapp_engine_LlamaNative_nativeDevicePlan(JNIEnv *env, jclass clazz, jstring model_path) {
    if (model_path == NULL) return NULL;
    const char *path = (*env)->GetStringUTFChars(env, model_path, NULL);
    if (path == NULL) return NULL;
    char why[192];
    int layers = layers_for_device(path, 0, why, sizeof(why));
    char out[320];
    snprintf(out, sizeof(out), "%s | gpu_layers=%d | gpu_allowed=%d | model_mb=%ld | free_mb=%ld",
             why, layers, g_gpu_allowed, file_mb(path), mem_available_mb());
    (*env)->ReleaseStringUTFChars(env, model_path, path);
    return (*env)->NewStringUTF(env, out);
}

JNIEXPORT void JNICALL
Java_com_builder_htmlapp_engine_LlamaNative_nativeFree(JNIEnv *env, jclass clazz, jlong ptr) {
    NovaLlama *h = (NovaLlama *)(intptr_t) ptr;
    if (h == NULL) return;
    free(h->kv);
    llama_free(h->ctx);
    llama_model_free(h->model);
    free(h);
}

/* The sampler chain, in the order llama.cpp applies it: penalties, then the truncations, then the
   temperature, then the draw. temperature 0 (or top_k 1 with no nucleus cut) keeps the greedy
   sampler, which is exactly the loop this shim ran before the chain existed. */
static struct llama_sampler * nova_sampler(float temperature, float top_p, int top_k, float repeat_penalty,
                                           int repeat_last_n, int seed, int n_vocab) {
    struct llama_sampler *smpl = llama_sampler_chain_init(llama_sampler_chain_default_params());
    if (smpl == NULL) return NULL;
    if (repeat_penalty > 1.0f && repeat_last_n > 0) {
        llama_sampler_chain_add(smpl, llama_sampler_init_penalties(n_vocab, repeat_last_n, repeat_penalty, 0.0f, 0.0f));
    }
    int greedy = (temperature <= 0.0f) || (top_k == 1 && top_p >= 1.0f);
    if (greedy) {
        llama_sampler_chain_add(smpl, llama_sampler_init_greedy());
        return smpl;
    }
    if (top_k > 0) llama_sampler_chain_add(smpl, llama_sampler_init_top_k(top_k));
    if (top_p < 1.0f) llama_sampler_chain_add(smpl, llama_sampler_init_top_p(top_p, 1));
    if (temperature != 1.0f) llama_sampler_chain_add(smpl, llama_sampler_init_temp(temperature));
    llama_sampler_chain_add(smpl, llama_sampler_init_dist((uint32_t) seed));
    return smpl;
}

// Returns UTF-8 bytes (decoded safely on the Kotlin side), or NULL on failure.
JNIEXPORT jbyteArray JNICALL
Java_com_builder_htmlapp_engine_LlamaNative_nativeGenerate(JNIEnv *env, jclass clazz, jlong ptr, jstring prompt,
        jint max_tokens, jfloat temperature, jfloat top_p, jint top_k, jfloat repeat_penalty,
        jint repeat_last_n, jint seed, jobjectArray stop) {
    NovaLlama *h = (NovaLlama *)(intptr_t) ptr;
    if (h == NULL || prompt == NULL) return NULL;
    const char *text = (*env)->GetStringUTFChars(env, prompt, NULL);
    if (text == NULL) return NULL;
    int text_len = (int) strlen(text);

    int n = -llama_tokenize(h->vocab, text, text_len, NULL, 0, true, true);
    if (n <= 0 || n + max_tokens >= h->n_ctx) {
        LOGI("prompt too long or empty: tokens=%d ctx=%d", n, h->n_ctx);
        (*env)->ReleaseStringUTFChars(env, prompt, text);
        return NULL;
    }
    llama_token *toks = (llama_token *) malloc(sizeof(llama_token) * (size_t) n);
    if (toks == NULL) { (*env)->ReleaseStringUTFChars(env, prompt, text); return NULL; }
    if (llama_tokenize(h->vocab, text, text_len, toks, n, true, true) < 0) {
        free(toks); (*env)->ReleaseStringUTFChars(env, prompt, text); return NULL;
    }
    (*env)->ReleaseStringUTFChars(env, prompt, text);

    /* How much of the prompt is already in the context. A prefix shorter than a few tokens is not
       worth a partial clear, so it starts from nothing. */
    int keep = 0;
    if (h->kv != NULL && h->n_past > 0) {
        int lim = h->n_past < n ? h->n_past : n;
        while (keep < lim && h->kv[keep] == toks[keep]) keep++;
        if (keep < 8) keep = 0;
    }
    if (keep > 0) {
        llama_memory_seq_rm(llama_get_memory(h->ctx), 0, keep, -1);
    } else {
        llama_memory_clear(llama_get_memory(h->ctx), true);
    }

    for (int i = keep; i < n; i += h->n_batch) {
        int cnt = n - i < h->n_batch ? n - i : h->n_batch;
        if (llama_decode(h->ctx, llama_batch_get_one(toks + i, cnt)) != 0) {
            LOGI("prompt decode failed");
            free(toks);
            return NULL;
        }
    }
    h->last_eval = n - keep;
    h->last_keep = keep;
    h->last_trim = 0;

    /* Remember what the context now holds. If the buffer cannot grow, nothing is remembered and the
       next call starts from a clean context rather than from a wrong prefix. */
    int need = n + max_tokens;
    if (h->kv_cap < need) {
        llama_token *grown = (llama_token *) realloc(h->kv, sizeof(llama_token) * (size_t) need);
        if (grown != NULL) { h->kv = grown; h->kv_cap = need; }
    }
    if (h->kv != NULL && h->kv_cap >= n) {
        memcpy(h->kv, toks, sizeof(llama_token) * (size_t) n);
        h->n_past = n;
    } else {
        h->n_past = 0;
    }

    /* The stop sequences come from the chat template, so the turn ends on the template's own end
       token and not on a word someone guessed. */
    NovaStopSet stops;
    memset(&stops, 0, sizeof(stops));
    if (stop != NULL) {
        jsize count = (*env)->GetArrayLength(env, stop);
        for (jsize i = 0; i < count && i < NOVA_MAX_STOP; i++) {
            jstring item = (jstring) (*env)->GetObjectArrayElement(env, stop, i);
            if (item == NULL) continue;
            const char *s = (*env)->GetStringUTFChars(env, item, NULL);
            if (s != NULL) { nova_stop_add(&stops, h->vocab, s); (*env)->ReleaseStringUTFChars(env, item, s); }
            (*env)->DeleteLocalRef(env, item);
        }
    }

    struct llama_sampler *smpl = nova_sampler(temperature, top_p, top_k, repeat_penalty, repeat_last_n,
                                              seed, llama_vocab_n_tokens(h->vocab));
    if (smpl == NULL) { free(toks); return NULL; }
    /* The tail of the prompt is part of what the model has just said, so the repetition penalty has
       to see it. Accepted here, before the first draw, exactly once. */
    if (repeat_penalty > 1.0f && repeat_last_n > 0) {
        int from = n > repeat_last_n ? n - repeat_last_n : 0;
        for (int i = from; i < n; i++) llama_sampler_accept(smpl, toks[i]);
    }
    free(toks);

    size_t cap = (size_t) max_tokens * 16 + 64;
    char *out = (char *) malloc(cap);
    if (out == NULL) { llama_sampler_free(smpl); return NULL; }
    size_t len = 0;
    for (int i = 0; i < max_tokens; i++) {
        llama_token tok = llama_sampler_sample(smpl, h->ctx, -1);
        /* End of generation: the vocabulary's own end tokens, then the template's stop tokens. */
        if (llama_vocab_is_eog(h->vocab, tok)) break;
        int stopped = 0;
        for (int s = 0; s < stops.n_ids; s++) if (tok == stops.ids[s]) { stopped = 1; break; }
        if (stopped) break;
        char piece[256];
        int pl = llama_token_to_piece(h->vocab, tok, piece, (int) sizeof(piece), 0, false);
        if (pl < 0 || len + (size_t) pl >= cap) break;
        memcpy(out + len, piece, (size_t) pl);
        len += (size_t) pl;
        if (llama_decode(h->ctx, llama_batch_get_one(&tok, 1)) != 0) break;
        /* A generated token is in the context too, so it is remembered with the prompt: the next
           call's shared prefix has to describe everything the context holds. */
        if (h->kv != NULL && h->n_past < h->kv_cap) h->kv[h->n_past++] = tok;
        /* A stop sequence longer than one token can only be seen on the text. It is cut out of the
           reply as well as stopped, so the marker is never part of what the user reads. */
        for (int s = 0; s < stops.n_text; s++) {
            int sl = stops.text_len[s];
            if (sl > 0 && len >= (size_t) sl && memcmp(out + len - (size_t) sl, stops.text[s], (size_t) sl) == 0) {
                len -= (size_t) sl;
                stopped = 1;
                break;
            }
        }
        if (stopped) break;
    }
    llama_sampler_free(smpl);

    jbyteArray arr = (*env)->NewByteArray(env, (jsize) len);
    if (arr != NULL && len > 0) (*env)->SetByteArrayRegion(env, arr, 0, (jsize) len, (const jbyte *) out);
    free(out);
    return arr;
}

/* What the last generate cost: evaluated tokens, kept from the previous turn, trimmed, and the size
   of the context now. The screen divides the evaluated count by the measured time; nothing is
   estimated here. */
JNIEXPORT jintArray JNICALL
Java_com_builder_htmlapp_engine_LlamaNative_nativeStats(JNIEnv *env, jclass clazz, jlong ptr) {
    NovaLlama *h = (NovaLlama *)(intptr_t) ptr;
    if (h == NULL) return NULL;
    jint v[5];
    v[0] = h->last_eval;
    v[1] = h->last_keep;
    v[2] = h->last_trim;
    v[3] = h->n_past;
    v[4] = h->n_ctx;
    jintArray a = (*env)->NewIntArray(env, 5);
    if (a != NULL) (*env)->SetIntArrayRegion(env, a, 0, 5, v);
    return a;
}
