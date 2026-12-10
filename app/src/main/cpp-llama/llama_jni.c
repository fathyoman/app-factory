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

    llama_memory_clear(llama_get_memory(h->ctx), true);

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

    for (int i = 0; i < n; i += h->n_batch) {
        int cnt = n - i < h->n_batch ? n - i : h->n_batch;
        if (llama_decode(h->ctx, llama_batch_get_one(toks + i, cnt)) != 0) {
            LOGI("prompt decode failed");
            free(toks);
            return NULL;
        }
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
    }
    llama_sampler_free(smpl);

    jbyteArray arr = (*env)->NewByteArray(env, (jsize) len);
    if (arr != NULL && len > 0) (*env)->SetByteArrayRegion(env, arr, 0, (jsize) len, (const jbyte *) out);
    free(out);
    return arr;
}
