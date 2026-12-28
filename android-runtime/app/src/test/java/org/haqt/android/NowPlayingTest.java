package org.haqt.android;

import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.SeekBar;
import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import java.lang.reflect.*;
import java.util.Map;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=35,manifest=Config.NONE)
public class NowPlayingTest {
    private static Field field(String name)throws Exception{Field f=MainActivity.class.getDeclaredField(name);f.setAccessible(true);return f;}
    private static Object invoke(MainActivity a,String name)throws Exception{Method m=MainActivity.class.getDeclaredMethod(name);m.setAccessible(true);return m.invoke(a);}
    private MainActivity deck(boolean big)throws Exception{
        MainActivity a=Robolectric.buildActivity(MainActivity.class).create().get();
        JSONObject player=new JSONObject("{\"player_id\":\"phone\",\"name\":\"Phone\",\"available\":true,\"playback_state\":\"playing\"}");
        ((Map)field("maPlayers").get(a)).put("phone",player);
        field("maPlayer").set(a,"phone");field("maBigNowPlaying").setBoolean(a,big);
        field("maActiveQueue").set(a,new JSONObject("{\"queue_id\":\"phone\",\"state\":\"playing\",\"active\":true,\"elapsed_time\":12.8,\"elapsed_time_last_updated\":1000,\"current_item\":{\"queue_item_id\":\"track-a\",\"duration\":60.4,\"name\":\"Test\"}}"));
        invoke(a,"musicDeck");return a;
    }
    @Test public void compactTimelineBindsNumericLabelAndBar()throws Exception{
        MainActivity a=deck(false);try{
            assertNotNull("Numeric timeline must be bound to the live view",field("maProgressText").get(a));
            assertNotNull(field("maProgressBar").get(a));
        }finally{a.finish();}
    }
    @Test public void expandedTimelineBindsSeekBarAndNumericLabel()throws Exception{
        MainActivity a=deck(true);try{
            assertNotNull("Expanded numeric timeline must be bound",field("maProgressText").get(a));
            assertTrue("Live position must reach expanded scrubber",field("maProgressBar").get(a) instanceof SeekBar);
        }finally{a.finish();}
    }
    private JSONObject player(MainActivity a)throws Exception{return (JSONObject)((Map)field("maPlayers").get(a)).get("phone");}
    private JSONObject queue(MainActivity a)throws Exception{return (JSONObject)field("maActiveQueue").get(a);}
    @Test public void livePositionUsesServerTimestampAndUpdatesBothWidgets()throws Exception{
        for(boolean big:new boolean[]{false,true}){
            MainActivity a=deck(big);try{
                long now=android.os.SystemClock.elapsedRealtime();
                NowPlayingTimeline t=NowPlayingTimeline.capture("phone",player(a),queue(a),1003.2,now-2000);
                field("maTimeline").set(a,t);invoke(a,"updateMobileProgress");
                assertEquals(18,((ProgressBar)field("maProgressBar").get(a)).getProgress());
                assertEquals("0:18  /  1:00",((TextView)field("maProgressText").get(a)).getText().toString());
            }finally{a.finish();}
        }
    }
    @Test public void pauseDoesNotAdvanceAndClockClampsAtDuration()throws Exception{
        MainActivity a=deck(false);try{
            long now=android.os.SystemClock.elapsedRealtime();JSONObject p=player(a),q=queue(a);
            q.put("state","paused");p.put("playback_state","paused");
            NowPlayingTimeline t=NowPlayingTimeline.capture("phone",p,q,1020,now);
            assertEquals(12,t.secondsAt(now+4000));
            q.put("state","playing").put("elapsed_time",59.8);p.put("playback_state","playing");
            t=NowPlayingTimeline.capture("phone",p,q,1000,now);
            assertEquals(60,t.secondsAt(now+2100));
            assertTrue(t.staleAt(now+9000));
        }finally{a.finish();}
    }
    @Test public void differentTrackCannotAnimateOldSeekBar()throws Exception{
        MainActivity a=deck(true);try{
            long now=android.os.SystemClock.elapsedRealtime();JSONObject q=queue(a);
            q.optJSONObject("current_item").put("queue_item_id","track-b");q.put("elapsed_time",0);
            field("maTimeline").set(a,NowPlayingTimeline.capture("phone",player(a),q,1000,now));
            invoke(a,"updateMobileProgress");
            assertFalse(((SeekBar)field("maProgressBar").get(a)).isEnabled());
            assertEquals("Refreshing position…",((TextView)field("maProgressText").get(a)).getText().toString());
        }finally{a.finish();}
    }
    @Test public void selectedSeekDraftSurvivesProgressTick()throws Exception{
        MainActivity a=deck(true);try{
            long now=android.os.SystemClock.elapsedRealtime();NowPlayingTimeline t=NowPlayingTimeline.capture("phone",player(a),queue(a),1001,now);
            field("maTimeline").set(a,t);field("maSeekDraftKey").set(a,t.key);field("maSeekDraftPosition").setInt(a,40);
            ((SeekBar)field("maProgressBar").get(a)).setProgress(40);invoke(a,"updateMobileProgress");
            assertEquals(40,((SeekBar)field("maProgressBar").get(a)).getProgress());
            assertEquals("0:40  /  1:00",((TextView)field("maProgressText").get(a)).getText().toString());
        }finally{a.finish();}
    }
    @Test public void foregroundCloseInvalidatesInFlightReadsAndCachedClock()throws Exception{
        MainActivity a=deck(false);try{
            int previous=field("maGeneration").getInt(a);
            field("maBusy").setBoolean(a,true);field("lastMaPlayersRead").setLong(a,1000);
            field("maTimeline").set(a,NowPlayingTimeline.capture("phone",player(a),queue(a),1000,0));
            invoke(a,"closeMusicReads");
            assertTrue(field("maGeneration").getInt(a)>previous);assertFalse(field("maBusy").getBoolean(a));
            assertEquals(-1,field("lastMaPlayersRead").getLong(a));assertNull(field("maTimeline").get(a));
            assertTrue(RefreshPolicy.refreshPlayers(false,false,true,true,2000,-1));
            assertFalse(RefreshPolicy.refreshPlayers(false,false,true,true,2000,1000));
        }finally{a.finish();}
    }
    @Test public void playbackRedrawDoesNotRebuildTheLibrary()throws Exception{
        MainActivity a=deck(false);try{
            field("musicApi").set(a,new MusicApi("https://example.invalid","SyntheticTestToken123"));
            field("body").set(a,new android.widget.LinearLayout(a));
            invoke(a,"renderMusic");
            android.widget.LinearLayout body=(android.widget.LinearLayout)field("body").get(a);
            android.view.View library=body.getChildAt(body.getChildCount()-1);
            android.view.View header=body.getChildAt(0);
            int count=body.getChildCount();
            queue(a).getJSONObject("current_item").put("name","New song");
            invoke(a,"replacePlaybackDeck");
            assertSame("Library section must keep the same views",library,body.getChildAt(body.getChildCount()-1));
            assertSame(header,body.getChildAt(0));
            assertEquals(count,body.getChildCount());
            assertNotNull(field("maProgressText").get(a));
        }finally{a.finish();}
    }
}
