package com.search360.app;

import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;

import org.json.JSONObject;

import java.security.KeyFactory;
import java.security.KeyStore;
import java.security.PrivateKey;
import java.security.spec.MGF1ParameterSpec;
import java.security.spec.PKCS8EncodedKeySpec;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.Mac;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.OAEPParameterSpec;
import javax.crypto.spec.PSource;
import javax.crypto.spec.SecretKeySpec;

/** The website's private key, imported from its passphrase file, and the decryption that needs it. */
final class MailKey {
    private static final String ALIAS = "mail360Key";
    private static PrivateKey cached;
    private static String cachedFor = "";

    private static String slot() {
        return "mailKey:" + Auth.userId;
    }

    static boolean present() {
        return !Store.get(slot(), "").isEmpty();
    }

    static void forget() {
        Store.remove(slot());
        cached = null;
    }

    static void importFile(String json, char[] passphrase) throws Exception {
        JSONObject file = new JSONObject(json);
        if (!"360mail-key".equals(file.optString("format"))) {
            throw new IllegalArgumentException("That is not a 360 Mail key file.");
        }
        byte[] wrapping = pbkdf2(passphrase, decode(file.getString("salt")), file.getInt("iterations"));
        byte[] pkcs8;
        try {
            pkcs8 = gcm(Cipher.DECRYPT_MODE, new SecretKeySpec(wrapping, "AES"), decode(file.getString("iv")), decode(file.getString("data")));
        } catch (javax.crypto.AEADBadTagException wrong) {
            throw new IllegalArgumentException("Wrong passphrase.");
        }
        PrivateKey key = parse(pkcs8);
        Cipher sealer = Cipher.getInstance("AES/GCM/NoPadding");
        sealer.init(Cipher.ENCRYPT_MODE, deviceKey());
        byte[] sealed = sealer.doFinal(pkcs8);
        Store.put(slot(), encode(sealer.getIV()) + ":" + encode(sealed));
        cached = key;
        cachedFor = Auth.userId;
    }

    /** Replaces encrypted fields with plain text where this device can read them. */
    static void open(JSONObject mail) {
        String[] fields = {"subject", "body_html", "body_text"};
        String[] plain = new String[fields.length];
        boolean changed = false;
        try {
            for (int i = 0; i < fields.length; i++) {
                String value = mail.optString(fields[i], "");
                if (value.startsWith("e2ee2:") && present()) {
                    plain[i] = decrypt(value);
                    changed = true;
                } else if (value.startsWith("e2ee:")) {
                    plain[i] = decryptLegacy(value);
                    changed = true;
                }
            }
            if (!changed) {
                return;
            }
            for (int i = 0; i < fields.length; i++) {
                if (plain[i] != null) {
                    mail.put(fields[i], plain[i]);
                }
            }
            mail.put("_decrypted", true);
        } catch (Exception unreadable) {
            // Sent to another key: the message stays marked as encrypted.
        }
    }

    private static String decrypt(String packed) throws Exception {
        String[] parts = packed.split(":");
        Cipher unwrap = Cipher.getInstance("RSA/ECB/OAEPPadding");
        unwrap.init(Cipher.DECRYPT_MODE, privateKey(), new OAEPParameterSpec("SHA-256", "MGF1", MGF1ParameterSpec.SHA256, PSource.PSpecified.DEFAULT));
        byte[] content = unwrap.doFinal(decode(parts[1]));
        return new String(gcm(Cipher.DECRYPT_MODE, new SecretKeySpec(content, "AES"), decode(parts[2]), decode(parts[3])), "UTF-8");
    }

    /** The website's first format derived its key from the account id with HKDF. */
    private static String decryptLegacy(String packed) throws Exception {
        String[] parts = packed.split(":");
        byte[] extracted = hmac("360-mail-e2ee-v1".getBytes("UTF-8"), Auth.userId.getBytes("UTF-8"));
        byte[] expanded = hmac(extracted, new byte[]{1});
        return new String(gcm(Cipher.DECRYPT_MODE, new SecretKeySpec(expanded, "AES"), decode(parts[1]), decode(parts[2])), "UTF-8");
    }

    private static synchronized PrivateKey privateKey() throws Exception {
        if (cached != null && cachedFor.equals(Auth.userId)) {
            return cached;
        }
        String[] parts = Store.get(slot(), "").split(":");
        cached = parse(gcm(Cipher.DECRYPT_MODE, deviceKey(), decode(parts[0]), decode(parts[1])));
        cachedFor = Auth.userId;
        return cached;
    }

    private static PrivateKey parse(byte[] pkcs8) throws Exception {
        return KeyFactory.getInstance("RSA").generatePrivate(new PKCS8EncodedKeySpec(pkcs8));
    }

    private static SecretKey deviceKey() throws Exception {
        KeyStore store = KeyStore.getInstance("AndroidKeyStore");
        store.load(null);
        if (!store.containsAlias(ALIAS)) {
            KeyGenerator generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore");
            generator.init(new KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .build());
            generator.generateKey();
        }
        return (SecretKey) store.getKey(ALIAS, null);
    }

    private static byte[] gcm(int mode, SecretKey key, byte[] iv, byte[] data) throws Exception {
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(mode, key, new GCMParameterSpec(128, iv));
        return cipher.doFinal(data);
    }

    private static byte[] hmac(byte[] key, byte[] data) throws Exception {
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(key, "HmacSHA256"));
        return mac.doFinal(data);
    }

    /** One 32 byte block. PBKDF2WithHmacSHA256 only exists from API 26 and the app supports 24. */
    static byte[] pbkdf2(char[] passphrase, byte[] salt, int iterations) throws Exception {
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(new String(passphrase).getBytes("UTF-8"), "HmacSHA256"));
        mac.update(salt);
        byte[] step = mac.doFinal(new byte[]{0, 0, 0, 1});
        byte[] result = step.clone();
        for (int i = 1; i < iterations; i++) {
            step = mac.doFinal(step);
            for (int j = 0; j < result.length; j++) {
                result[j] ^= step[j];
            }
        }
        return result;
    }

    private static byte[] decode(String text) {
        return Base64.decode(text, Base64.DEFAULT);
    }

    private static String encode(byte[] bytes) {
        return Base64.encodeToString(bytes, Base64.NO_WRAP);
    }
}
