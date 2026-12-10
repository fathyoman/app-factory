// JNI shim for llama.cpp (MIT, https://github.com/ggml-org/llama.cpp, pinned in scripts/build-llama-android.sh).
// Glues the llama C API to com.builder.htmlapp.engine.LlamaNative. CPU only, no network.
#include <jni.h>
#include <stdint.h>
#include <stdlib.h>
#include <string.h>
#include <android/log.h>
#include "llama.h"

#define TAG "NOVA_LLAMA"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, TAG, __VA_ARGS__)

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
} NovaLlama;

JNIEXPORT jlong JNICALL
Java_com_builder_htmlapp_engine_LlamaNative_nativeInit(JNIEnv *env, jclass clazz, jstring model_path, jint n_ctx, jint threads) {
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
    LOGI("model loaded n_ctx=%d threads=%d", n_ctx, threads);
    return (jlong)(intptr_t) h;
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

// Greedy decoding. Returns UTF-8 bytes (decoded safely on the Kotlin side), or NULL on failure.
JNIEXPORT jbyteArray JNICALL
Java_com_builder_htmlapp_engine_LlamaNative_nativeGenerate(JNIEnv *env, jclass clazz, jlong ptr, jstring prompt, jint max_tokens) {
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
    free(toks);

    struct llama_sampler *smpl = llama_sampler_chain_init(llama_sampler_chain_default_params());
    llama_sampler_chain_add(smpl, llama_sampler_init_greedy());

    size_t cap = (size_t) max_tokens * 16 + 64;
    char *out = (char *) malloc(cap);
    if (out == NULL) { llama_sampler_free(smpl); return NULL; }
    size_t len = 0;
    for (int i = 0; i < max_tokens; i++) {
        llama_token tok = llama_sampler_sample(smpl, h->ctx, -1);
        if (llama_vocab_is_eog(h->vocab, tok)) break;
        char piece[256];
        int pl = llama_token_to_piece(h->vocab, tok, piece, (int) sizeof(piece), 0, false);
        if (pl < 0 || len + (size_t) pl >= cap) break;
        memcpy(out + len, piece, (size_t) pl);
        len += (size_t) pl;
        if (llama_decode(h->ctx, llama_batch_get_one(&tok, 1)) != 0) break;
        /* A generated token is in the context too, so it is remembered with the prompt: the next
           call's shared prefix has to describe everything the context holds. */
        if (h->kv != NULL && h->n_past < h->kv_cap) h->kv[h->n_past++] = tok;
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
