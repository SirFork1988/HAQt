package org.haqt.android;

import android.content.Context;
import android.content.SharedPreferences;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;
import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import java.util.Arrays;
import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;
import org.json.JSONObject;

final class SecureStore {
    private final String scope;
    private final String alias;
    final SharedPreferences settings;
    SecureStore(Context ctx) { this(ctx,"ha"); }
    SecureStore(Context ctx,String scope) {
        if(!"ha".equals(scope)&&!"ma".equals(scope))throw new IllegalArgumentException();
        this.scope=scope; this.alias="ha".equals(scope)?"haqt.connection.v1":"haqt.connection.v1.ma";
        settings=ctx.getSharedPreferences("haqt-device",Context.MODE_PRIVATE);
    }
    private String storeKey(String k) { return "ha".equals(scope)?k:"ma_"+k; }
    // These booleans are only user preferences. The separately encrypted
    // connection and SDK identity remain the only credentials. Changing or
    // forgetting the connection clears the preference in the same edit.
    private static final String LOCAL_ENABLED="ma_local_playback_enabled",LOCAL_SELECTED="ma_local_playback_selected";
    boolean rememberedLocalPlayback(){
        return "ma".equals(scope)&&settings.contains(storeKey("connection_ciphertext"))&&
            settings.contains(storeKey("connection_iv"))&&settings.getBoolean(LOCAL_ENABLED,false);
    }
    boolean rememberedLocalSelection(){return rememberedLocalPlayback()&&settings.getBoolean(LOCAL_SELECTED,false);}
    boolean rememberLocalPlayback(boolean selected){
        if(!"ma".equals(scope)||!settings.contains(storeKey("connection_ciphertext"))||!settings.contains(storeKey("connection_iv")))return false;
        return settings.edit().putBoolean(LOCAL_ENABLED,true).putBoolean(LOCAL_SELECTED,selected).commit();
    }
    void rememberLocalSelection(boolean selected){
        if(rememberedLocalPlayback())settings.edit().putBoolean(LOCAL_SELECTED,selected).commit();
    }
    private SharedPreferences.Editor clearLocalPlayback(SharedPreferences.Editor edit){
        return "ma".equals(scope)?edit.remove(LOCAL_ENABLED).remove(LOCAL_SELECTED):edit;
    }
    void clearLocalPlayback(){if("ma".equals(scope))clearLocalPlayback(settings.edit()).commit();}
    private SecretKey key(boolean create) throws Exception {
        KeyStore ks=KeyStore.getInstance("AndroidKeyStore");ks.load(null);
        if (!ks.containsAlias(alias) && create) {
            KeyGenerator g=KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES,"AndroidKeyStore");
            g.init(new KeyGenParameterSpec.Builder(alias,KeyProperties.PURPOSE_ENCRYPT|KeyProperties.PURPOSE_DECRYPT)
                .setKeySize(256).setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).setRandomizedEncryptionRequired(true).build());
            g.generateKey();
        }
        return (SecretKey)ks.getKey(alias,null);
    }
    void save(String origin,String token) throws Exception {
        Cipher c=Cipher.getInstance("AES/GCM/NoPadding");
        c.init(Cipher.ENCRYPT_MODE,key(true));
        byte[] clear=new JSONObject().put("origin",origin).put("token",token).toString().getBytes(StandardCharsets.UTF_8);
        try {
            byte[] ct=c.doFinal(clear);
            SharedPreferences.Editor edit=settings.edit()
                .putString(storeKey("connection_ciphertext"),Base64.encodeToString(ct,Base64.NO_WRAP))
                .putString(storeKey("connection_iv"),Base64.encodeToString(c.getIV(),Base64.NO_WRAP));
            if (!clearLocalPlayback(edit).commit())
                throw new java.io.IOException("Could not save.");
        } finally { Arrays.fill(clear,(byte)0); }
    }
    JSONObject open() throws Exception {
        String ct=settings.getString(storeKey("connection_ciphertext"), null);
        String iv=settings.getString(storeKey("connection_iv"),null);
        if (ct == null || iv == null) return null;
        SecretKey k=key(false);
        if (k == null) throw new java.io.IOException("Connection needs to be entered again.");
        Cipher c=Cipher.getInstance("AES/GCM/NoPadding");
        c.init(Cipher.DECRYPT_MODE,k,new GCMParameterSpec(128,Base64.decode(iv,Base64.NO_WRAP)));
        byte[] clear=c.doFinal(Base64.decode(ct,Base64.NO_WRAP));
        try { return new JSONObject(new String(clear,StandardCharsets.UTF_8)); }
        finally { Arrays.fill(clear,(byte)0); }
    }
    void forget() {
        clearLocalPlayback(settings.edit().remove(storeKey("connection_ciphertext")).remove(storeKey("connection_iv"))).commit();
        try { KeyStore ks=KeyStore.getInstance("AndroidKeyStore");ks.load(null);ks.deleteEntry(alias); }
        catch(Exception ignored) {}
    }
}
