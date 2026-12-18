package io.github.abdurazaaqmohammed.agent;

import android.content.Context;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;

import java.nio.charset.StandardCharsets;
import java.security.KeyStore;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

/**
 * The API key, encrypted with a key that never leaves the Android Keystore.
 *
 * <p>What is stored in preferences is {@code v1:} followed by base64 of the IV and the ciphertext.
 * The AES key is generated once inside the Keystore under {@link #ALIAS} and cannot be read back,
 * exported or printed, so a backup of the preferences file is not a backup of the key.</p>
 *
 * <p>Two deliberate behaviours: a value that is not in the {@code v1:} form is treated as a key from
 * an older build and returned unchanged, so an existing install keeps working; and if the Keystore
 * refuses (some devices and some managed profiles do), {@link #encrypt} returns null and the caller
 * stores what it has rather than breaking the user's setup. The app never claims more than that.</p>
 */
public final class AgentKeys {

    private static final String PROVIDER = "AndroidKeyStore";
    private static final String ALIAS = "studio_agent_key";
    private static final String TRANSFORM = "AES/GCM/NoPadding";
    private static final String PREFIX = "v1:";
    private static final int TAG_BITS = 128;

    private AgentKeys() {
    }

    /** True when this value was written by {@link #encrypt}. */
    public static boolean isEncrypted(String stored) {
        return stored != null && stored.startsWith(PREFIX);
    }

    /** Encrypts a key, or returns null when the Keystore is not usable on this device. */
    public static String encrypt(Context context, String plain) {
        if (context == null || plain == null || plain.isEmpty()) return null;
        try {
            Cipher cipher = Cipher.getInstance(TRANSFORM);
            cipher.init(Cipher.ENCRYPT_MODE, secretKey());
            byte[] iv = cipher.getIV();
            byte[] body = cipher.doFinal(plain.getBytes(StandardCharsets.UTF_8));
            byte[] out = new byte[iv.length + body.length];
            System.arraycopy(iv, 0, out, 0, iv.length);
            System.arraycopy(body, 0, out, iv.length, body.length);
            return PREFIX + Base64.encodeToString(out, Base64.NO_WRAP);
        } catch (Throwable error) {
            return null;
        }
    }

    /**
     * The plain key. A value written by an older build is returned as it is; an encrypted value that
     * cannot be opened returns an empty string, because sending ciphertext to a provider would look
     * like a rejected key and waste the user's time.
     */
    public static String decrypt(Context context, String stored) {
        if (stored == null || stored.isEmpty()) return "";
        if (!isEncrypted(stored)) return stored;
        if (context == null) return "";
        try {
            byte[] all = Base64.decode(stored.substring(PREFIX.length()), Base64.NO_WRAP);
            int ivLength = 12;
            byte[] iv = new byte[ivLength];
            byte[] body = new byte[all.length - ivLength];
            System.arraycopy(all, 0, iv, 0, ivLength);
            System.arraycopy(all, ivLength, body, 0, body.length);
            Cipher cipher = Cipher.getInstance(TRANSFORM);
            cipher.init(Cipher.DECRYPT_MODE, secretKey(), new GCMParameterSpec(TAG_BITS, iv));
            return new String(cipher.doFinal(body), StandardCharsets.UTF_8);
        } catch (Throwable error) {
            return "";
        }
    }

    private static SecretKey secretKey() throws Exception {
        KeyStore keyStore = KeyStore.getInstance(PROVIDER);
        keyStore.load(null);
        if (keyStore.containsAlias(ALIAS)) {
            java.security.Key existing = keyStore.getKey(ALIAS, null);
            if (existing instanceof SecretKey) return (SecretKey) existing;
        }
        KeyGenerator generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, PROVIDER);
        generator.init(new KeyGenParameterSpec.Builder(ALIAS,
                KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build());
        return generator.generateKey();
    }
}
