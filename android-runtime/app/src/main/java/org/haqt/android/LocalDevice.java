package org.haqt.android;

import android.content.Context;

/** Optional real native playback backend. The direct Java-only build has no SDK;
 * Gradle builds include the pinned official Sendspin implementation. */
public interface LocalDevice extends AutoCloseable {
    interface Pairer { void approve(String proof); }
    enum AudioState { IDLE, BUFFERING, PLAYING, INTERRUPTED, FAILED }
    interface Listener {
        void onStatus(String status, String playerId);
        default void onAudioState(AudioState state) {}
    }
    @Override void close();
    static boolean supported() {
        try { return LocalDevice.class.isAssignableFrom(Class.forName("org.haqt.android.LocalDeviceBridge")); }
        catch (ClassNotFoundException | LinkageError e) { return false; }
    }
    static LocalDevice create(Context context, String origin, String token, Pairer pairer, Listener listener) throws Exception {
        Class<?> type=Class.forName("org.haqt.android.LocalDeviceBridge");
        if(!LocalDevice.class.isAssignableFrom(type))throw new IllegalStateException("Invalid local playback backend");
        return (LocalDevice)type.getConstructor(Context.class,String.class,String.class,Pairer.class,Listener.class).newInstance(context,origin,token,pairer,listener);
    }
}
