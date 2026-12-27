package org.haqt.android;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONObject;

/** The manifest binds a Roku remote to one specific reviewed media-control card. */
final class RokuAdapter {
    final String remote,player;
    private RokuAdapter(String r,String p){remote=r;player=p;}
    static RokuAdapter forView(JSONObject manifest,JSONObject dash,JSONObject view){
        if(manifest==null||dash==null||view==null)return null;
        JSONObject a=manifest.optJSONObject("roku_adapter");
        if(a==null||a.length()!=5||!"haqt-roku-v1".equals(a.opt("contract"))||
           !(a.opt("dashboard") instanceof String)||!(a.opt("view") instanceof String)||
           !a.opt("dashboard").equals(dash.opt("id"))||!a.opt("view").equals(view.opt("id")))return null;
        if(!(a.opt("remote") instanceof String)||!(a.opt("media_player") instanceof String))return null;
        String remote=(String)a.opt("remote"),player=(String)a.opt("media_player");
        if(!RokuCommandPolicy.entity(remote,"remote")||!RokuCommandPolicy.entity(player,"media_player")||
           !containsPlayer(view.optJSONArray("cards"),player,0))return null;
        return new RokuAdapter(remote,player);
    }
    private static boolean containsPlayer(JSONArray cards,String player,int depth){
        if(cards==null||depth>12)return false;
        for(int i=0;i<Math.min(cards.length(),300);i++){
            JSONObject c=cards.optJSONObject(i);if(c==null)continue;
            if("media-control".equals(c.opt("type"))&&player.equals(c.opt("entity")))return true;
            if(containsPlayer(c.optJSONArray("cards"),player,depth+1))return true;
            JSONObject nested=c.optJSONObject("card");if(nested!=null&&containsPlayer(new JSONArray().put(nested),player,depth+1))return true;
        }
        return false;
    }
    List<String> sources(JSONObject playerState){
        JSONObject a=playerState==null?null:playerState.optJSONObject("attributes");
        JSONArray raw=a==null?null:a.optJSONArray("source_list");
        LinkedHashSet<String> values=new LinkedHashSet<>();
        if(raw!=null)for(int i=0;i<Math.min(raw.length(),96);i++){
            Object value=raw.opt(i);if(value instanceof String&&RokuCommandPolicy.sourceLabel((String)value))
                values.add((String)value);
        }
        return new ArrayList<>(values);
    }
    boolean allows(String service,JSONObject body,JSONObject playerState){
        if(body==null||!(body.opt("entity_id") instanceof String))return false;
        if(body.has("command")&&!(body.opt("command") instanceof String))return false;
        if(body.has("source")&&!(body.opt("source") instanceof String))return false;
        return RokuCommandPolicy.accepts(remote,player,service,(String)body.opt("entity_id"),
            (String)body.opt("command"),(String)body.opt("source"),body.length(),sources(playerState));
    }
}
