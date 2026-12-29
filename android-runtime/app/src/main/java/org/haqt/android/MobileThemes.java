package org.haqt.android;

import android.content.Context;
import android.graphics.Color;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** A bounded, literal, offline catalog identical to the desktop theme presets. */
final class MobileThemes {
    static final String ASSET="haqt-theme-presets.json";
    static final String[] BASE_IDS={"system","light","dark","warm","imported"};
    static final String[] BASE_NAMES={"Follow system","Light","Dark","Warm amber","Imported dashboard appearance"};
    private final LinkedHashMap<String,Preset> items=new LinkedHashMap<>();
    static final class Preset {
        final String id,name,category,font;
        final boolean dark,segmented;
        final int page,panel,field,text,muted,primary,accent,secondary,border,radius;
        Preset(JSONObject o) throws Exception {
            id=o.getString("id");name=o.getString("name");category=o.getString("category");
            if(!id.matches("[a-z0-9][a-z0-9-]{0,63}")||name.isEmpty()||name.length()>64||category.isEmpty()||category.length()>64)
                throw new IllegalArgumentException("Invalid theme identity");
            dark=o.getBoolean("dark");segmented="segmented".equals(o.getString("layout_style"));
            font=o.getString("font_family");if(!font.equals("monospace")&&!font.equals("sans-serif"))throw new IllegalArgumentException("Invalid theme font");
            radius=o.getInt("radius");if(radius<0||radius>32)throw new IllegalArgumentException("Invalid theme radius");
            page=color(o,"background");panel=color(o,"card");field=color(o,"control");text=color(o,"text");muted=color(o,"muted");
            primary=color(o,"primary");accent=color(o,"accent");secondary=color(o,"secondary");border=color(o,"border");
        }
        private static int color(JSONObject o,String k)throws Exception{
            String v=o.getString(k);if(!v.matches("#[0-9a-fA-F]{6}"))throw new IllegalArgumentException("Invalid color");
            return Color.parseColor(v);
        }
        int onPrimary(){return contrast(primary,Color.BLACK)>=contrast(primary,Color.WHITE)?Color.BLACK:Color.WHITE;}
        String styleName(){return "HAQtTheme_"+id.replace('-','_');}
    }
    private static double luminance(int c){
        return .2126*linear(Color.red(c))+.7152*linear(Color.green(c))+.0722*linear(Color.blue(c));
    }
    private static double linear(int v){double x=v/255.;return x<=.04045?x/12.92:Math.pow((x+.055)/1.055,2.4);}
    static double contrast(int a,int b){double x=luminance(a),y=luminance(b);return (Math.max(x,y)+.05)/(Math.min(x,y)+.05);}
    static MobileThemes parse(String json)throws Exception{
        MobileThemes c=new MobileThemes();JSONArray rows=new JSONArray(json);
        if(rows.length()>160)throw new IllegalArgumentException("Theme catalog too large");
        for(int i=0;i<rows.length();i++){
            Preset p=new Preset(rows.getJSONObject(i));
            if(c.items.containsKey(p.id)||Arrays.asList(BASE_IDS).contains(p.id))throw new IllegalArgumentException("Duplicate theme ID");
            for(int fg:new int[]{p.text,p.muted,p.primary,p.accent,p.secondary})
                for(int bg:new int[]{p.page,p.panel,p.field})
                    if(contrast(fg,bg)<4.5)throw new IllegalArgumentException("Insufficient theme contrast");
            c.items.put(p.id,p);
        }
        return c;
    }
    static MobileThemes load(Context context){
        try(InputStream in=context.getAssets().open(ASSET)){
            return parse(new String(HomeApi.readBounded(in,220_000),StandardCharsets.UTF_8));
        }catch(Exception e){return new MobileThemes();}
    }
    Preset get(String id){return items.get(id);}
    List<Preset> all(){return Collections.unmodifiableList(new ArrayList<>(items.values()));}
    boolean valid(String id,boolean imported){
        if(id==null)return false;
        return items.containsKey(id)||(Arrays.asList(BASE_IDS).contains(id)&&(!id.equals("imported")||imported));
    }
    String resolve(String selected,int legacy,boolean imported,String defaultId){
        if(valid(selected,imported))return selected;
        if(legacy>=0&&legacy<BASE_IDS.length)return valid(BASE_IDS[legacy],imported)?BASE_IDS[legacy]:"system";
        if(valid(defaultId,imported))return defaultId;
        return imported?"imported":"system";
    }
    String name(String id){
        Preset p=get(id);if(p!=null)return p.name;
        int n=Arrays.asList(BASE_IDS).indexOf(id);return n>=0?BASE_NAMES[n]:"Follow system";
    }
}
