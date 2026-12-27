package org.haqt.android;
import java.util.Arrays;
import java.util.List;

public final class RokuCommandPolicyTest{
 static final String R="remote.demo_tv",P="media_player.demo_tv";
 static final List<String> APPS=Arrays.asList("HDMI 1","YouTube","Home","http://bad.example");
 static boolean ok(String service,String target,String command,String source,int fields){
   return RokuCommandPolicy.accepts(R,P,service,target,command,source,fields,APPS);
 }
 static void check(boolean expected, boolean actual){if(expected!=actual)throw new AssertionError("Roku policy validation mismatch");}
 public static void main(String[]args){
   for(String command:Arrays.asList("home","back","up","down","left","right","select","play","reverse","forward","replay","info","volume_up","volume_down","volume_mute"))
    check(true,ok("remote.send_command",R,command,null,2));
   for(String command:Arrays.asList("Lit_test","volumeUp","PowerOff","input_hdmi1","arbitrary",null))
    check(false,ok("remote.send_command",R,command,null,2));
   check(true,ok("remote.turn_on",R,null,null,1));
   check(true,ok("remote.turn_off",R,null,null,1));
   check(false,ok("remote.turn_off","remote.other",null,null,1));
   check(false,ok("remote.turn_off",R,"home",null,2));
   check(false,ok("remote.send_command",R,"up",null,3));
   check(false,ok("remote.send_command","remote.other","up",null,2));
   check(false,ok("remote.send_command",P,"up",null,2));
   check(false,ok("script.run",R,null,null,1));
   check(true,ok("media_player.select_source",P,null,"HDMI 1",2));
   check(true,ok("media_player.select_source",P,null,"Home",2));
   check(false,ok("media_player.select_source",P,null,"Unlisted app",2));
   check(false,ok("media_player.select_source",P,null,"http://bad.example",2));
   check(false,ok("media_player.select_source","media_player.other",null,"HDMI 1",2));
   check(false,ok("media_player.select_source",P,null,"HDMI 1",3));
   check(false,ok("media_player.play_media",P,null,"HDMI 1",2));
   System.out.println("Roku exact-target command and live-source policy checks passed");
 }
}
