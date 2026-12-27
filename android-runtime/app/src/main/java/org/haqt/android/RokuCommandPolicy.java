package org.haqt.android;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Bounded Roku commands only; this is not a generic remote or service adapter. */
final class RokuCommandPolicy {
    private static final Set<String> COMMANDS=Collections.unmodifiableSet(new HashSet<>(Arrays.asList(
        "home","back","up","down","left","right","select","play","reverse","forward","replay","info",
        "volume_up","volume_down","volume_mute")));
    static boolean managedService(String service){
        return "remote.send_command".equals(service)||"remote.turn_on".equals(service)||
            "remote.turn_off".equals(service)||"media_player.select_source".equals(service);
    }
    static boolean entity(String s,String domain){
        return s!=null && s.length()<=160 && s.matches(domain+"[.][a-z0-9_]+");
    }
    static boolean sourceLabel(String s){
        if(s==null||s.trim().isEmpty()||s.length()>160||s.contains("://"))return false;
        for(int i=0;i<s.length();i++)if(Character.isISOControl(s.charAt(i)))return false;
        return true;
    }
    static boolean accepts(String expectedRemote,String expectedPlayer,String service,String target,
                           String command,String source,int fields,List<String> sources){
        if(!entity(expectedRemote,"remote")||!entity(expectedPlayer,"media_player")||!managedService(service))return false;
        switch(service){
            case "remote.send_command":
                return fields==2 && expectedRemote.equals(target) && COMMANDS.contains(command) && source==null;
            case "remote.turn_on":case "remote.turn_off":
                return fields==1 && expectedRemote.equals(target) && command==null && source==null;
            case "media_player.select_source":
                return fields==2 && expectedPlayer.equals(target) && command==null && sourceLabel(source) &&
                    sources!=null && sources.contains(source);
            default:return false;
        }
    }
}
