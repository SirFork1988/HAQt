package org.haqt.android;

import java.util.HashSet;
import org.json.*;

/** Bounded, exact-credit fallback for a provider without an artist-track listing. */
final class ArtistTrackSearch {
    static final int LIMIT=20; // Spotify's MA global search limit; never request an album crawl.
    static final class Request {
        final String provider,id,query;
        Request(String provider,String id,String query){this.provider=provider;this.id=id;this.query=query;}
        JSONObject args() throws JSONException {
            return new JSONObject().put("search_query",query).put("media_types",new JSONArray().put("track"))
                .put("providers",new JSONArray().put(provider)).put("limit",LIMIT);
        }
    }
    private static String clean(String text,int max) {
        String result=text.replaceAll("[\\p{Cntrl}\\\"]"," ").replaceAll("\\s+"," ").trim();
        return result.substring(0,Math.min(max,result.length()));
    }
    static Request request(JSONObject collection,JSONObject identity,String filter,int offset) {
        // Only first page and provider source; never substitute catalog matches for Saved library.
        if(collection==null||identity==null||offset!=0||"library".equals(identity.optString("provider")))return null;
        String id=identity.optString("item_id"),provider=identity.optString("provider"),instance="";
        if(id.isEmpty()||provider.isEmpty())return null;
        JSONArray mappings=collection.optJSONArray("provider_mappings");
        if(mappings!=null)for(int i=0;i<Math.min(32,mappings.length());i++){
            JSONObject map=mappings.optJSONObject(i);if(map==null||!"spotify".equals(map.optString("provider_domain"))||!map.optBoolean("available",true)||!id.equals(map.optString("item_id")))continue;
            String candidate=map.optString("provider_instance");
            if(!candidate.isEmpty()&&(provider.equals(candidate)||"spotify".equals(provider))){instance=candidate;break;}
        }
        // Direct catalog results may declare the domain and omit mappings.
        if(instance.isEmpty()&&"spotify".equals(provider))instance=provider;
        if(instance.isEmpty())return null;
        String name=clean(collection.optString("name"),160);
        if(name.isEmpty())return null;
        String suffix=clean(filter==null?"":filter,120);
        return new Request(instance,id,"artist:\""+name+"\""+(suffix.isEmpty()?"":" "+suffix));
    }
    static boolean exactCredit(JSONObject item,Request wanted) {
        JSONArray credits=item.optJSONArray("artists");if(credits==null)return false;
        for(int i=0;i<credits.length();i++){
            JSONObject artist=credits.optJSONObject(i);if(artist==null)continue;
            String provider=artist.optString("provider");
            if(wanted.id.equals(artist.optString("item_id"))&&(wanted.provider.equals(provider)||"spotify".equals(provider)))return true;
            JSONArray mappings=artist.optJSONArray("provider_mappings");
            if(mappings!=null)for(int j=0;j<Math.min(32,mappings.length());j++){
                JSONObject map=mappings.optJSONObject(j);if(map==null)continue;
                if("spotify".equals(map.optString("provider_domain"))&&wanted.id.equals(map.optString("item_id"))&&
                    (wanted.provider.equals(map.optString("provider_instance"))||"spotify".equals(wanted.provider)))return true;
            }
        }
        return false;
    }
    static JSONArray rows(JSONObject result,Request wanted) {
        JSONArray source=result.optJSONArray("tracks"),out=new JSONArray();HashSet<String> seen=new HashSet<>();
        if(source==null)return out;
        for(int i=0;i<Math.min(LIMIT,source.length());i++){
            JSONObject row=source.optJSONObject(i);if(row==null||!"track".equals(row.optString("media_type"))||!exactCredit(row,wanted))continue;
            String id=row.optString("item_id"),provider=row.optString("provider");
            if(!id.isEmpty()&&!provider.isEmpty()&&seen.add(provider+"\n"+id))out.put(row);
        }
        return out;
    }
}
