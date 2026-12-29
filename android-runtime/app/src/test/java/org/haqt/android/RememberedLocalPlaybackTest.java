package org.haqt.android;

import android.app.Activity;
import android.app.NotificationManager;
import android.content.Intent;
import android.os.Looper;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=35,manifest=Config.NONE)
public class RememberedLocalPlaybackTest {
    private static final MusicApi API=new MusicApi("https://example.invalid","synthetic-token-123");
    private LocalPlaybackLifetime life() throws Exception {
        java.lang.reflect.Field f=LocalPlaybackService.class.getDeclaredField("LIFETIME");
        f.setAccessible(true);return (LocalPlaybackLifetime)f.get(null);
    }
    private boolean remembered(SecureStore store) throws Exception {
        return (Boolean)SecureStore.class.getDeclaredMethod("rememberedLocalPlayback").invoke(store);
    }
    private boolean restore(Activity a) throws Exception {
        return (Boolean)LocalPlaybackService.class.getDeclaredMethod("restore",Activity.class,MusicApi.class).invoke(null,a,API);
    }
    @Test public void optedInPhoneRestoresOnFreshOpenButNeverAfterExplicitDisable() throws Exception {
        Activity a=Robolectric.buildActivity(Activity.class).create().get();
        SecureStore store=new SecureStore(a,"ma");
        // A test-only sentinel for an already-saved encrypted connection; never an actual credential.
        store.settings.edit().putString("ma_connection_ciphertext","synthetic").putString("ma_connection_iv","synthetic").commit();
        shadowOf(RuntimeEnvironment.getApplication()).grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS);
        assertTrue(a.getSystemService(NotificationManager.class).areNotificationsEnabled());
        try {
            assertFalse(restore(a));
            assertNull(shadowOf(a).getNextStartedService());
            assertTrue(LocalPlaybackService.enable(a,API));
            Intent first=shadowOf(a).getNextStartedService();
            assertNotNull(first);
            assertTrue(remembered(new SecureStore(a,"ma")));
            assertTrue(life().sessionSnapshot().selectedLocal);
            assertTrue(restore(a));
            assertNull("No duplicate foreground service",shadowOf(a).getNextStartedService());
            // Simulate teardown without an explicit disable, as on process death.
            life().stop("process ended");
            assertTrue(remembered(new SecureStore(a,"ma")));
            assertTrue(restore(a));
            assertNotNull(shadowOf(a).getNextStartedService());
            assertTrue(life().sessionSnapshot().selectedLocal);
            LocalPlaybackService.selectFromUi(a,API,false);
            life().stop("process ended");
            assertTrue(remembered(store));
            assertTrue(restore(a));
            assertNotNull(shadowOf(a).getNextStartedService());
            assertFalse("Choosing a remote player must not force phone selection on reopen",life().sessionSnapshot().selectedLocal);
            LocalPlaybackService.stop(a);
            assertFalse(remembered(new SecureStore(a,"ma")));
            assertFalse(restore(a));
            assertNull(shadowOf(a).getNextStartedService());
        } finally {LocalPlaybackService.stop(a);a.finish();}
    }
    @Test public void forgettingConnectionClearsPreviouslySavedOptIn() throws Exception {
        Activity a=Robolectric.buildActivity(Activity.class).create().get();
        SecureStore store=new SecureStore(a,"ma");
        store.settings.edit().putString("ma_connection_ciphertext","synthetic").putString("ma_connection_iv","synthetic").commit();
        try {
            assertTrue((Boolean)SecureStore.class.getDeclaredMethod("rememberLocalPlayback",boolean.class).invoke(store,true));
            assertTrue(remembered(store));
            store.forget();
            assertFalse(remembered(store));
            assertFalse(restore(a));
        } finally {a.finish();}
    }
}
