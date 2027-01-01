// JNI shim for llama.cpp (MIT, https://github.com/ggml-org/llama.cpp, pinned in scripts/build-llama-android.sh).
// Glues the llama C API to com.builder.htmlapp.engine.LlamaNative. CPU only, no network.
/* sched_setaffinity, CPU_AND and CPU_COUNT sit behind _GNU_SOURCE on bionic, and it has to be
   defined before the first system header or the declarations are simply not there. */
#define _GNU_SOURCE 1
#include <jni.h>
#include <stdint.h>
#include <stdlib.h>
#include <string.h>
#include <stdio.h>
#include <errno.h>
#include <sched.h>
#include <android/log.h>
#include "llama.h"

#define TAG "NOVA_LLAMA"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, TAG, __VA_ARGS__)

/* How many stop sequences one call may carry. The Qwen3 template needs three. */
extern char * nova_apply_k2_chat_template(const struct llama_model *model,
                                              const char *system, const char *user,
                                              int32_t *output_len);

#define NOVA_MAX_STOP 8
/* Longest stop sequence kept for text matching, in bytes. */
#define NOVA_MAX_STOP_LEN 64

typedef struct {
    struct llama_model *model;
    struct llama_context *ctx;
    const struct llama_vocab *vocab;
    int n_ctx;
    int n_batch;
    /* The tokens this context has already evaluated. Kept so the next call can hold on to the part
       of the prompt that did not change instead of paying for it again. Owned here. */
    llama_token *kv;
    int n_past;
    int kv_cap;
    /* What the last call actually did, so the counter on the screen reports measured numbers. */
    int last_eval;
    int last_keep;
    int last_trim;
    /* The thread counts this engine was asked for, and the ones llama.cpp says it kept. The second
       pair is what makes the split checkable on the phone instead of assumed. */
    int want_decode;
    int want_batch;
    int engine_decode;
    int engine_batch;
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

/* ---- where the threads run ----------------------------------------------------------------
   Two numbers drive llama.cpp here, and on a phone they are not the same number: n_threads is the
   one-token decode, n_threads_batch is the prompt pass. Decoding a token is bound by memory
   bandwidth and stops paying past a few threads; the prompt pass still gains from more. Running both
   at the batch count is what made the decode slower than the chip allows.

   Placement is ours to do. llama.cpp's library path builds a throw-away worker pool inside every
   llama_decode (ggml_graph_compute creates it and frees it when the graph ends), and ggml asks for no
   affinity of its own: ggml_threadpool_params_default leaves cpumask all-zero, which ggml treats as
   "keep the inherited mask". A thread inherits the affinity of the thread that created it, so pinning
   the thread that calls llama_decode is what decides where the workers run. On a big.LITTLE phone
   that is the difference between the work spreading onto six little cores and it staying on the two
   performance ones. */

#define NOVA_MAX_CPU 32

static int nova_read_int(const char *path) {
    FILE *f = fopen(path, "r");
    if (f == NULL) return -1;
    int v = -1;
    if (fscanf(f, "%d", &v) != 1) v = -1;
    fclose(f);
    return v;
}

/* Fills *out with the cores at or above floor_value and returns how many it took. */
static int nova_fill_cores(cpu_set_t *out, const int *src, int seen, int floor_value) {
    CPU_ZERO(out);
    int count = 0;
    for (int i = 0; i < seen; i++) {
        if (src[i] > 0 && src[i] >= floor_value) { CPU_SET(i, out); count++; }
    }
    return count;
}

/* The performance cores, from the kernel's own numbers. Returns how many cores the mask holds; 0
   means the phone has one kind of core, or the topology could not be read, and nothing is pinned. */
static int nova_big_cores_compute(cpu_set_t *out) {
    int cap[NOVA_MAX_CPU], freq[NOVA_MAX_CPU];
    int seen = 0, with_cap = 0, with_freq = 0;
    for (int i = 0; i < NOVA_MAX_CPU; i++) {
        char path[128];
        snprintf(path, sizeof path, "/sys/devices/system/cpu/cpu%d/cpu_capacity", i);
        cap[i] = nova_read_int(path);
        snprintf(path, sizeof path, "/sys/devices/system/cpu/cpu%d/cpufreq/cpuinfo_max_freq", i);
        freq[i] = nova_read_int(path);
        if (cap[i] > 0 || freq[i] > 0) seen = i + 1;
        if (cap[i] > 0) with_cap++;
        if (freq[i] > 0) with_freq++;
    }
    if (seen == 0) return 0;

    /* cpu_capacity is the scheduler's own weight for the core and separates the clusters cleanly (a
       big core sits near 1024, a little one far below). Only trust it when every core reports one: a
       partial table would make the cores that stayed silent look like little ones. Frequencies are
       the fallback, and there the top value is taken exactly, because 1.7 against 2.0 GHz is a
       different cluster even though it is 85% of it. */
    const int *src;
    int exact;
    if (with_cap == seen) { src = cap; exact = 0; }
    else if (with_freq == seen) { src = freq; exact = 1; }
    else return 0;

    int top = 0;
    for (int i = 0; i < seen; i++) if (src[i] > top) top = src[i];
    if (top <= 0) return 0;

    int count = nova_fill_cores(out, src, seen, exact ? top : top / 2);
    if (count >= seen && !exact) {
        /* Halving did not separate anything (a middle cluster sits above the half), so take the top
           value instead of concluding the phone is flat. */
        count = nova_fill_cores(out, src, seen, top);
    }
    /* One kind of core means there is nothing to choose between, and one core is not a cluster:
       four decode threads on a single CPU would be worse than leaving the phone alone. */
    if (count < 2 || count >= seen) return 0;
    return count;
}

/* Read once: the topology does not change while the process runs, and this sits on the decode path,
   which runs once per token. */
static int nova_big_cores(cpu_set_t *out) {
    static cpu_set_t cached;
    static int cached_n = -1;
    if (cached_n < 0) {
        cached_n = nova_big_cores_compute(&cached);
        LOGI("cpu topology: %d performance core(s)", cached_n);
    }
    if (cached_n <= 0) return 0;
    *out = cached;
    return cached_n;
}

static int g_pin_reported = 0;
static int g_unpin_reported = 0;

/* Pins the calling thread to the performance cores and keeps what it replaced in *saved. Returns the
   mask it set; 0 when it set nothing, and then there is nothing to restore. */
static unsigned long nova_pin_here(cpu_set_t *saved, int *cores) {
    cpu_set_t want, allowed;
    *cores = 0;
    if (sched_getaffinity(0, sizeof allowed, &allowed) != 0) return 0;
    if (nova_big_cores(&want) < 2) {
        if (!g_pin_reported) { g_pin_reported = 1; LOGI("cpu pin skipped: no separate performance cluster"); }
        return 0;
    }
    /* The cgroup's own set is the ceiling: a pin may narrow it and never widen it. */
    CPU_AND(&want, &want, &allowed);
    if (CPU_COUNT(&want) < 2) return 0;
    if (sched_setaffinity(0, sizeof want, &want) != 0) {
        if (!g_pin_reported) { g_pin_reported = 1; LOGI("cpu pin refused: errno=%d", errno); }
        return 0;
    }
    *saved = allowed;
    *cores = CPU_COUNT(&want);
    unsigned long bits = 0;
    for (int i = 0; i < (int) (8 * sizeof(bits)) && i < CPU_SETSIZE; i++) {
        if (CPU_ISSET(i, &want)) bits |= (1UL << i);
    }
    if (!g_pin_reported) { g_pin_reported = 1; LOGI("decode pinned to %d core(s) mask=0x%lx", *cores, bits); }
    return bits;
}

static void nova_unpin(const cpu_set_t *saved) {
    if (sched_setaffinity(0, sizeof *saved, saved) != 0 && !g_unpin_reported) {
        g_unpin_reported = 1;
        LOGI("cpu unpin failed: errno=%d", errno);
    }
}

/* Every decode on this build makes its own workers, so the pin belongs here rather than at one call
   site: this covers the prompt pass and the token loop with one wrapper. */
static int nova_decode_pinned(struct llama_context *ctx, struct llama_batch batch) {
    cpu_set_t saved;
    int cores = 0;
    nova_pin_here(&saved, &cores);
    int rc = llama_decode(ctx, batch);
    if (cores > 0) nova_unpin(&saved);
    return rc;
}

JNIEXPORT jlong JNICALL
Java_com_builder_htmlapp_engine_LlamaNative_nativeInit(JNIEnv *env, jclass clazz, jstring model_path, jint n_ctx,
        jint threads_decode, jint threads_batch) {
    if (model_path == NULL) return 0;
    const char *path = (*env)->GetStringUTFChars(env, model_path, NULL);
    if (path == NULL) return 0;
    llama_backend_init();
    struct llama_model_params mp = llama_model_default_params();
    mp.n_gpu_layers = 0;
    // Weights stay file-backed and evictable: the 1.1 GB model must never become a heap copy.
    // mmap is llama.cpp's default; it is set here explicitly so the build cannot drift to a load
    // that copies the tensors into anonymous memory on a phone that cannot spare it.
    /* At the pinned llama.cpp (616c931e) the two booleans are gone: loading is an enum, and mlock
       is a capability query. MMAP keeps exactly what the comment above asks for - file-backed,
       evictable, never copied into anonymous memory - and never asks for mlock. */
    mp.load_mode = LLAMA_LOAD_MODE_MMAP;
    struct llama_model *model = llama_model_load_from_file(path, mp);
    (*env)->ReleaseStringUTFChars(env, model_path, path);
    if (model == NULL) { LOGI("model load failed"); return 0; }
    struct llama_context_params cp = llama_context_default_params();
    cp.n_ctx = (uint32_t) n_ctx;
    cp.n_batch = 512;
    /* Two counts, two fields. The decode count is the one the reply speed follows. */
    cp.n_threads = threads_decode;
    cp.n_threads_batch = threads_batch;
    struct llama_context *ctx = llama_init_from_model(model, cp);
    if (ctx == NULL) { llama_model_free(model); LOGI("context init failed"); return 0; }
    NovaLlama *h = (NovaLlama *) calloc(1, sizeof(NovaLlama));
    if (h == NULL) { llama_free(ctx); llama_model_free(model); return 0; }
    h->model = model;
    h->ctx = ctx;
    h->vocab = llama_model_get_vocab(model);
    h->n_ctx = n_ctx;
    h->n_batch = 512;
    h->want_decode = threads_decode;
    h->want_batch = threads_batch;
    /* What llama.cpp kept, not what it was asked for: this is the line a run on the phone is checked
       against, and the same numbers come back through nativeThreadReport. */
    h->engine_decode = llama_n_threads(ctx);
    h->engine_batch = llama_n_threads_batch(ctx);
    LOGI("model loaded n_ctx=%d threads decode=%d batch=%d (engine %d/%d)", n_ctx, threads_decode,
         threads_batch, h->engine_decode, h->engine_batch);
    if (h->engine_decode != threads_decode || h->engine_batch != threads_batch) {
        LOGI("engine kept different thread counts than it was given");
    }
    return (jlong)(intptr_t) h;
}

/*
 * Format a system/user turn with the chat template stored in this GGUF. The native API applies
 * llama.cpp's supported template set; a missing/unsupported template returns NULL so Kotlin can
 * fall back only for a model family whose template is explicitly known (Qwen3).
 */
JNIEXPORT jbyteArray JNICALL
Java_com_builder_htmlapp_engine_LlamaNative_nativeApplyChatTemplate(JNIEnv *env, jclass clazz,
        jlong ptr, jstring system, jstring user) {
    NovaLlama *h = (NovaLlama *)(intptr_t) ptr;
    if (h == NULL || user == NULL) return NULL;

    const char *tmpl = llama_model_chat_template(h->model, NULL);
    if (tmpl == NULL || tmpl[0] == '\0') return NULL;

    const char *sys_text = system == NULL ? "" : (*env)->GetStringUTFChars(env, system, NULL);
    if (system != NULL && sys_text == NULL) return NULL;
    const char *user_text = (*env)->GetStringUTFChars(env, user, NULL);
    if (user_text == NULL) {
        if (system != NULL) (*env)->ReleaseStringUTFChars(env, system, sys_text);
        return NULL;
    }

    /* K2 Horizon's embedded template is Jinja, not one of llama_chat_apply_template's
       built-in formats. Route only K2 templates through llama-common's Jinja runtime;
       preserve the established C formatter for every other model family. */
    if (strstr(tmpl, "<|ifm|im_start|>") != NULL) {
        int32_t formatted_len = 0;
        char *formatted = nova_apply_k2_chat_template(h->model, sys_text, user_text, &formatted_len);
        (*env)->ReleaseStringUTFChars(env, user, user_text);
        if (system != NULL) (*env)->ReleaseStringUTFChars(env, system, sys_text);
        if (formatted == NULL || formatted_len <= 0 || formatted_len > 1024 * 1024) {
            free(formatted);
            return NULL;
        }
        jbyteArray result = (*env)->NewByteArray(env, (jsize) formatted_len);
        if (result != NULL) (*env)->SetByteArrayRegion(env, result, 0, (jsize) formatted_len,
                                                        (const jbyte *) formatted);
        free(formatted);
        return result;
    }

    llama_chat_message messages[2];
    messages[0].role = "system";
    messages[0].content = sys_text;
    messages[1].role = "user";
    messages[1].content = user_text;

    int32_t needed = llama_chat_apply_template(tmpl, messages, 2, true, NULL, 0);
    if (needed <= 0 || needed > 1024 * 1024) {
        (*env)->ReleaseStringUTFChars(env, user, user_text);
        if (system != NULL) (*env)->ReleaseStringUTFChars(env, system, sys_text);
        return NULL;
    }

    char *formatted = (char *) malloc((size_t) needed + 1);
    if (formatted == NULL) {
        (*env)->ReleaseStringUTFChars(env, user, user_text);
        if (system != NULL) (*env)->ReleaseStringUTFChars(env, system, sys_text);
        return NULL;
    }
    int32_t written = llama_chat_apply_template(tmpl, messages, 2, true, formatted, needed + 1);
    (*env)->ReleaseStringUTFChars(env, user, user_text);
    if (system != NULL) (*env)->ReleaseStringUTFChars(env, system, sys_text);

    if (written < 0 || written > needed) {
        free(formatted);
        return NULL;
    }
    jbyteArray result = (*env)->NewByteArray(env, (jsize) written);
    if (result != NULL && written > 0) {
        (*env)->SetByteArrayRegion(env, result, 0, (jsize) written, (const jbyte *) formatted);
    }
    free(formatted);
    return result;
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

/* بث التوكنز. قبل كده النداء ده كان بيقعد جوّه الحلقة ومايرجّعش أي حاجة غير في الآخر، فالشات
   كان بيعد الثواني على الفاضي ومش عارف إذا كان الموديل بيكتب ولا لسه بيحمّل. الـKotlin بقى
   بياخد النص اللي وصل لحد دلوقتي + عدد التوكنز كل شوية توكنز، وjobPoll بيرجّعهم للصفحة.
   النداء كله جوّه try: أي مشكلة في الـJNI هنا مالهاش لازمة توقف التوليد نفسه. */
static jclass g_progress_cls = NULL;
static jmethodID g_progress_mid = NULL;
static int g_progress_checked = 0;

/* يسأل الكوتلن: هل صاحب الطلب لغى؟ بيترجع 1 لو أيوه. الاستدعاء كل أربع توكنز، مش كل توكن. */
static int nova_cancel_requested(JNIEnv *env) {
    jclass cls = (*env)->FindClass(env, "com/builder/htmlapp/engine/LlamaNative");
    if (cls == NULL) { (*env)->ExceptionClear(env); return 0; }
    jmethodID mid = (*env)->GetStaticMethodID(env, cls, "cancelRequested", "()Z");
    if (mid == NULL) { (*env)->ExceptionClear(env); (*env)->DeleteLocalRef(env, cls); return 0; }
    jboolean yes = (*env)->CallStaticBooleanMethod(env, cls, mid);
    if ((*env)->ExceptionCheck(env)) { (*env)->ExceptionClear(env); yes = JNI_FALSE; }
    (*env)->DeleteLocalRef(env, cls);
    return yes == JNI_TRUE ? 1 : 0;
}

static void nova_emit_progress(JNIEnv *env, const char *buf, size_t len, int tokens) {
    if (!g_progress_checked) {
        g_progress_checked = 1;
        jclass cls = (*env)->FindClass(env, "com/builder/htmlapp/engine/LlamaNative");
        if (cls == NULL) { (*env)->ExceptionClear(env); return; }
        g_progress_cls = (jclass) (*env)->NewGlobalRef(env, cls);
        (*env)->DeleteLocalRef(env, cls);
        if (g_progress_cls == NULL) return;
        g_progress_mid = (*env)->GetStaticMethodID(env, g_progress_cls, "onToken", "([BI)V");
        if (g_progress_mid == NULL) { (*env)->ExceptionClear(env); return; }
    }
    if (g_progress_mid == NULL) return;
    jbyteArray arr = (*env)->NewByteArray(env, (jsize) len);
    if (arr == NULL) { (*env)->ExceptionClear(env); return; }
    if (len > 0) (*env)->SetByteArrayRegion(env, arr, 0, (jsize) len, (const jbyte *) buf);
    (*env)->CallStaticVoidMethod(env, g_progress_cls, g_progress_mid, arr, (jint) tokens);
    (*env)->DeleteLocalRef(env, arr);
    if ((*env)->ExceptionCheck(env)) (*env)->ExceptionClear(env);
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
        if (nova_decode_pinned(h->ctx, llama_batch_get_one(toks + i, cnt)) != 0) {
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
    int produced = 0;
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
        if (nova_decode_pinned(h->ctx, llama_batch_get_one(&tok, 1)) != 0) break;
        produced++;
        /* كل أربع توكنز: نداء JNI لكل توكن بيضيف شغل على الخيط اللي بيولّد، وأربعة كفاية
           عشان الشات يحس إن فيه كتابة بتحصل. */
        if ((produced & 3) == 0) {
            nova_emit_progress(env, out, len, produced);
            /* الإلغاء بيوصل هنا: المهلة على الكوتلن مالهاش سلطة على نداء JNI متزامن، فالحلقة
               لازم تسأل بنفسها كل أربع توكنز وترجع. */
            if (nova_cancel_requested(env)) break;
        }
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
    /* آخر نداء: الرقم النهائي والنص النهائي، عشان العدّاد مايفضلش على آخر مضاعف لأربعة. */
    if (produced > 0) nova_emit_progress(env, out, len, produced);

    jbyteArray arr = (*env)->NewByteArray(env, (jsize) len);
    if (arr != NULL && len > 0) (*env)->SetByteArrayRegion(env, arr, 0, (jsize) len, (const jbyte *) out);
    free(out);
    return arr;
}

/* What the engine is actually running with, read back from the context rather than from what the
   caller asked for: {decode, batch, askedDecode, askedBatch, nCtx, nBatch}. This is what makes the
   thread split measurable on a phone: the values above are what llama.cpp stored. */
JNIEXPORT jintArray JNICALL
Java_com_builder_htmlapp_engine_LlamaNative_nativeThreadReport(JNIEnv *env, jclass clazz, jlong ptr) {
    NovaLlama *h = (NovaLlama *)(intptr_t) ptr;
    if (h == NULL) return NULL;
    jint v[6];
    v[0] = llama_n_threads(h->ctx);
    v[1] = llama_n_threads_batch(h->ctx);
    v[2] = h->want_decode;
    v[3] = h->want_batch;
    v[4] = (jint) llama_n_ctx(h->ctx);
    v[5] = (jint) llama_n_batch(h->ctx);
    jintArray a = (*env)->NewIntArray(env, 6);
    if (a != NULL) (*env)->SetIntArrayRegion(env, a, 0, 6, v);
    return a;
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
