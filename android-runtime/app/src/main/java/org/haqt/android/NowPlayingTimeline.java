package org.haqt.android;

import org.json.JSONObject;

/** One authoritative queue sample, extrapolated only while actually playing. */
final class NowPlayingTimeline {
    static final long MAX_PREDICTION_MS=8000;
    final String key;
    final int duration;
    final double elapsed, speed;
    final long sampledAt;
    final boolean advancing;
    private NowPlayingTimeline(String key,int duration,double elapsed,double speed,long sampledAt,boolean advancing){
        this.key=key;this.duration=duration;this.elapsed=elapsed;this.speed=speed;this.sampledAt=sampledAt;this.advancing=advancing;
    }
    static String key(String player,JSONObject queue){
        JSONObject item=queue==null?null:queue.optJSONObject("current_item");
        if(player==null||player.isEmpty()||item==null)return "";
        JSONObject media=item.optJSONObject("media_item");
        return new org.json.JSONArray().put(player).put(queue.optString("queue_id")).put(queue.optString("current_index"))
            .put(item.optString("queue_item_id")).put(item.optString("uri")).put(item.optString("name"))
            .put(media==null?"":media.optString("uri",media.optString("item_id"))).toString();
    }
    static int duration(JSONObject queue){
        JSONObject item=queue==null?null:queue.optJSONObject("current_item");if(item==null)return 0;
        double duration=item.optDouble("duration",0);
        if(!Double.isFinite(duration)||duration<=0){JSONObject media=item.optJSONObject("media_item");duration=media==null?0:media.optDouble("duration",0);}
        return !Double.isFinite(duration)||duration<=0?0:(int)Math.min(Integer.MAX_VALUE,Math.floor(duration));
    }
    static NowPlayingTimeline capture(String playerId,JSONObject player,JSONObject queue,double serverNow,long monotonicMs){
        String key=key(playerId,queue);int duration=duration(queue);
        if(key.isEmpty()||duration<=0||player==null||!player.optBoolean("available",false))return null;
        double elapsed=queue.optDouble("elapsed_time",Double.NaN);
        if(!Double.isFinite(elapsed))return null;
        double stamp=queue.optDouble("elapsed_time_last_updated",Double.NaN);
        JSONObject item=queue.optJSONObject("current_item");JSONObject extra=item.optJSONObject("extra_attributes");
        double speed=extra==null?1:extra.optDouble("playback_speed",1);
        if(!Double.isFinite(speed)||speed<=0||speed>10)speed=1;
        boolean playing="playing".equalsIgnoreCase(queue.optString("state"))&&"playing".equalsIgnoreCase(player.optString("playback_state",player.optString("state")))&&queue.optBoolean("active",true);
        boolean advancing=playing&&Double.isFinite(stamp)&&stamp>0&&Double.isFinite(serverNow);
        if(advancing)elapsed+=Math.max(0,serverNow-stamp)*speed;
        return new NowPlayingTimeline(key,duration,Math.max(0,Math.min(duration,elapsed)),speed,monotonicMs,advancing);
    }
    int secondsAt(long now){
        double delta=advancing?Math.max(0,Math.min(MAX_PREDICTION_MS,now-sampledAt))/1000.0*speed:0;
        return (int)Math.max(0,Math.min(duration,Math.floor(elapsed+delta)));
    }
    boolean staleAt(long now){return now<sampledAt||now-sampledAt>MAX_PREDICTION_MS;}
}
