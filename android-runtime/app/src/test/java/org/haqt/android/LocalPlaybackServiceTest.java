package org.haqt.android;

import android.app.Service;
import android.content.Intent;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ServiceController;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=35,manifest=Config.NONE)
public class LocalPlaybackServiceTest {
    @Test public void nullOrUnrequestedStartNeverRecreatesRegistration(){
        ServiceController<LocalPlaybackService> controller=Robolectric.buildService(LocalPlaybackService.class).create();
        LocalPlaybackService service=controller.get();
        assertEquals(Service.START_NOT_STICKY,service.onStartCommand(null,0,1));
        assertTrue(shadowOf(service).isStoppedBySelf());
        controller.destroy();
        controller=Robolectric.buildService(LocalPlaybackService.class).create();
        service=controller.get();
        assertEquals(Service.START_NOT_STICKY,service.onStartCommand(new Intent().setAction("org.haqt.android.LOCAL_PLAYBACK_START"),0,2));
        assertTrue(shadowOf(service).isStoppedBySelf());
        controller.destroy();
    }
    @Test public void sessionAdvertisesLocalMediaAndTruthfulSinkPhase() throws Exception {
        ServiceController<LocalPlaybackService> controller=Robolectric.buildService(LocalPlaybackService.class).create();
        LocalPlaybackService service=controller.get();
        java.lang.reflect.Method init=LocalPlaybackService.class.getDeclaredMethod("initMediaSession");init.setAccessible(true);init.invoke(service);
        java.lang.reflect.Field field=LocalPlaybackService.class.getDeclaredField("mediaSession");field.setAccessible(true);
        android.media.session.MediaSession session=(android.media.session.MediaSession)field.get(service);
        assertNotNull(session);
        // Robolectric does not emulate Android's MediaSessionService binder and returns null
        // for PlaybackInfo. Assert the attributes passed to setPlaybackToLocal; hardware routing
        // is deliberately left for device/vehicle acceptance.
        java.lang.reflect.Field attrs=LocalPlaybackService.class.getDeclaredField("MEDIA");attrs.setAccessible(true);
        android.media.AudioAttributes media=(android.media.AudioAttributes)attrs.get(null);
        assertEquals(android.media.AudioAttributes.USAGE_MEDIA,media.getUsage());
        assertEquals(android.media.AudioAttributes.CONTENT_TYPE_MUSIC,media.getContentType());
        assertFalse(session.isActive());
        assertEquals(android.media.session.PlaybackState.STATE_PLAYING,LocalPlaybackService.playbackState(LocalDevice.AudioState.PLAYING));
        assertEquals(android.media.session.PlaybackState.STATE_BUFFERING,LocalPlaybackService.playbackState(LocalDevice.AudioState.BUFFERING));
        assertEquals(android.media.session.PlaybackState.STATE_PAUSED,LocalPlaybackService.playbackState(LocalDevice.AudioState.INTERRUPTED));
        assertEquals(android.media.session.PlaybackState.STATE_ERROR,LocalPlaybackService.playbackState(LocalDevice.AudioState.FAILED));
        controller.destroy();
    }
    @Test public void streamingPowerTracksActualAudioAndReleasesOnPauseAndDestroy() throws Exception {
        ServiceController<LocalPlaybackService> controller=Robolectric.buildService(LocalPlaybackService.class).create();
        LocalPlaybackService service=controller.get();
        java.lang.reflect.Method sync=LocalPlaybackService.class.getDeclaredMethod("syncStreamPower",LocalPlaybackLifetime.Snapshot.class);
        sync.setAccessible(true);
        java.lang.reflect.Field cpu=LocalPlaybackService.class.getDeclaredField("streamWakeLock");
        java.lang.reflect.Field wifi=LocalPlaybackService.class.getDeclaredField("streamWifiLock");
        cpu.setAccessible(true);wifi.setAccessible(true);
        // Audio is local even if the UI selects another player.
        sync.invoke(service,new LocalPlaybackLifetime.Snapshot(true,false,"Connected","id",LocalDevice.AudioState.BUFFERING));
        android.os.PowerManager.WakeLock wake=(android.os.PowerManager.WakeLock)cpu.get(service);
        android.net.wifi.WifiManager.WifiLock radio=(android.net.wifi.WifiManager.WifiLock)wifi.get(service);
        assertTrue(wake.isHeld());assertTrue(radio.isHeld());
        sync.invoke(service,new LocalPlaybackLifetime.Snapshot(true,false,"Connected","id",LocalDevice.AudioState.PLAYING));
        assertSame(wake,cpu.get(service));assertSame(radio,wifi.get(service));
        sync.invoke(service,new LocalPlaybackLifetime.Snapshot(true,true,"Connected","id",LocalDevice.AudioState.IDLE));
        assertFalse(wake.isHeld());assertFalse(radio.isHeld());
        sync.invoke(service,new LocalPlaybackLifetime.Snapshot(true,true,"Connected","id",LocalDevice.AudioState.PLAYING));
        wake=(android.os.PowerManager.WakeLock)cpu.get(service);
        radio=(android.net.wifi.WifiManager.WifiLock)wifi.get(service);
        assertTrue(wake.isHeld());assertTrue(radio.isHeld());
        controller.destroy();
        assertFalse(wake.isHeld());assertFalse(radio.isHeld());
    }
    @Test public void stalledBufferExpiresAndNeverReacquiresUntilPlaybackChanges() throws Exception {
        ServiceController<LocalPlaybackService> controller=Robolectric.buildService(LocalPlaybackService.class).create();
        LocalPlaybackService service=controller.get();
        java.lang.reflect.Method sync=LocalPlaybackService.class.getDeclaredMethod("syncStreamPower",LocalPlaybackLifetime.Snapshot.class);
        sync.setAccessible(true);
        java.lang.reflect.Field cpu=LocalPlaybackService.class.getDeclaredField("streamWakeLock");
        java.lang.reflect.Field wifi=LocalPlaybackService.class.getDeclaredField("streamWifiLock");
        cpu.setAccessible(true);wifi.setAccessible(true);
        LocalPlaybackLifetime.Snapshot buffer=new LocalPlaybackLifetime.Snapshot(true,true,"Connected","id",LocalDevice.AudioState.BUFFERING);
        sync.invoke(service,buffer);
        android.os.PowerManager.WakeLock wake=(android.os.PowerManager.WakeLock)cpu.get(service);
        android.net.wifi.WifiManager.WifiLock radio=(android.net.wifi.WifiManager.WifiLock)wifi.get(service);
        shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofSeconds(61));
        assertFalse(wake.isHeld());assertFalse(radio.isHeld());
        sync.invoke(service,buffer);
        assertNull(cpu.get(service));assertNull(wifi.get(service));
        sync.invoke(service,new LocalPlaybackLifetime.Snapshot(true,true,"Connected","id",LocalDevice.AudioState.PLAYING));
        assertTrue(((android.os.PowerManager.WakeLock)cpu.get(service)).isHeld());
        sync.invoke(service,new LocalPlaybackLifetime.Snapshot(true,true,"Connected","id",LocalDevice.AudioState.INTERRUPTED));
        assertNull(cpu.get(service));assertNull(wifi.get(service));
        controller.destroy();
    }
    @Test public void lockedScreenNotificationRepostsOnlyOnTrackOrStateChange() throws Exception {
        ServiceController<LocalPlaybackService> controller=Robolectric.buildService(LocalPlaybackService.class).create();
        LocalPlaybackService service=controller.get();
        java.lang.reflect.Field lifetimeField=LocalPlaybackService.class.getDeclaredField("LIFETIME");
        lifetimeField.setAccessible(true);
        LocalPlaybackLifetime lifetime=(LocalPlaybackLifetime)lifetimeField.get(null);
        java.lang.reflect.Field runningField=LocalPlaybackService.class.getDeclaredField("running");
        runningField.setAccessible(true);
        java.lang.reflect.Method init=LocalPlaybackService.class.getDeclaredMethod("initMediaSession");
        init.setAccessible(true);
        java.lang.reflect.Method notification=LocalPlaybackService.class.getDeclaredMethod("notification");
        notification.setAccessible(true);
        java.lang.reflect.Method accept=LocalPlaybackService.class.getDeclaredMethod("acceptDashboard",LocalPlaybackLifetime.Target.class,LocalPlaybackService.DashboardSample.class);
        accept.setAccessible(true);
        android.app.NotificationManager manager=service.getSystemService(android.app.NotificationManager.class);
        int id=42017;
        try {
            MusicApi api=new MusicApi("https://example.invalid","synthetic-token-123");
            assertTrue(lifetime.request(api));
            lifetime.begin((a,listener)->{
                listener.onStatus("This Device connected","phone");
                listener.onAudioState(LocalDevice.AudioState.PLAYING);
                return ()->{};
            });
            shadowOf(android.os.Looper.getMainLooper()).idle();
            lifetime.setSelected(api,true);
            init.invoke(service);
            manager.createNotificationChannel(new android.app.NotificationChannel("haqt_local_playback","Test",android.app.NotificationManager.IMPORTANCE_LOW));
            android.app.Notification initial=(android.app.Notification)notification.invoke(service);
            service.startForeground(id,initial);manager.notify(id,initial);
            runningField.set(null,service);
            LocalPlaybackLifetime.Target target=lifetime.transportTarget();
            long now=android.os.SystemClock.elapsedRealtime();
            org.json.JSONObject player=new org.json.JSONObject("{\"player_id\":\"phone\",\"available\":true,\"playback_state\":\"playing\"}");
            org.json.JSONObject queue=new org.json.JSONObject("{\"queue_id\":\"phone\",\"state\":\"playing\",\"active\":true,\"elapsed_time\":10,\"elapsed_time_last_updated\":1000,\"current_item\":{\"queue_item_id\":\"first\",\"duration\":120,\"media_item\":{\"name\":\"First song\",\"artists\":[{\"name\":\"First artist\"}]}}}");
            accept.invoke(service,target,LocalPlaybackService.dashboardSample(player,queue,1000,now));
            android.app.Notification first=shadowOf(manager).getNotification(id);
            assertEquals("First song",first.extras.getCharSequence(android.app.Notification.EXTRA_TITLE));
            assertEquals("First artist",first.extras.getCharSequence(android.app.Notification.EXTRA_TEXT));
            assertEquals(android.app.Notification.VISIBILITY_PRIVATE,first.visibility);
            assertTrue(first.extras.containsKey(android.app.Notification.EXTRA_MEDIA_SESSION));
            // A time tick may change PlaybackState but must not recreate the notification.
            queue.put("elapsed_time",11);
            accept.invoke(service,target,LocalPlaybackService.dashboardSample(player,queue,1000,now+1000));
            assertSame(first,shadowOf(manager).getNotification(id));
            // Two consecutive tracks sharing an artist still need a notification update.
            queue.getJSONObject("current_item").put("queue_item_id","next").getJSONObject("media_item").put("name","Second song");
            accept.invoke(service,target,LocalPlaybackService.dashboardSample(player,queue,1000,now+2000));
            android.app.Notification second=shadowOf(manager).getNotification(id);
            assertEquals("Second song",second.extras.getCharSequence(android.app.Notification.EXTRA_TITLE));
            assertEquals("First artist",second.extras.getCharSequence(android.app.Notification.EXTRA_TEXT));
            assertEquals(first.extras.getParcelable(android.app.Notification.EXTRA_MEDIA_SESSION),second.extras.getParcelable(android.app.Notification.EXTRA_MEDIA_SESSION));
            assertEquals(1,shadowOf(manager).size());
            lifetime.setSelected(api,false);
            assertEquals("HAQt • This Device enabled",shadowOf(manager).getNotification(id).extras.getCharSequence(android.app.Notification.EXTRA_TITLE));
            // Late old-target samples cannot resurrect the previous track.
            accept.invoke(service,target,LocalPlaybackService.dashboardSample(player,queue,1000,now+3000));
            assertEquals("HAQt • This Device enabled",shadowOf(manager).getNotification(id).extras.getCharSequence(android.app.Notification.EXTRA_TITLE));
        } finally {
            lifetime.stop("test cleanup");
            runningField.set(null,null);
            controller.destroy();
        }
    }
}
