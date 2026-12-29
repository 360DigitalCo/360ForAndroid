package com.search360.app;

import android.util.Base64;

import org.json.JSONArray;

import java.security.KeyFactory;
import java.security.PublicKey;
import java.security.SecureRandom;
import java.security.spec.MGF1ParameterSpec;
import java.security.spec.X509EncodedKeySpec;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.OAEPParameterSpec;
import javax.crypto.spec.PSource;

/**
 * Sends in the website's e2ee2 format. Only the recipient's public key is needed.
 * The app never publishes a key of its own, because that would replace the website's key.
 */
final class MailCrypto {
    static PublicKey recipientKey(String address) throws Exception {
        JSONArray rows = Api.rest("GET", "user_pubkeys?select=pubkey&email=eq." + Http.enc(address) + "&limit=1", null, true);
        if (rows.length() == 0) return null;
        byte[] spki = Base64.decode(rows.getJSONObject(0).getString("pubkey"), Base64.DEFAULT);
        return KeyFactory.getInstance("RSA").generatePublic(new X509EncodedKeySpec(spki));
    }

    static String encrypt(String plain, PublicKey recipient) throws Exception {
        KeyGenerator generator = KeyGenerator.getInstance("AES");
        generator.init(256);
        SecretKey key = generator.generateKey();
        byte[] iv = new byte[12];
        new SecureRandom().nextBytes(iv);

        Cipher content = Cipher.getInstance("AES/GCM/NoPadding");
        content.init(Cipher.ENCRYPT_MODE, key, new GCMParameterSpec(128, iv));
        byte[] sealed = content.doFinal(plain.getBytes("UTF-8"));

        Cipher wrapper = Cipher.getInstance("RSA/ECB/OAEPPadding");
        wrapper.init(Cipher.ENCRYPT_MODE, recipient, new OAEPParameterSpec("SHA-256", "MGF1", MGF1ParameterSpec.SHA256, PSource.PSpecified.DEFAULT));
        byte[] wrapped = wrapper.doFinal(key.getEncoded());

        return "e2ee2:" + encode(wrapped) + ":" + encode(iv) + ":" + encode(sealed);
    }

    private static String encode(byte[] bytes) {
        return Base64.encodeToString(bytes, Base64.NO_WRAP);
    }
}
