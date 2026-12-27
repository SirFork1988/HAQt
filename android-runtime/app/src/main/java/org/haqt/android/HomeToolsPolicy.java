package org.haqt.android;
import org.json.*;
import java.time.Instant;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;
/** Narrow Home Tools protocol; no arbitrary URL, WebSocket command, service or target payload. */
final class HomeToolsPolicy {
 static final Map<String,String> ROUTES=new LinkedHashMap<>();static{ROUTES.put("/history","history");ROUTES.put("/logbook","logbook");ROUTES.put("/energy","energy");ROUTES.put("/map","map");ROUTES.put("/media-browser","media");ROUTES.put("/todo","todo");}
 static boolean tool(String t){return ROUTES.containsValue(t);}
 static boolean mutable(String t){return "todo".equals(t)||"media".equals(t);}
 static String route(JSONObject a){if(a==null)return null;if("home-tool".equals(a.optString("kind"))&&tool(a.optString("tool")))return a.optString("tool");if("web-page".equals(a.optString("kind")))return ROUTES.get(a.optString("path"));return null;}
 static boolean mutationReviewed(JSONObject a){String t=route(a);if(!mutable(t)||!"home-tool".equals(a.optString("kind"))||a.length()!=5||!Boolean.TRUE.equals(a.opt("enabled"))||!Boolean.TRUE.equals(a.opt("confirmation")))return false;try{JSONObject base=new JSONObject().put("kind","home-tool").put("tool",t).put("confirmation",true);byte[] sig=MessageDigest.getInstance("SHA-256").digest(AssistantPolicy.canonical(base).getBytes(StandardCharsets.UTF_8));StringBuilder out=new StringBuilder();for(byte b:sig)out.append(String.format(Locale.ROOT,"%02x",b&255));return out.toString().equals(a.optString("review_id"));}catch(Exception e){return false;}}
 static boolean keys(JSONObject a,String... allowed){if(a==null)return false;Set<String> k=new HashSet<>(Arrays.asList(allowed));for(Iterator<String> i=a.keys();i.hasNext();)if(!k.contains(i.next()))return false;return true;}
 static boolean range(JSONObject a){try{Instant s=Instant.parse(a.optString("start_time")),e=Instant.parse(a.optString("end_time"));long seconds=e.getEpochSecond()-s.getEpochSecond();return seconds>0&&seconds<=7*86400+1&&e.getEpochSecond()<=Instant.now().getEpochSecond()+300;}catch(Exception ex){return false;}}
 static boolean oneEntity(JSONObject a){JSONArray e=a.optJSONArray("entity_ids");return e!=null&&e.length()==1&&HomeApi.entity(e.optString(0));}
 static boolean mediaId(String id){return id!=null&&id.length()<=1500&&id.startsWith("media-source://")&&!id.matches("(?s).*[\\x00-\\x1f].*")&&!id.contains("../")&&!id.contains("%2e")&&!id.contains("%2E");}
 static boolean statId(String id){return id!=null&&id.length()<=180&&id.matches("[A-Za-z0-9_.:-]+");}
 static boolean query(String command,JSONObject a){if(a==null)return false;switch(command){
  case "get_states":case "energy/get_prefs":case "energy/info":case "recorder/list_statistic_ids":return a.length()==0;
  case "history/history_during_period":return a.length()==5&&keys(a,"start_time","end_time","entity_ids","minimal_response","no_attributes")&&range(a)&&oneEntity(a)&&Boolean.TRUE.equals(a.opt("minimal_response"))&&Boolean.TRUE.equals(a.opt("no_attributes"));
  case "logbook/get_events":return a.length()==3&&keys(a,"start_time","end_time","entity_ids")&&range(a)&&oneEntity(a);
  case "recorder/statistics_during_period":JSONArray ids=a.optJSONArray("statistic_ids"),types=a.optJSONArray("types");return a.length()==5&&keys(a,"start_time","end_time","statistic_ids","period","types")&&range(a)&&ids!=null&&ids.length()==1&&statId(ids.optString(0))&&Arrays.asList("hour","day").contains(a.optString("period"))&&types!=null&&types.length()==2&&"change".equals(types.optString(0))&&"sum".equals(types.optString(1));
  case "media_source/browse_media":return a.length()==0||a.length()==1&&keys(a,"media_content_id")&&mediaId(a.optString("media_content_id"));
  case "todo/item/list":return a.length()==1&&keys(a,"entity_id")&&HomeApi.entity(a.optString("entity_id"))&&a.optString("entity_id").startsWith("todo.");
  default:return false;
 }}
 static boolean inputText(Object x,int max){return x instanceof String&&!((String)x).trim().isEmpty()&&((String)x).length()<=max&&!((String)x).matches("(?s).*[\\x00-\\x1f].*");}
 static boolean optionalDate(JSONObject p){if(!p.has("due_date"))return true;try{return java.time.LocalDate.parse(p.optString("due_date")).toString().equals(p.optString("due_date"));}catch(Exception e){return false;}}
 static boolean invocation(String service,JSONObject p){if(p==null)return false;String target=p.optString("entity_id");if(!HomeApi.entity(target))return false;
  if("media_player.play_media".equals(service)){JSONObject media=p.optJSONObject("media");return target.startsWith("media_player.")&&p.length()==2&&keys(p,"entity_id","media")&&media!=null&&media.length()==2&&keys(media,"media_content_id","media_content_type")&&mediaId(media.optString("media_content_id"))&&media.optString("media_content_type").matches("[A-Za-z0-9_./+-]{1,100}");}
  if(!target.startsWith("todo.")||!inputText(p.opt("item"),500))return false;
  if("todo.remove_item".equals(service))return p.length()==2&&keys(p,"entity_id","item");
  if("todo.add_item".equals(service))return keys(p,"entity_id","item","due_date","description")&&optionalDate(p)&&(!p.has("description")||inputText(p.opt("description"),500));
  if("todo.update_item".equals(service))return p.length()>2&&keys(p,"entity_id","item","status","rename","due_date","description")&&(!p.has("status")||Arrays.asList("completed","needs_action").contains(p.optString("status")))&&(!p.has("rename")||inputText(p.opt("rename"),500))&&(!p.has("description")||inputText(p.opt("description"),500))&&optionalDate(p);
  return false;
 }
}
