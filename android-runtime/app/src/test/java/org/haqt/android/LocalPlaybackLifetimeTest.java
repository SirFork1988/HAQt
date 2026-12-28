package org.haqt.android;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

/** Synthetic lifecycle tests: no network, audio, actual credentials or playback. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk=35,manifest=Config.NONE)
public class LocalPlaybackLifetimeTest {
    private static final MusicApi API=new MusicApi("https://example.invalid","synthetic-token-123");
    private static final MusicApi OTHER=new MusicApi("https://example.invalid","different-token-456");
    static final class Fake implements LocalDevice {
        int closes=0;
        @Override public void close(){closes++;}
    }
    static final class Observer implements LocalPlaybackLifetime.Observer {
        LocalPlaybackLifetime.Snapshot snapshot;
        int calls;
        @Override public void changed(LocalPlaybackLifetime.Snapshot next){snapshot=next;calls++;}
    }
    @Test public void minimizeAndRecreateObserveSameDeviceAndSelection(){
        LocalPlaybackLifetime life=new LocalPlaybackLifetime(Runnable::run,()->{});
        Observer first=new Observer();life.attach(API,first);
        assertFalse(first.snapshot.enabled);
        Fake device=new Fake();int[] created={0};LocalDevice.Listener[] callback={null};
        assertTrue(life.request(API));
        life.begin((api,listener)->{created[0]++;callback[0]=listener;return device;});
        callback[0].onStatus("This Device connected","synthetic-player");
        life.setSelected(API,true);
        int before=first.calls;life.detach(first); // Activity onStop: no SDK close.
        callback[0].onStatus("This Device connected","synthetic-player");
        assertEquals(before,first.calls);assertEquals(0,device.closes);
        Observer second=new Observer();life.attach(new MusicApi("https://example.invalid","synthetic-token-123"),second);
        assertTrue(second.snapshot.enabled);assertTrue(second.snapshot.selectedLocal);
        assertEquals("synthetic-player",second.snapshot.protocolId);
        life.begin((api,listener)->{created[0]++;return new Fake();});
        assertEquals(1,created[0]);assertEquals(0,device.closes);
        life.stop("This Device disabled");
        assertFalse(second.snapshot.enabled);assertEquals(1,device.closes);
        callback[0].onStatus("This Device connected","late-player");
        assertEquals("",second.snapshot.protocolId);
        life.stop("This Device disabled");assertEquals(1,device.closes);
    }
    @Test public void attachmentAndProcessRecreationCannotStartOrLeakSelection(){
        LocalPlaybackLifetime life=new LocalPlaybackLifetime(Runnable::run,()->{});
        Observer obs=new Observer();life.attach(API,obs);
        int[] opens={0};life.begin((api,listener)->{opens[0]++;return new Fake();});
        assertEquals(0,opens[0]);assertFalse(obs.snapshot.enabled);
        assertTrue(life.request(API));life.begin((api,listener)->{opens[0]++;return new Fake();});
        life.setSelected(API,true);life.attach(OTHER,obs);
        assertFalse(obs.snapshot.enabled);assertFalse(obs.snapshot.selectedLocal);
        assertFalse(life.request(OTHER));assertEquals(1,opens[0]);
        life.stop("This Device disabled");
        // Represents a fresh process: no durable requested flag/token.
        LocalPlaybackLifetime fresh=new LocalPlaybackLifetime(Runnable::run,()->{});
        fresh.attach(API,obs);fresh.begin((api,listener)->{opens[0]++;return new Fake();});
        assertFalse(obs.snapshot.enabled);assertEquals(1,opens[0]);
    }
    @Test public void revokedOptInBeforeServiceStartDoesNotCreateDevice(){
        LocalPlaybackLifetime life=new LocalPlaybackLifetime(Runnable::run,()->{});
        assertTrue(life.request(API));life.stop("This Device disabled");
        int[] opens={0};life.begin((api,listener)->{opens[0]++;return new Fake();});
        assertEquals(0,opens[0]);
    }
    @Test public void mediaSessionUsesSinkStateAndOnlyCurrentSelectedIdentity(){
        LocalPlaybackLifetime life=new LocalPlaybackLifetime(Runnable::run,()->{});
        Observer obs=new Observer();life.attach(API,obs);
        LocalDevice.Listener[] callback={null};
        assertTrue(life.request(API));
        life.begin((api,listener)->{callback[0]=listener;return new Fake();});
        callback[0].onStatus("This Device connected","synthetic-player");
        assertNull(life.transportTarget());
        life.setSelected(API,true);
        LocalPlaybackLifetime.Target target=life.transportTarget();
        assertNotNull(target);assertTrue(life.current(target));
        assertEquals(LocalDevice.AudioState.IDLE,obs.snapshot.audio);
        callback[0].onAudioState(LocalDevice.AudioState.PLAYING);
        assertEquals(LocalDevice.AudioState.PLAYING,obs.snapshot.audio);
        callback[0].onAudioState(LocalDevice.AudioState.INTERRUPTED);
        assertEquals(LocalDevice.AudioState.INTERRUPTED,obs.snapshot.audio);
        life.setSelected(API,false);assertFalse(life.current(target));
        life.stop("This Device disabled");
        callback[0].onAudioState(LocalDevice.AudioState.PLAYING);
        assertEquals(LocalDevice.AudioState.IDLE,obs.snapshot.audio);
    }
}
