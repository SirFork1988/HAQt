package org.haqt.android;

import org.json.JSONArray;
import org.json.JSONObject;
import java.util.LinkedHashSet;
import java.util.Set;

/** Resolve the authenticated SDK identity to exactly one MA canonical player.
 * MA's protocol id is not always the player_id. Never match by visible name.
 * A transport connection alone is insufficient: the matching protocol and player
 * must be available before the app offers the output.
 */
final class LocalPlayerResolver {
    static final class Resolution {
        final String canonicalId;
        final boolean ready;
        Resolution(String canonicalId, boolean ready){this.canonicalId=canonicalId;this.ready=ready;}
    }
    static Resolution resolve(JSONArray players,String sdkId){
        if(players==null||sdkId==null||sdkId.isEmpty())return new Resolution("",false);
        Set<String> matches=new LinkedHashSet<>();
        Set<String> readyMatches=new LinkedHashSet<>();
        for(int i=0;i<Math.min(players.length(),500);i++){
            JSONObject p=players.optJSONObject(i);
            if(p==null)continue;
            String canonical=p.optString("player_id","");
            if(canonical.isEmpty())continue;
            boolean matched=canonical.equals(sdkId),protocolMatch=false,protocolAvailable=false;
            boolean hasSendspin=false;
            JSONArray protocols=p.optJSONArray("protocols");
            if(protocols!=null)for(int j=0;j<Math.min(protocols.length(),32);j++){
                JSONObject protocol=protocols.optJSONObject(j);
                if(protocol==null||!"sendspin".equals(protocol.optString("domain")))continue;
                hasSendspin=true;
                if(sdkId.equals(protocol.optString("protocol_id",""))){
                    protocolMatch=true;
                    protocolAvailable|=protocol.optBoolean("available",false);
                }
            }
            if(!matched&&!protocolMatch)continue;
            matches.add(canonical);
            // Direct-canonical compatibility when an older API lacks protocols.
            // On current servers require the actual Sendspin protocol to be online.
            boolean ready=p.optBoolean("enabled",true)&&p.optBoolean("available",false)
                &&(protocolMatch?protocolAvailable:!hasSendspin||sendspinAvailableForCanonical(protocols,canonical));
            if(ready)readyMatches.add(canonical);
        }
        // The server may retain a disconnected legacy public row after the same
        // cryptographic identity reconnects as a private mobile app player. An
        // unavailable alias is not a competing live output. Still reject two
        // distinct *available* matching outputs, and never accept name aliases.
        if(readyMatches.size()==1)return new Resolution(readyMatches.iterator().next(),true);
        if(readyMatches.size()>1)return new Resolution("",false);
        return new Resolution(matches.size()==1?matches.iterator().next():"",false);
    }
    static boolean matches(JSONObject p,String sdkId){
        if(p==null||sdkId==null||sdkId.isEmpty())return false;
        if(sdkId.equals(p.optString("player_id")))return true;
        JSONArray protocols=p.optJSONArray("protocols");
        if(protocols!=null)for(int i=0;i<Math.min(protocols.length(),32);i++){
            JSONObject q=protocols.optJSONObject(i);
            if(q!=null&&"sendspin".equals(q.optString("domain"))&&sdkId.equals(q.optString("protocol_id")))return true;
        }
        return false;
    }
    private static boolean sendspinAvailableForCanonical(JSONArray protocols,String canonical){
        if(protocols==null)return false;
        for(int i=0;i<Math.min(protocols.length(),32);i++){
            JSONObject p=protocols.optJSONObject(i);
            if(p!=null&&"sendspin".equals(p.optString("domain"))&&canonical.equals(p.optString("protocol_id"))&&p.optBoolean("available",false))return true;
        }
        return false;
    }
    private LocalPlayerResolver(){}
}
