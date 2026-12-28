package app.campusconnect.wifi;

import android.content.Context;
import android.content.SharedPreferences;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;

import java.security.KeyStore;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

/** Saves the ID and password on this phone only, encrypted with a key held by Android Keystore. */
class Vault {
    private static final String KEY = "campus_connect_key";
    private final SharedPreferences prefs;

    Vault(Context c) {
        prefs = c.getSharedPreferences("vault", Context.MODE_PRIVATE);
    }

    boolean hasLogin() {
        return prefs.contains("user") && prefs.contains("pass");
    }

    void save(String user, String pass) throws Exception {
        prefs.edit().putString("user", encrypt(user)).putString("pass", encrypt(pass)).apply();
    }

    String user() throws Exception {
        return decrypt(prefs.getString("user", ""));
    }

    String pass() throws Exception {
        return decrypt(prefs.getString("pass", ""));
    }

    /** The Wi-Fi name is not secret, so it is stored as it is. */
    String wifiName() {
        return prefs.getString("wifi", "JioNet@NIT");
    }

    void saveWifiName(String name) {
        prefs.edit().putString("wifi", name).apply();
    }

    void clear() {
        prefs.edit().clear().apply();
    }

    private SecretKey key() throws Exception {
        KeyStore ks = KeyStore.getInstance("AndroidKeyStore");
        ks.load(null);
        if (ks.containsAlias(KEY)) return (SecretKey) ks.getKey(KEY, null);
        KeyGenerator g = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore");
        g.init(new KeyGenParameterSpec.Builder(KEY,
                KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .build());
        return g.generateKey();
    }

    private String encrypt(String plain) throws Exception {
        Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
        c.init(Cipher.ENCRYPT_MODE, key());
        byte[] data = c.doFinal(plain.getBytes("UTF-8"));
        return Base64.encodeToString(c.getIV(), Base64.NO_WRAP) + ":" + Base64.encodeToString(data, Base64.NO_WRAP);
    }

    private String decrypt(String saved) throws Exception {
        String[] p = saved.split(":");
        Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
        c.init(Cipher.DECRYPT_MODE, key(), new GCMParameterSpec(128, Base64.decode(p[0], Base64.NO_WRAP)));
        return new String(c.doFinal(Base64.decode(p[1], Base64.NO_WRAP)), "UTF-8");
    }
}
