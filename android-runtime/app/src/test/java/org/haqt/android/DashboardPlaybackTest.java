package org.haqt.android;

import android.media.MediaMetadata;
import android.media.session.PlaybackState;
import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=35,manifest=Config.NONE)
public class DashboardPlaybackTest {
    private JSONObject player() throws Exception {
        return new JSONObject("{\"player_id\":\"phone\",\"available\":true,\"playback_state\":\"playing\",\"current_media\":{\"queue_item_id\":\"slot\",\"title\":\"Song\",\"artist\":\"Actual Artist\",\"album\":\"Album\",\"duration\":240}}");
    }
    private JSONObject queue() throws Exception {
        return new JSONObject("{\"queue_id\":\"phone\",\"state\":\"playing\",\"active\":true,\"elapsed_time\":12.75,\"elapsed_time_last_updated\":1000,\"current_item\":{\"queue_item_id\":\"slot\",\"name\":\"Wrong display label\",\"duration\":240,\"media_item\":{\"name\":\"Song\",\"artists\":[{\"name\":\"Fallback Artist\"}]}}}");
    }
    private Object capture(JSONObject p,JSONObject q,long at) throws Exception {
        return LocalPlaybackService.class.getDeclaredMethod("dashboardSample",JSONObject.class,JSONObject.class,double.class,long.class).invoke(null,p,q,1002.0,at);
    }
    private MediaMetadata metadata(Object sample) throws Exception {
        return (MediaMetadata)sample.getClass().getDeclaredMethod("metadata").invoke(sample);
    }
    private PlaybackState state(Object sample,LocalDevice.AudioState phase,long now) throws Exception {
        return (PlaybackState)sample.getClass().getDeclaredMethod("state",LocalDevice.AudioState.class,long.class,long.class).invoke(sample,phase,now,0L);
    }
    @Test public void dashboardUsesActualArtistAlbumAndDuration() throws Exception {
        MediaMetadata m=metadata(capture(player(),queue(),10000));
        assertEquals("Song",m.getString(MediaMetadata.METADATA_KEY_TITLE));
        assertEquals("Actual Artist",m.getString(MediaMetadata.METADATA_KEY_ARTIST));
        assertEquals("Album",m.getString(MediaMetadata.METADATA_KEY_ALBUM));
        assertEquals(240000,m.getLong(MediaMetadata.METADATA_KEY_DURATION));
    }
    @Test public void dashboardPublishesMonotonicMillisecondPositionAndSpeed() throws Exception {
        Object sample=capture(player(),queue(),10000);
        PlaybackState playing=state(sample,LocalDevice.AudioState.PLAYING,11000);
        assertEquals(15750,playing.getPosition());
        assertEquals(11000,playing.getLastPositionUpdateTime());
        assertEquals(1f,playing.getPlaybackSpeed(),0f);
        PlaybackState paused=state(sample,LocalDevice.AudioState.INTERRUPTED,11000);
        assertEquals(15750,paused.getPosition());
        assertEquals(0f,paused.getPlaybackSpeed(),0f);
    }
    @Test public void mismatchedOldPlayerMetadataCannotLabelNewQueueSlot() throws Exception {
        JSONObject p=player(),q=queue();p.getJSONObject("current_media").put("queue_item_id","old");
        MediaMetadata m=metadata(capture(p,q,10000));
        assertEquals("Fallback Artist",m.getString(MediaMetadata.METADATA_KEY_ARTIST));
    }
    @Test public void stalePositionIsNotAdvertisedAsLive() throws Exception {
        Object sample=capture(player(),queue(),10000);
        PlaybackState stale=state(sample,LocalDevice.AudioState.PLAYING,19000);
        assertEquals(PlaybackState.PLAYBACK_POSITION_UNKNOWN,stale.getPosition());
        assertEquals(0f,stale.getPlaybackSpeed(),0f);
    }
}
