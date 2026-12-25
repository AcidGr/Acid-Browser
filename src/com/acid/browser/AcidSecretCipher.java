package com.acid.browser;

import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;
import android.util.Log;

import java.nio.charset.StandardCharsets;
import java.security.InvalidKeyException;
import java.security.Key;
import java.security.KeyStore;
import java.security.KeyStoreException;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

/**
 * Hardware-backed Android Keystore (TEE AES-256-GCM) helper for encrypting credentials
 * persisted in {@code SharedPreferences}.
 *
 * <p>Stored format: {@code enc:v1:<Base64(12-byte IV || ciphertext+16-byte GCM tag)>}.
 * Legacy non-prefixed plaintext values are passed through by {@link #decrypt(String)} and
 * automatically upgraded in place by callers on load.
 */
public final class AcidSecretCipher {

    private static final String TAG = "AcidSecretCipher";

    public static final String PREFIX_V1 = "enc:v1:";
    private static final String KEYSTORE_PROVIDER = "AndroidKeyStore";
    private static final String KEY_ALIAS = "acid_secret_master_v1";
    private static final String TRANSFORMATION = "AES/GCM/NoPadding";
    private static final int GCM_IV_LEN = 12;
    private static final int GCM_TAG_BITS = 128;
    private static final int GCM_TAG_BYTES = 16;

    interface KeyProvider {
        SecretKey getOrCreateKey() throws Exception;
    }

    private static final KeyProvider DEFAULT_KEY_PROVIDER = new KeyProvider() {
        @Override
        public SecretKey getOrCreateKey() throws Exception {
            KeyStore ks = KeyStore.getInstance(KEYSTORE_PROVIDER);
            ks.load(null);
            if (ks.containsAlias(KEY_ALIAS)) {
                Key existing = ks.getKey(KEY_ALIAS, null);
                if (existing instanceof SecretKey) {
                    return (SecretKey) existing;
                }
                throw new KeyStoreException(
                    "Existing keystore alias '" + KEY_ALIAS + "' is unreadable or not a SecretKey; refusing to overwrite"
                );
            }
            KeyGenerator kg = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE_PROVIDER);
            KeyGenParameterSpec spec = new KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .setRandomizedEncryptionRequired(true)
                .build();
            kg.init(spec);
            return kg.generateKey();
        }
    };

    private static final Object LOCK = new Object();
    private static KeyProvider sKeyProvider = DEFAULT_KEY_PROVIDER;
    private static SecretKey sCachedKey = null;

    private AcidSecretCipher() {}

    static void setKeyProviderForTest(KeyProvider provider) {
        synchronized (LOCK) {
            sKeyProvider = provider != null ? provider : DEFAULT_KEY_PROVIDER;
            sCachedKey = null;
        }
    }

    static void resetForTest() {
        synchronized (LOCK) {
            sKeyProvider = DEFAULT_KEY_PROVIDER;
            sCachedKey = null;
        }
    }

    private static SecretKey getSecretKey() {
        synchronized (LOCK) {
            if (sCachedKey != null) {
                return sCachedKey;
            }
            try {
                SecretKey key = sKeyProvider.getOrCreateKey();
                sCachedKey = key;
                return key;
            } catch (Exception e) {
                Log.w(TAG, "Android Keystore unavailable; credentials will use safe fallback", e);
                return null;
            }
        }
    }

    private static void invalidateCachedKey() {
        synchronized (LOCK) {
            sCachedKey = null;
        }
    }

    public static boolean isEncrypted(String value) {
        return value != null && value.startsWith(PREFIX_V1);
    }

    public static boolean needsMigration(String stored) {
        return stored != null && !stored.isEmpty() && !isEncrypted(stored);
    }

    public static boolean isAvailable() {
        return getSecretKey() != null;
    }

    /**
     * Encrypts {@code plaintext} using Keystore AES-256-GCM with a randomized 12-byte IV.
     * Returns {@code ""} for null/empty inputs, returns {@code plaintext} unchanged if already
     * encrypted, and falls back gracefully to {@code plaintext} if Keystore is unavailable.
     */
    public static String encrypt(String plaintext) {
        if (plaintext == null || plaintext.isEmpty()) return "";
        if (isEncrypted(plaintext)) return plaintext;

        SecretKey key = getSecretKey();
        if (key == null) {
            Log.w(TAG, "Keystore key missing; keeping credential unencrypted");
            return plaintext;
        }
        try {
            Cipher cipher = Cipher.getInstance(TRANSFORMATION);
            cipher.init(Cipher.ENCRYPT_MODE, key);
            byte[] iv = cipher.getIV();
            if (iv == null || iv.length != GCM_IV_LEN) {
                Log.w(TAG, "Unexpected GCM IV length from Keystore");
                invalidateCachedKey();
                return plaintext;
            }
            byte[] ciphertext = cipher.doFinal(plaintext.getBytes(StandardCharsets.UTF_8));
            byte[] combined = new byte[GCM_IV_LEN + ciphertext.length];
            System.arraycopy(iv, 0, combined, 0, GCM_IV_LEN);
            System.arraycopy(ciphertext, 0, combined, GCM_IV_LEN, ciphertext.length);
            return PREFIX_V1 + Base64.encodeToString(combined, Base64.NO_WRAP);
        } catch (Exception e) {
            invalidateCachedKey();
            Log.w(TAG, "Failed to encrypt credential; keeping input unchanged", e);
            return plaintext;
        }
    }

    /**
     * Decrypts a stored credential. Legacy non-prefixed plaintext passes through unchanged;
     * malformed, tampered, or undecryptable {@code enc:v1:} payloads fail closed to {@code ""}.
     */
    public static String decrypt(String stored) {
        if (stored == null || stored.isEmpty()) return "";
        if (!isEncrypted(stored)) return stored;

        byte[] combined;
        try {
            combined = Base64.decode(stored.substring(PREFIX_V1.length()), Base64.NO_WRAP);
        } catch (Exception e) {
            Log.w(TAG, "Malformed Base64 credential payload", e);
            return "";
        }
        if (combined == null || combined.length < GCM_IV_LEN + GCM_TAG_BYTES) {
            Log.w(TAG, "Truncated encrypted credential payload");
            return "";
        }
        SecretKey key = getSecretKey();
        if (key == null) {
            Log.w(TAG, "Keystore key missing; unable to decrypt stored credential");
            return "";
        }
        try {
            Cipher cipher = Cipher.getInstance(TRANSFORMATION);
            GCMParameterSpec spec = new GCMParameterSpec(GCM_TAG_BITS, combined, 0, GCM_IV_LEN);
            cipher.init(Cipher.DECRYPT_MODE, key, spec);
            byte[] plain = cipher.doFinal(combined, GCM_IV_LEN, combined.length - GCM_IV_LEN);
            return new String(plain, StandardCharsets.UTF_8);
        } catch (Exception e) {
            if (e instanceof InvalidKeyException) {
                invalidateCachedKey();
            }
            Log.w(TAG, "Failed to decrypt credential; returning empty", e);
            return "";
        }
    }
}
