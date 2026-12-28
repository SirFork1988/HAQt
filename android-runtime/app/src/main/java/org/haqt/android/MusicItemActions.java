package org.haqt.android;

import java.util.Arrays;
import org.json.*;

/** Exact, bounded MA 2.11.2 item commands. Never substitutes a title or a different provider. */
final class MusicItemActions {
    private static final String PROVIDER="[A-Za-z0-9_.-]{1,65}", ID="[A-Za-z0-9_./%+~-]{1,240}";
    static boolean valid(JSONObject item){
        if(item==null)return false;
        String type=item.optString("media_type"), provider=item.optString("provider"), id=item.optString("item_id");
        return Arrays.asList("track","artist","album","playlist","radio","genre").contains(type)
            &&provider.matches(PROVIDER)&&id.matches(ID)
            &&(provider+"://"+type+"/"+id).equals(item.optString("uri"));
    }
    static boolean seed(JSONObject item){
        return valid(item)&&!"radio".equals(item.optString("media_type"))&&!item.optBoolean("is_dynamic")
            &&!Arrays.asList("author","narrator").contains(item.optString("artist_type"));
    }
    static boolean inLibrary(JSONObject item){
        if(item==null)return false;
        if(item.optBoolean("favorite",false))return true;
        JSONArray maps=item.optJSONArray("provider_mappings");
        if(maps!=null)for(int i=0;i<maps.length();i++){JSONObject m=maps.optJSONObject(i);if(m!=null&&m.optBoolean("in_library",false))return true;}
        return false;
    }
    static boolean mixSupported(JSONObject item,JSONArray providers){
        if(!seed(item))return false;
        if("genre".equals(item.optString("media_type")))return true;
        for(int i=0;i<providers.length();i++){
            JSONObject p=providers.optJSONObject(i);if(p==null||!p.optBoolean("available",true))continue;
            JSONArray features=p.optJSONArray("supported_features");boolean similar=false;
            if(features!=null)for(int j=0;j<features.length();j++)if("similar_tracks".equals(features.optString(j)))similar=true;
            if(!similar)continue;
            if("library".equals(item.optString("provider")))return true;
            if(item.optString("provider").equals(p.optString("instance_id")))return true;
            JSONArray maps=item.optJSONArray("provider_mappings");
            if(maps!=null)for(int j=0;j<maps.length();j++){JSONObject m=maps.optJSONObject(j);if(m!=null&&m.optString("provider_instance").equals(p.optString("instance_id")))return true;}
        }
        return false;
    }
    static boolean target(String id){return id!=null&&id.matches("[A-Za-z0-9. _:@/-]{1,160}");}
    static JSONObject endless(JSONObject item,String player){
        if(!seed(item)||!target(player))return null;
        return object("queue_id",player,"media","radio_playlist://playlist/"+item.optString("uri"),"option","replace");
    }
    static JSONObject play(JSONObject item,String player,String option,boolean shuffle){
        if(!valid(item)||"genre".equals(item.optString("media_type"))||!target(player))return null;
        JSONObject args=object("queue_id",player,"media",item.optString("uri"),"option",option);
        if(shuffle)put(args,"shuffle",true);
        return args;
    }
    static JSONObject lookup(JSONObject item){
        return valid(item)?object("media_type",item.optString("media_type"),"item_id",item.optString("item_id"),"provider_instance_id_or_domain",item.optString("provider")):null;
    }
    static JSONObject save(JSONObject item,boolean star){
        if(!valid(item))return null;
        JSONObject args=object("item",item.optString("uri"));
        if(star)put(args,"favorite",true);
        return args;
    }
    static JSONObject unstar(JSONObject item){
        return valid(item)?object("item",item.optString("uri"),"favorite",JSONObject.NULL):null;
    }
    static JSONObject remove(JSONObject item){
        return valid(item)&&"library".equals(item.optString("provider"))
            ?object("media_type",item.optString("media_type"),"library_item_id",item.optString("item_id"),"recursive",false):null;
    }
    static JSONObject station(JSONObject item,String host,String player,String name){
        if(!valid(item)||!"playlist".equals(item.optString("media_type"))||!target(host)||!target(player)||name==null||name.trim().isEmpty()||name.length()>150)return null;
        return object("station",object("name",name.trim(),"source_playlist_id",item.optString("item_id"),
            "source_playlist_provider",item.optString("provider"),"host_id",host,"default_player_id",player,
            "max_duration_minutes",0,"shuffle_source_tracks",true));
    }
    static JSONObject quiz(JSONObject item,String quizType,String player,int rounds){
        if(!seed(item)||!"guess_the_song".equals(quizType)||!target(player)||rounds<1||rounds>20)return null;
        return object("quiz_type",quizType,"source_uris",new JSONArray().put(item.optString("uri")),"round_count",rounds,
            "include_similar_music",false,"playback_mode","venue","venue_player_id",player,"play_reveal_audio",true);
    }
    static boolean playerIndependent(String command,JSONObject args){
        return command.equals("music/library/add_item")||command.equals("music/favorites/set_item")||command.equals("music/library/remove_item");
    }
    static String mutationTarget(String command,JSONObject args){
        if(command.equals("ai_radio/stations/save")){JSONObject station=args.optJSONObject("station");return station==null?"":station.optString("default_player_id");}
        if(command.equals("music_quiz/create"))return args.optString("venue_player_id");
        return "";
    }
    private static JSONObject object(Object... values){JSONObject o=new JSONObject();for(int n=0;n<values.length;n+=2)put(o,(String)values[n],values[n+1]);return o;}
    private static void put(JSONObject o,String key,Object value){try{o.put(key,value);}catch(JSONException e){throw new IllegalArgumentException(e);}}
    private MusicItemActions(){}
}
