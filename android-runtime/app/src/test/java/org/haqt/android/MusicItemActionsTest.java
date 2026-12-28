package org.haqt.android;

import org.json.*;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=35,manifest=Config.NONE)
public class MusicItemActionsTest {
    JSONObject item(String type,String provider,String id)throws Exception{
        return new JSONObject().put("media_type",type).put("provider",provider).put("item_id",id)
                .put("uri",provider+"://"+type+"/"+id).put("name","Example");
    }
    @Test public void exactSeedAndQueue()throws Exception{
        JSONObject p=item("playlist","spotify-example","PL123");
        assertEquals("radio_playlist://playlist/spotify-example://playlist/PL123",MusicItemActions.endless(p,"speaker").getString("media"));
        assertEquals("speaker",MusicItemActions.endless(p,"speaker").getString("queue_id"));
        assertNull(MusicItemActions.endless(p.put("is_dynamic",true),"speaker"));
        assertNull(MusicItemActions.endless(item("radio","library","9"),"speaker"));
    }
    @Test public void libraryAndFavoriteSeparate()throws Exception{
        JSONObject t=item("track","spotify-example","t1");
        assertEquals(t.getString("uri"),MusicItemActions.save(t,true).getString("item"));
        assertTrue(MusicItemActions.save(t,true).getBoolean("favorite"));
        assertFalse(MusicItemActions.save(t,false).has("favorite"));
        assertNull(MusicItemActions.remove(t));
        assertFalse(MusicItemActions.remove(item("track","library","12")).getBoolean("recursive"));
        assertTrue(MusicItemActions.unstar(t).isNull("favorite"));
    }
    @Test public void actualPlaylistIdentityAndQuizVenue()throws Exception{
        JSONObject p=item("playlist","spotify-example","PL123");
        JSONObject s=MusicItemActions.station(p,"test-host","speaker","Example Radio").getJSONObject("station");
        assertEquals("PL123",s.getString("source_playlist_id"));
        assertEquals("spotify-example",s.getString("source_playlist_provider"));
        assertEquals("test-host",s.getString("host_id"));
        assertFalse(s.has("id"));
        assertNull(MusicItemActions.station(item("track","library","1"),"test-host","speaker","Radio"));
        JSONObject q=MusicItemActions.quiz(p,"guess_the_song","speaker",5);
        assertEquals(p.getString("uri"),q.getJSONArray("source_uris").getString(0));
        assertEquals("speaker",q.getString("venue_player_id"));
        assertEquals("venue",q.getString("playback_mode"));
    }
    @Test public void providerCompatibilityAndLibraryMembership()throws Exception{
        JSONObject artist=item("artist","spotify-example","12");
        JSONArray providers=new JSONArray().put(new JSONObject().put("instance_id","other").put("supported_features",new JSONArray().put("similar_tracks")));
        assertFalse(MusicItemActions.mixSupported(artist,providers));
        artist.put("provider_mappings",new JSONArray().put(new JSONObject().put("provider_instance","other").put("in_library",false)));
        assertTrue(MusicItemActions.mixSupported(artist,providers));
        assertFalse(MusicItemActions.inLibrary(artist));
        artist.put("favorite",true);assertTrue(MusicItemActions.inLibrary(artist));
        artist.put("artist_type","author");assertFalse(MusicItemActions.mixSupported(artist,providers));
    }
    @Test public void rejectMismatchedAndMissingIdentity()throws Exception{
        assertNull(MusicItemActions.save(item("track","library","1").put("uri","library://track/2"),true));
        assertNull(MusicItemActions.save(item("audio_source","library","1"),true));
        assertNull(MusicItemActions.station(item("playlist","library","1"),"","speaker","Radio"));
    }
}
