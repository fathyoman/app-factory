package com.builder.htmlapp;

import android.content.Context;
import android.content.SharedPreferences;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;

import com.builder.htmlapp.engine.MemoryCommand;
import com.builder.htmlapp.engine.PersonalMemory;
import com.builder.htmlapp.engine.PersonalMemoryStore;

import java.io.File;
import java.security.KeyStore;
import java.security.SecureRandom;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

/**
 * Glue for /memory on the phone. The memory file is encrypted (AES-256-GCM). Its 32-byte key is random,
 * wrapped by a non-exportable Android Keystore key, and the wrapped copy lives in app-private prefs.
 * If the key cannot be read, memory is disabled and nothing is written. A damaged file or a different
 * key is never overwritten. Android auto-backup may copy the file without the Keystore key; a restored
 * file then cannot be decrypted and is left untouched.
 * Compiled in CI; the Keystore part is not exercised by unit tests and is not tested on a phone yet.
 */
public final class NovaMemory {
    private static final String ALIAS = "nova_mem_wrap";
    private static final PersonalMemory MEM = new PersonalMemory();
    private static boolean loaded = false;

    private NovaMemory() {}

    public static synchronized String handle(Context ctx, String arg) {
        byte[] key = key(ctx);
        if (key == null) return "مفيش مفتاح تشفير على الجهاز ده. الذاكرة متوقفة.";
        File f = new File(ctx.getFilesDir(), "nova-memory.enc");
        if (!loaded) {
            if (!PersonalMemoryStore.INSTANCE.load(MEM, f, key)) {
                return "ملف الذاكرة تالف أو المفتاح مختلف. ما غيرتش حاجة.";
            }
            loaded = true;
        }
        String out = MemoryCommand.INSTANCE.handle(arg, MEM);
        if (!PersonalMemoryStore.INSTANCE.save(MEM, f, key)) return out + "\n(مقدرتش أحفظ الملف)";
        return out;
    }

    /**
     * The facts themselves, for the native memory screen. Same file and same key as [handle], so
     * what the screen shows is exactly what the next prompt will read. Empty when the key cannot be
     * read — callers must ask [available] to tell "memory is off" from "nothing saved yet".
     */
    public static synchronized java.util.List<PersonalMemory.Entry> entries(Context ctx) {
        byte[] key = key(ctx);
        if (key == null) return java.util.Collections.emptyList();
        File f = new File(ctx.getFilesDir(), "nova-memory.enc");
        if (!loaded) {
            if (!PersonalMemoryStore.INSTANCE.load(MEM, f, key)) return java.util.Collections.emptyList();
            loaded = true;
        }
        return MEM.list();
    }

    /** true = the encryption key is on this device, so memory can be read and written. */
    public static synchronized boolean available(Context ctx) {
        return key(ctx) != null;
    }

    /**
     * The bounded prompt block for this phone's memory, or "" when memory is unavailable.
     * Reads the same encrypted file every time, so a delete or a clear takes effect on the very
     * next prompt: nothing is cached past the store's own in-memory copy, which those two mutate.
     */
    public static synchronized String promptContext(Context ctx) {
        byte[] key = key(ctx);
        if (key == null) return "";
        File f = new File(ctx.getFilesDir(), "nova-memory.enc");
        if (!loaded) {
            if (!PersonalMemoryStore.INSTANCE.load(MEM, f, key)) return "";
            loaded = true;
        }
        // 600 chars: the default in PersonalMemory.promptContext, spelled out because Java sees no default.
        return MEM.promptContext(600);
    }

    private static byte[] key(Context ctx) {
        try {
            KeyStore ks = KeyStore.getInstance("AndroidKeyStore");
            ks.load(null);
            if (!ks.containsAlias(ALIAS)) {
                KeyGenerator kg = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore");
                kg.init(new KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                        .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                        .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                        .setKeySize(256).build());
                kg.generateKey();
            }
            SecretKey wrap = (SecretKey) ks.getKey(ALIAS, null);
            SharedPreferences sp = ctx.getSharedPreferences("nova_memkey", Context.MODE_PRIVATE);
            String stored = sp.getString("k", null);
            Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
            if (stored == null) {
                byte[] raw = new byte[32];
                new SecureRandom().nextBytes(raw);
                c.init(Cipher.ENCRYPT_MODE, wrap);
                byte[] iv = c.getIV();
                byte[] ct = c.doFinal(raw);
                sp.edit().putString("k", Base64.encodeToString(iv, Base64.NO_WRAP) + ":" + Base64.encodeToString(ct, Base64.NO_WRAP)).apply();
                return raw;
            }
            String[] parts = stored.split(":");
            c.init(Cipher.DECRYPT_MODE, wrap, new GCMParameterSpec(128, Base64.decode(parts[0], Base64.NO_WRAP)));
            return c.doFinal(Base64.decode(parts[1], Base64.NO_WRAP));
        } catch (Exception e) {
            return null;
        }
    }
}
