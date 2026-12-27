package org.haqt.android;
import org.json.*;
import java.util.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
/** Validation mirrors the reviewed portable manifest. No target inference or executable content. */
final class AssistantPolicy {
 static final Set<String> PAGES=new HashSet<>(Arrays.asList("/history","/logbook","/energy","/map","/media-browser","/todo","/config"));
 static final Set<String> BLOCKED=new HashSet<>(Arrays.asList("entity_id","target","device_id","area_id","service","service_data","url","command","script","domain","action","api_key","token","password","secret","access_token","shell","file","path"));
 static boolean script(String s){return HomeApi.entity(s)&&s.startsWith("script.")&&!Arrays.asList("script.turn_on","script.turn_off","script.toggle","script.reload").contains(s);}
 static boolean field(String s){return s!=null&&s.matches("[a-z][a-z0-9_]{0,63}")&&!BLOCKED.contains(s)&&!s.matches(".*(?:secret|password|token|api_key).*");}
 static boolean text(Object x,int max){if(!(x instanceof String))return false;String s=(String)x;return s.length()<=max&&!s.matches("(?s).*[\\x00-\\x1f].*")&&!s.contains("{{")&&!s.contains("{%")&&!s.contains("}}")&&!s.contains("%}")&&!s.contains("[[[")&&!s.toLowerCase(Locale.ROOT).contains("<script")&&!s.matches("(?is).*(?:https?://|bearer\\s|password\\s*=|access_token\\s*=).*");}
 static boolean data(JSONObject p){if(p==null||p.length()<1||p.length()>12)return false;for(Iterator<String> i=p.keys();i.hasNext();){String k=i.next();Object v=p.opt(k);if(!field(k)||!(v instanceof Boolean||v instanceof Integer&&Math.abs((long)(Integer)v)<=1000000||text(v,500)))return false;}return true;}
 static boolean fields(JSONArray f){if(f==null||f.length()<1||f.length()>12)return false;Set<String> seen=new HashSet<>();for(int i=0;i<f.length();i++){JSONObject r=f.optJSONObject(i);if(r==null||!field(r.optString("name"))||!seen.add(r.optString("name"))||!text(r.opt("label"),80)||!(r.opt("required") instanceof Boolean))return false;String k=r.optString("kind");Object v=r.opt("default");if(k.equals("boolean")){if(!(v instanceof Boolean)||r.length()!=5)return false;}else if(k.equals("text")){if(!text(v,500)||r.length()!=5)return false;}else if(k.equals("select")){JSONArray choices=r.optJSONArray("choices");if(choices==null||choices.length()<1||choices.length()>32||r.length()!=6)return false;Set<String> opt=new HashSet<>();for(int j=0;j<choices.length();j++){Object x=choices.opt(j);if(!text(x,80)||((String)x).isEmpty()||!opt.add((String)x))return false;}if(!opt.contains(v))return false;}else return false;}return true;}
 static boolean formPayload(JSONArray fields,JSONObject values){if(!fields(fields)||values==null||values.length()>fields.length())return false;Set<String> permitted=new HashSet<>();for(int i=0;i<fields.length();i++){JSONObject r=fields.optJSONObject(i);String key=r.optString("name");permitted.add(key);Object value=values.opt(key);if(value==null){if(r.optBoolean("required"))return false;continue;}switch(r.optString("kind")){case "text":if(!text(value,500)||r.optBoolean("required")&&((String)value).trim().isEmpty())return false;break;case "boolean":if(!(value instanceof Boolean))return false;break;case "select":JSONArray choices=r.optJSONArray("choices");boolean found=false;for(int j=0;j<choices.length();j++)if(choices.optString(j).equals(value))found=true;if(!found)return false;break;default:return false;}}for(Iterator<String> keys=values.keys();keys.hasNext();)if(!permitted.contains(keys.next()))return false;return true;}
 static boolean approved(JSONObject a){
  if(a==null||!Boolean.TRUE.equals(a.opt("enabled"))||!Boolean.TRUE.equals(a.opt("confirmation")))return false;
  String kind=a.optString("kind"),type=a.optString("type");
  if(kind.equals("script-args")){if(a.length()!=6||!script(a.optString("service"))||!data(a.optJSONObject("data")))return false;}
  else if(kind.equals("script-form")){if(a.length()!=6||!script(a.optString("service"))||!fields(a.optJSONArray("fields")))return false;}
  else if(kind.equals("assist")){if(a.length()!=6||!a.optString("pipeline").matches("[A-Za-z0-9_-]{1,128}")||!(a.opt("voice") instanceof Boolean))return false;}
  else if(type.equals("assistant-insights")){if(a.length()!=7||!HomeApi.entity(a.optString("task_entity"))||!a.optString("task_entity").startsWith("ai_task.")||!text(a.opt("name"),160))return false;JSONArray rows=a.optJSONArray("entities");if(rows==null||rows.length()<1||rows.length()>64)return false;Set<String> seen=new HashSet<>();for(int i=0;i<rows.length();i++){JSONObject r=rows.optJSONObject(i);if(r==null||r.length()!=2||!HomeApi.entity(r.optString("entity"))||!r.optString("entity").matches("(?:light|switch|input_boolean|media_player|sensor|binary_sensor)\\.[a-z0-9_]+")||!text(r.opt("name"),160)||!seen.add(r.optString("entity")))return false;}}
  else return false;
  try{JSONObject base=new JSONObject(a.toString());base.remove("enabled");base.remove("review_id");byte[] dig=MessageDigest.getInstance("SHA-256").digest(canonical(base).getBytes(StandardCharsets.UTF_8));StringBuilder h=new StringBuilder();for(byte b:dig)h.append(String.format(Locale.ROOT,"%02x",b&255));return h.toString().equals(a.optString("review_id"));}catch(Exception e){return false;}
 }
 // Python json.dumps(sort_keys=True,ensure_ascii=True,separators=(',',':')) equivalent for bounded schema.
 static String canonical(Object value)throws JSONException{
  if(value instanceof JSONObject){JSONObject o=(JSONObject)value;TreeSet<String> keys=new TreeSet<>();o.keys().forEachRemaining(keys::add);StringBuilder out=new StringBuilder("{");for(String k:keys){if(out.length()>1)out.append(',');out.append(canonical(k)).append(':').append(canonical(o.get(k)));}return out.append('}').toString();}
  if(value instanceof JSONArray){JSONArray a=(JSONArray)value;StringBuilder out=new StringBuilder("[");for(int i=0;i<a.length();i++){if(i>0)out.append(',');out.append(canonical(a.get(i)));}return out.append(']').toString();}
  if(value instanceof String){StringBuilder out=new StringBuilder("\"");for(char c:((String)value).toCharArray()){if(c=='"'||c=='\\')out.append('\\').append(c);else if(c<32||c>126)out.append(String.format(Locale.ROOT,"\\u%04x",(int)c));else out.append(c);}return out.append('"').toString();}
  if(value instanceof Boolean||value instanceof Number)return value.toString();if(value==null||value==JSONObject.NULL)return "null";throw new JSONException("Unsupported literal");
 }
}
