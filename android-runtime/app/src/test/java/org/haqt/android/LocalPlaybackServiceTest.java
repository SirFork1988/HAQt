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
}
