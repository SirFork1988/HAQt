package org.haqt.android;

import android.app.Activity;
import android.app.AlertDialog;
import android.os.Bundle;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.WindowInsets;
import android.widget.*;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.*;
import org.json.*;

public final class MainActivity extends Activity {
    private static final Set<String> LITERAL = set(
        "light.turn_on","light.turn_off","light.toggle","switch.turn_on","switch.turn_off","switch.toggle",
        "input_boolean.turn_on","input_boolean.turn_off","input_boolean.toggle",
        "media_player.media_play_pause","media_player.media_play","media_player.media_pause",
        "media_player.media_next_track","media_player.media_previous_track","media_player.media_stop");
    private static final Set<String> SWITCHABLE = set("light","switch","input_boolean");
    private static final Set<String> NATIVE_ADDITIONS = set("light.turn_on","cover.open_cover","cover.close_cover",
        "select.select_option","input_select.select_option","media_player.volume_set");
    private static final Set<String> TYPES = set(
        "button","tile","entity","entities","sensor","gauge","glance","light","media-control","heading","grid",
        "vertical-stack","horizontal-stack","conditional","thermostat","empty","select","cover");
    private static final String ASSET="haqt-dashboard.json";
    private static final int MAX_STATES=96;
    private final Handler handler=new Handler(Looper.getMainLooper());
    private final ExecutorService coord=Executors.newSingleThreadExecutor();
    private final ExecutorService reads=Executors.newFixedThreadPool(8);
    private final ExecutorService commands=Executors.newSingleThreadExecutor();
    private final Map<String,JSONObject> states=new HashMap<>();
    private final List<JSONObject> dashboards=new ArrayList<>();
    private final List<JSONObject> views=new ArrayList<>();
    private final LinkedHashSet<String> musicEntities=new LinkedHashSet<>();
    private SecureStore store, musicStore;
    private volatile MusicApi musicApi;
    private final ExecutorService musicWorker=Executors.newSingleThreadExecutor();
    private final LinkedHashMap<String,JSONObject> maPlayers=new LinkedHashMap<>();
    private JSONArray maLibrary=new JSONArray(), maQueue=new JSONArray();
    private JSONObject maActiveQueue;
    private boolean maBusy=false, maQueueOpen=false;
    private String maPlayer="", maType="tracks", maFilter="", maStatus="Music Assistant isn’t connected";
    private int maOffset=0;
    private volatile int maGeneration=0;
    private static final int MA_PAGE=24;
    private volatile HomeApi api;
    private JSONObject manifest;
    private String appName="HAQt", loadProblem=null, status="Not connected";
    private int dash=0, view=0;
    private volatile int generation=0;
    private boolean music=false, showMusic=false, loading=false, active=false, commandBusy=false;
    private ScrollView scroll;
    private LinearLayout root, body;
    private TextView connection;
    private int page, panel, field, text, muted, accent, onAccent, border;
    private final Runnable poll=new Runnable() { @Override public void run() {
        if (!active) return; refresh(false); if(showMusic&&music)refreshMusic(false); handler.postDelayed(this,20000);
    }};

    private static Set<String> set(String... v) { return new HashSet<>(Arrays.asList(v)); }
    private static String domain(String e) { return e.substring(0,e.indexOf('.')); }
    private int dp(float n) { return Math.round(getResources().getDisplayMetrics().density*n); }
    @Override public void onCreate(Bundle b) {
        super.onCreate(b);
        store=new SecureStore(this);musicStore=new SecureStore(this,"ma");

        if (b!=null) { dash=b.getInt("dash"); view=b.getInt("view"); showMusic=b.getBoolean("music"); }
        try (InputStream in=getAssets().open(ASSET)) {
            manifest=new JSONObject(new String(HomeApi.readBounded(in,4_000_000),StandardCharsets.UTF_8));
            if (manifest.optInt("schema")!=1) throw new IllegalStateException();
            JSONObject identity=manifest.optJSONObject("app");
            if (identity!=null) appName=label(identity.optString("name","HAQt"),80);
            JSONObject caps=manifest.optJSONObject("capabilities");
            music=caps!=null&&caps.optBoolean("music_assistant",false);
            JSONArray data=manifest.optJSONArray("dashboards");
            if(data==null) throw new IllegalStateException();
            for(int i=0;i<Math.min(64,data.length());i++) {
                JSONObject d=data.optJSONObject(i);
                if(d==null||d.optJSONArray("views")==null||d.optJSONArray("views").length()==0) continue;
                dashboards.add(d);
                JSONArray vv=d.optJSONArray("views");
                for(int j=0;j<Math.min(128,vv.length());j++) {
                    JSONObject w=vv.optJSONObject(j);
                    if(w!=null) entities(w.optJSONArray("cards"),musicEntities,true,0);
                }
            }
            if(dashboards.isEmpty()) throw new IllegalStateException();
        } catch(Exception e) { loadProblem="This app’s dashboard could not be loaded. Rebuild with a valid HAQt dashboard export."; }
        setTheme(darkStyle()?android.R.style.Theme_Material_NoActionBar:android.R.style.Theme_Material_Light_NoActionBar);
        try {
            JSONObject saved=store.open();
            if (saved!=null) {
                api=new HomeApi(saved.getString("origin"),saved.getString("token"));
                status="Connecting to Home Assistant";
            }
        } catch(Exception e) { status="Saved connection could not be opened. Enter it again."; }
        if(music)try {
            JSONObject saved=musicStore.open();
            if(saved!=null) {musicApi=new MusicApi(saved.getString("origin"),saved.getString("token"));maStatus="Connecting to Music Assistant";}
        }catch(Exception e){maStatus="Saved Music Assistant connection could not be opened. Enter it again.";}
        loadViews();
        render(false);
    }
    @Override protected void onSaveInstanceState(Bundle b) {
        super.onSaveInstanceState(b); b.putInt("dash",dash);b.putInt("view",view);b.putBoolean("music",showMusic);
    }
    @Override protected void onStart() {
        super.onStart();active=true;handler.removeCallbacks(poll);handler.post(poll);
    }
    @Override protected void onStop() {
        active=false;handler.removeCallbacks(poll);super.onStop();
    }
    @Override protected void onDestroy() {
        generation++;maGeneration++;handler.removeCallbacksAndMessages(null);coord.shutdownNow();reads.shutdownNow();commands.shutdownNow();musicWorker.shutdownNow();super.onDestroy();
    }
    private void loadViews() {
        views.clear();
        if (dashboards.isEmpty()) return;
        dash=Math.min(Math.max(0,dash),dashboards.size()-1);
        JSONArray x=dashboards.get(dash).optJSONArray("views");
        for(int i=0;i<Math.min(128,x.length());i++) if(x.optJSONObject(i)!=null) views.add(x.optJSONObject(i));
        view=Math.max(0,Math.min(view,views.size()-1));
    }
    private JSONObject exportedPalette(){return manifest==null?null:manifest.optJSONObject("appearance");}
    private int appearanceMode(){return store.settings.getInt("appearance",exportedPalette()==null?0:4);}
    private int themeColor(JSONObject p,String key,int fallback){
        String v=p.optString(key,"");return v.matches("#[0-9a-fA-F]{6}")?Color.parseColor(v):fallback;
    }
    private boolean darkStyle() {
        int mode=appearanceMode();
        if(mode==4&&exportedPalette()!=null){int b=themeColor(exportedPalette(),"background",Color.WHITE);return (Color.red(b)*299+Color.green(b)*587+Color.blue(b)*114)<128000;}

        return mode==2 || mode==3 || mode==0 && (getResources().getConfiguration().uiMode&Configuration.UI_MODE_NIGHT_MASK)==Configuration.UI_MODE_NIGHT_YES;
    }
    private void palette() {
        boolean dark=darkStyle();
        page=Color.parseColor(dark?"#101520":"#F1F4F9");panel=Color.parseColor(dark?"#1A2332":"#FFFFFF");
        field=Color.parseColor(dark?"#26334A":"#DEE8FA");text=Color.parseColor(dark?"#EFF4FF":"#182233");
        muted=Color.parseColor(dark?"#B2BECF":"#4C5C73");accent=Color.parseColor(dark?"#9FC1FF":"#1B55A5");
        onAccent=Color.parseColor(dark?"#122443":"#FFFFFF");border=Color.parseColor(dark?"#314058":"#CCD6E6");
        if(appearanceMode()==3) {
            page=Color.parseColor("#100C11");panel=Color.parseColor("#211526");field=Color.parseColor("#3B293F");
            text=Color.parseColor("#FFF0DC");muted=Color.parseColor("#D5B7DC");accent=Color.parseColor("#FFAD73");
            onAccent=Color.parseColor("#241123");border=Color.parseColor("#654261");
        }
        JSONObject p=exportedPalette();
        if(appearanceMode()==4&&p!=null){
            page=themeColor(p,"background",page);panel=themeColor(p,"card",panel);field=themeColor(p,"control",field);
            text=themeColor(p,"text",text);muted=themeColor(p,"muted",muted);accent=themeColor(p,"primary",themeColor(p,"accent",accent));border=themeColor(p,"border",border);
            onAccent=(Color.red(accent)*299+Color.green(accent)*587+Color.blue(accent)*114)>145000?Color.BLACK:Color.WHITE;
        }
        getWindow().setStatusBarColor(page);getWindow().setNavigationBarColor(page);
        int flags=dark?0:View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR|View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
        getWindow().getDecorView().setSystemUiVisibility(flags);
    }
    private GradientDrawable box(int c,int radius,int stroke) {
        GradientDrawable g=new GradientDrawable();g.setColor(c);g.setCornerRadius(dp(appearanceMode()==4&&exportedPalette()!=null?Math.max(0,Math.min(32,exportedPalette().optInt("radius",radius))):radius));
        if (stroke!=0) g.setStroke(dp(1),stroke);return g;
    }
    private LinearLayout vertical() {
        LinearLayout v=new LinearLayout(this);v.setOrientation(LinearLayout.VERTICAL);return v;
    }
    private LinearLayout horizontal() {
        LinearLayout v=new LinearLayout(this);v.setOrientation(LinearLayout.HORIZONTAL);v.setGravity(Gravity.CENTER_VERTICAL);return v;
    }
    private TextView word(String value,int size,int color,boolean bold) {
        TextView t=new TextView(this);t.setText(value);t.setTextSize(scaledFont(size));t.setTextColor(color);
        t.setTypeface(portableFont(bold));return t;
    }
    private Typeface portableFont(boolean bold){
        String family=appearanceMode()==4&&exportedPalette()!=null?exportedPalette().optString("font_family",""):"";
        if(!family.matches("[A-Za-z0-9 ._-]{0,100}"))family="";
        return Typeface.create(family.isEmpty()?"sans-serif":family,bold?Typeface.BOLD:Typeface.NORMAL);
    }
    private float scaledFont(int base){return appearanceMode()==4&&exportedPalette()!=null?base*Math.max(10,Math.min(24,exportedPalette().optInt("font_size",13)))/13f:base;}
    private Button button(String name,boolean filled,Runnable tap) {
        Button b=new Button(this);b.setText(name);b.setAllCaps(false);b.setTextSize(scaledFont(14));b.setTypeface(portableFont(true));
        b.setMinHeight(dp(48));b.setMinWidth(dp(48));b.setPadding(dp(11),dp(3),dp(11),dp(3));
        b.setTextColor(filled?onAccent:text);
        b.setBackground(box(filled?accent:field,12,0));b.setOnClickListener(v->tap.run());return b;
    }
    private void append(LinearLayout p, View child,int gap) {
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);
        if(p.getChildCount()>0) lp.topMargin=dp(gap);
        p.addView(child,lp);
    }
    private void addWeighted(LinearLayout p,View child,int gap) {
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,-2,1);
        if(p.getChildCount()>0)lp.setMarginStart(dp(gap));
        p.addView(child,lp);
    }
    private void addButtonStrip(LinearLayout p,ArrayList<Button> buttons) {
        if(buttons.isEmpty())return;
        HorizontalScrollView row=new HorizontalScrollView(this);row.setHorizontalScrollBarEnabled(false);
        row.setFillViewport(false);
        LinearLayout items=horizontal();
        for(Button b:buttons) {
            LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-2,-2);
            if(items.getChildCount()>0)lp.setMarginStart(dp(7));items.addView(b,lp);
        }
        row.addView(items,new HorizontalScrollView.LayoutParams(-2,-2));append(p,row,7);
    }
    private void render(boolean keep) {
        int old=keep&&scroll!=null?scroll.getScrollY():0;
        palette();
        root=vertical();root.setBackgroundColor(page);
        root.setOnApplyWindowInsetsListener((v,insets)->{
            if(Build.VERSION.SDK_INT>=30) {
                android.graphics.Insets i=insets.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout());
                v.setPadding(i.left,i.top,i.right,i.bottom);
            }
            return insets;
        });
        scroll=new ScrollView(this);scroll.setFillViewport(true);scroll.setClipToPadding(false);
        LinearLayout center=vertical(); center.setGravity(Gravity.CENTER_HORIZONTAL);
        body=vertical();body.setPadding(dp(14),dp(10),dp(14),dp(24));
        int width=getResources().getConfiguration().screenWidthDp;
        center.addView(body,new LinearLayout.LayoutParams(width>980?dp(960):-1,-2));
        scroll.addView(center);root.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
        setContentView(root);root.requestApplyInsets();
        append(body,word(appName,28,text,true),0);
        connection=word(status,14,muted,false);append(body,connection,4);
        ArrayList<Button> tools=new ArrayList<>();
        tools.add(button("Connection",api==null,()->connect()));
        tools.add(button("Refresh",false,()->refresh(true)));
        tools.add(button("Appearance",false,()->chooseTheme()));
        tools.add(button("Compatibility",false,()->compatibility()));
        addButtonStrip(body,tools);
        if(loadProblem!=null) {append(body,word(loadProblem,16,text,false),14);return;}
        if(api==null) {
            TextView help=word("Use Connection to pair this phone with your HTTPS Home Assistant server.",15,muted,false);
            append(body,help,12);
        }
        ArrayList<Button> tabs=new ArrayList<>();
        for(int i=0;i<dashboards.size();i++) {
            final int n=i;
            tabs.add(button(label(dashboards.get(i).optString("title","Dashboard"),80),!showMusic&&i==dash,
                ()->{ if(showMusic||dash!=n){showMusic=false;dash=n;view=0;loadViews();navigate();} }));
        }
        if(music) tabs.add(button("Music",showMusic,()->{if(!showMusic){showMusic=true;navigate();}}));
        if(tabs.size()>1)addButtonStrip(body,tabs);
        if(showMusic&&music) {
            renderMusic();
        } else if(!views.isEmpty()) {
            ArrayList<Button> subtabs=new ArrayList<>();
            for(int i=0;i<views.size();i++) {
                final int n=i;
                subtabs.add(button(label(views.get(i).optString("title","View"),80),i==view,
                    ()->{if(view!=n){view=n;navigate();}}));
            }
            if(subtabs.size()>1)addButtonStrip(body,subtabs);
            JSONObject curr=views.get(view);
            append(body,word(label(curr.optString("title","Dashboard"),100),23,text,true),15);
            JSONArray cards=curr.optJSONArray("cards");
            if(cards==null||cards.length()==0) append(body,word("No compatible cards in this view.",15,muted,false),10);
            else renderCards(body,cards,width>=700?2:1,0);
        }
        if(old>0)scroll.post(()->scroll.scrollTo(0,old));
    }
    private void navigate() {
        generation++; loading=false; status=api==null?"Not connected":"Updating this view";
        render(false); refresh(false);if(showMusic&&music)refreshMusic(true);
    }
    private void setStatus(String value) { status=value;if(connection!=null)connection.setText(value); }
    private void chooseTheme() {
        String[] names=exportedPalette()==null?new String[]{"Follow system","Light","Dark","Warm amber"}:new String[]{"Follow system","Light","Dark","Warm amber","Imported dashboard appearance"};
        new AlertDialog.Builder(this).setTitle("Appearance").setSingleChoiceItems(names,appearanceMode(),
            (d,n)->{store.settings.edit().putInt("appearance",n).apply();d.dismiss();recreate();})
            .setNegativeButton("Cancel",null).show();
    }
    private void compatibility() {
        StringBuilder message=new StringBuilder("Native Home Assistant controls. Unsupported dashboard extensions do not run.\n");
        JSONObject compat=manifest==null?null:manifest.optJSONObject("compatibility");
        if(compat!=null) {
            for(String kind:new String[]{"exported_cards","omitted"}) {
                JSONObject data=compat.optJSONObject(kind);
                if(data==null||data.length()==0)continue;
                message.append("\n").append("omitted".equals(kind)?"Not exported":"Exported").append("\n");
                Iterator<String> it=data.keys();int count=0;
                while(it.hasNext()&&count++<50) {
                    String key=it.next();
                    if(key.matches("[a-zA-Z0-9_:.-]{1,80}")) message.append("• ").append(key.replace('_',' ')).append(": ").append(data.optInt(key)).append("\n");
                }
            }
        }
        if(music) message.append("\nMusic Assistant connects directly for library, queue viewing, and selected-player controls. Server provider configuration and offline downloads are not included.");
        new AlertDialog.Builder(this).setTitle("Compatibility").setMessage(message).setPositiveButton("Done",null).show();
    }
    private void connect() {
        LinearLayout c=vertical();c.setPadding(dp(22),dp(5),dp(22),dp(5));
        EditText origin=new EditText(this);origin.setSingleLine(true);origin.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_URI);
        origin.setHint("https://your-home-assistant:8443");origin.setSaveEnabled(false);
        if(api!=null)origin.setText(api.origin);
        EditText token=new EditText(this);token.setSingleLine(true);
        token.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD);
        token.setHint("Home Assistant access token");token.setSaveEnabled(false);
        token.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
        TextView hint=new TextView(this);
        hint.setText("Create a long-lived access token in your Home Assistant profile. Paste it here on this phone, not into a dashboard export. It is encrypted locally.");
        append(c,origin,8);append(c,token,8);append(c,hint,8);
        AlertDialog.Builder b=new AlertDialog.Builder(this).setTitle("Home Assistant connection").setView(c)
            .setPositiveButton("Test and save",null).setNegativeButton("Cancel",null);
        if(api!=null)b.setNeutralButton("Forget",(d,k)->forget());
        AlertDialog d=b.create();
        d.show();
        if(d.getWindow()!=null)d.getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE);
        Button save=d.getButton(AlertDialog.BUTTON_POSITIVE);
        save.setOnClickListener(v->{
            final HomeApi next;
            String raw=token.getText().toString().trim();
            try { next=new HomeApi(origin.getText().toString(),raw); }
            catch(IllegalArgumentException e){hint.setText(e.getMessage());return;}
            save.setEnabled(false);hint.setText("Checking the Home Assistant connection…");
            commands.execute(()->{
                String error=null;
                try { next.verify();store.save(next.origin,raw); }
                catch(Exception e){error=e instanceof java.io.IOException?e.getMessage():"Could not securely save the connection.";}
                final String result=error;
                handler.post(()->{
                    if(isDestroyed())return;
                    if(result!=null) { if(d.isShowing()){hint.setText(result);save.setEnabled(true);} return; }
                    api=next;states.clear();generation++;loading=false;status="Connected to Home Assistant";
                    token.setText("");d.dismiss();render(false);refresh(false);
                });
            });
        });
    }
    private void forget() {
        new AlertDialog.Builder(this).setTitle("Forget this connection?")
            .setMessage("This removes the saved connection from this phone. To disable the token, revoke it in your Home Assistant profile.")
            .setNegativeButton("Cancel",null).setPositiveButton("Forget",(d,w)->{
                store.forget();api=null;states.clear();generation++;loading=false;status="Not connected";render(false);
            }).show();
    }
    private static String label(String x,int max) {
        if(x==null)return "";
        String clean=x.replaceAll("[\\p{Cntrl}&&[^\\n\\t]]","");
        return clean.length()<=max?clean:clean.substring(0,max)+"…";
    }
    private static boolean available(JSONObject s) {
        if(s==null)return false;String a=s.optString("state","");
        return !a.isEmpty()&&!a.equals("unknown")&&!a.equals("unavailable");
    }
    private static JSONObject attrs(JSONObject s) {
        JSONObject a=s==null?null:s.optJSONObject("attributes");return a==null?new JSONObject():a;
    }
    private String name(JSONObject cfg,String e) {
        String result=cfg==null?"":cfg.optString("name",cfg.optString("title",""));
        if(result.isEmpty()) result=attrs(states.get(e)).optString("friendly_name",e==null?"":e);
        return label(result,100);
    }
    private static void entities(JSONArray cards,Set<String> out,boolean onlyMusic,int depth) {
        if(cards==null||depth>12||out.size()>=MAX_STATES)return;
        for(int i=0;i<Math.min(400,cards.length())&&out.size()<MAX_STATES;i++) addEntities(cards.optJSONObject(i),out,onlyMusic,depth);
    }
    private static void addEntity(String s,Set<String> out,boolean music) {
        if(out.size()<MAX_STATES&&HomeApi.entity(s)&&(!music||"media_player".equals(domain(s))))out.add(s);
    }
    private static void addEntities(JSONObject c,Set<String> out,boolean music,int depth) {
        if(c==null||depth>12||out.size()>=MAX_STATES)return;
        addEntity(c.optString("entity",""),out,music);
        JSONArray rows=c.optJSONArray("entities");
        if(rows!=null) for(int i=0;i<Math.min(300,rows.length());i++){
            JSONObject x=rows.optJSONObject(i);if(x!=null)addEntity(x.optString("entity"),out,music);
        }
        if(!music)collectConditions(c.optJSONArray("conditions"),out,0);
        entities(c.optJSONArray("cards"),out,music,depth+1);
        addEntities(c.optJSONObject("card"),out,music,depth+1);
    }
    private static void collectConditions(JSONArray a,Set<String> out,int depth) {
        if(a==null||depth>12)return;
        for(int i=0;i<Math.min(32,a.length());i++){
            JSONObject x=a.optJSONObject(i);if(x==null)continue;
            addEntity(x.optString("entity"),out,false);
            collectConditions(x.optJSONArray("conditions"),out,depth+1);
        }
    }
    private void refresh(boolean manual) {
        if(api==null){if(manual)connect();return;}
        if(loading)return;
        final HomeApi source=api; final int stamp=generation;
        Set<String> needed=new LinkedHashSet<>();
        if(showMusic&&music)needed.addAll(musicEntities);
        else if(!views.isEmpty())entities(views.get(view).optJSONArray("cards"),needed,false,0);
        loading=true;
        if(manual)setStatus("Refreshing Home Assistant…");
        coord.execute(()->{
            if(stamp!=generation||source!=api)return;
            Map<String,Future<JSONObject>> tasks=new LinkedHashMap<>();
            for(String e:needed) tasks.put(e,reads.submit(()->source.state(e)));
            Map<String,JSONObject> data=new HashMap<>();
            for(Map.Entry<String,Future<JSONObject>> task:tasks.entrySet()){
                try{data.put(task.getKey(),task.getValue().get(9,TimeUnit.SECONDS));}
                catch(Exception ex){task.getValue().cancel(true);}
            }
            final String next=tasks.isEmpty()?"Connected • no entities in this view":data.isEmpty()?"Could not read this view. Check access and network."
                :"Connected • "+data.size()+"/"+tasks.size()+" entities";
            handler.post(()->{
                if(isDestroyed()||stamp!=generation||source!=api)return;
                loading=false;
                boolean different=false;
                for(String e:needed) {
                    JSONObject old=states.get(e), now=data.get(e);
                    if(!same(old,now))different=true;
                    if(now==null)states.remove(e);else states.put(e,now);
                }
                status=next;
                if(different)render(true);else setStatus(next);
            });
        });
    }
    private static boolean same(JSONObject a,JSONObject b) {
        if(a==null||b==null)return a==b;
        return a.optString("state").equals(b.optString("state"))&&attrs(a).toString().equals(attrs(b).toString());
    }
    private void renderCards(LinearLayout into,JSONArray raw,int cols,int depth) {
        if(depth>12||raw==null)return;
        LinearLayout row=null; int pos=0;
        for(int i=0;i<Math.min(raw.length(),300);i++){
            JSONObject c=raw.optJSONObject(i);
            if(c==null)continue;
            View rendered=card(c,depth+1);
            if(rendered==null)continue;
            boolean full=cols==1||"heading".equals(c.optString("type"))||"vertical-stack".equals(c.optString("type"));
            if(full){
                if(row!=null&&pos<cols){while(pos++<cols)addWeighted(row,new View(this),8);}
                row=null;pos=0;append(into,rendered,10);continue;
            }
            if(row==null){row=horizontal();row.setGravity(Gravity.TOP);append(into,row,10);}
            addWeighted(row,rendered,8);
            if(++pos==cols){row=null;pos=0;}
        }
        if(row!=null&&pos<cols)while(pos++<cols)addWeighted(row,new View(this),8);
    }
    private LinearLayout surface() {
        LinearLayout p=vertical();p.setPadding(dp(13),dp(12),dp(13),dp(12));p.setBackground(box(panel,14,border));return p;
    }
    private View card(JSONObject c,int depth) {
        if(depth>12)return null;
        String kind=c.optString("type"), e=c.optString("entity","");
        if(!TYPES.contains(kind))return null;
        switch(kind) {
            case "empty":return null;
            case "heading":return word(label(c.optString("heading",c.optString("title","Section")),120),17,text,true);
            case "conditional":
                JSONArray conditions=c.optJSONArray("conditions");JSONObject nested=c.optJSONObject("card");
                return nested!=null&&conditions!=null&&conditions.length()>0&&conditionList(conditions,true,0)?card(nested,depth+1):null;
            case "vertical-stack":case "horizontal-stack":case "grid":{
                LinearLayout list=vertical();String title=c.optString("title","");
                if(!title.isEmpty())append(list,word(label(title,120),17,text,true),0);
                int max=getResources().getConfiguration().screenWidthDp>=700?3:2;
                int n=kind.equals("vertical-stack")?1:kind.equals("horizontal-stack")?max:Math.max(1,Math.min(max,c.optInt("columns",max)));
                renderCards(list,c.optJSONArray("cards"),n,depth+1);return list.getChildCount()==0?null:list;
            }
            case "entities":case "glance":{
                JSONArray rows=c.optJSONArray("entities");
                if(rows==null)return null;
                LinearLayout p=surface();
                if(c.has("title"))append(p,word(label(c.optString("title"),100),17,text,true),0);
                for(int i=0;i<Math.min(rows.length(),96);i++){
                    JSONObject r=rows.optJSONObject(i);
                    if(r!=null&&HomeApi.entity(r.optString("entity")))append(p,entityRow(r,r.optString("entity"),false),7);
                }
                return p;
            }
            case "media-control":return HomeApi.entity(e)&&"media_player".equals(domain(e))?player(e,c):null;
            default:
                if(!HomeApi.entity(e))return null;
                LinearLayout p=surface();
                append(p,entityRow(c,e,true),0);
                if("gauge".equals(kind)) {
                    ProgressBar bar=new ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal);
                    double low=c.optDouble("min",0),high=c.optDouble("max",100);
                    double value=states.containsKey(e)?states.get(e).optDouble("state",Double.NaN):Double.NaN;
                    if(high>low&&Double.isFinite(value))bar.setProgress((int)Math.max(0,Math.min(100,Math.round((value-low)*100/(high-low)))));
                    append(p,bar,5);
                }
                addFeatures(p,c,e);
                return p;
        }
    }
    private View entityRow(JSONObject c,String e,boolean title) {
        JSONObject s=states.get(e);
        LinearLayout line=horizontal();
        line.setMinimumHeight(dp(46));
        LinearLayout names=vertical();names.setPadding(0,0,dp(8),0);
        String n=name(c,e);
        append(names,word(n,title?16:14,text,true),0);
        if(c.optBoolean("show_state",true)) append(names,word(display(s),13,muted,false),2);
        line.addView(names,new LinearLayout.LayoutParams(0,-2,1));
        JSONObject action=c.optJSONObject("tap_action");
        String kind=action==null?"default":action.optString("kind","none");
        if("service".equals(kind)) {
            boolean permitted=validateLiteral(action)!=null;
            Button run=button(permitted?"Run":"Not enabled",true,()->literal(action));
            run.setEnabled(permitted&&api!=null);
            run.setContentDescription(permitted?"Run "+n:"Action unavailable for "+n);
            line.addView(run,new LinearLayout.LayoutParams(-2,-2));
        } else if(!"none".equals(kind)) {
            boolean toggle=(kind.equals("toggle")||kind.equals("default"))&&SWITCHABLE.contains(domain(e));
            Button control=button(toggle?"Toggle":"Details",false,()->{
                if(toggle)invoke(domain(e)+".toggle",entityPayload(e),null);
                else details(e,n);
            });
            control.setEnabled(!toggle||available(s));
            control.setContentDescription((toggle?"Toggle ":"Details for ")+n);
            line.addView(control,new LinearLayout.LayoutParams(-2,-2));
        }
        return line;
    }
    private static String display(JSONObject s) {
        if(s==null)return "—";
        String raw=label(s.optString("state","unknown"),70);
        String unit=label(attrs(s).optString("unit_of_measurement",""),24);
        return unit.isEmpty()?raw:raw+" "+unit;
    }
    private void addFeatures(LinearLayout p,JSONObject c,String e) {
        JSONArray features=c.optJSONArray("features");
        if(features==null)return;
        Set<String> have=new HashSet<>();
        for(int i=0;i<Math.min(features.length(),12);i++){
            JSONObject item=features.optJSONObject(i);if(item==null)continue;
            String f=item.optString("type");if(!have.add(f))continue;
            if("light".equals(domain(e))&&("light-brightness".equals(f)||"light-color-temp".equals(f))) {
                if(available(states.get(e)))addLightSlider(p,e,"light-color-temp".equals(f));
            } else if("select-options".equals(f)&&("select".equals(domain(e))||"input_select".equals(domain(e)))) {
                if(available(states.get(e)))append(p,button("Choose option",false,()->options(e)),5);
            } else if("cover-open-close".equals(f)&&"cover".equals(domain(e))&&available(states.get(e))) {
                ArrayList<Button> bs=new ArrayList<>();
                bs.add(button("Open",false,()->confirmNative("Open "+name(c,e),"cover.open_cover",entityPayload(e))));
                bs.add(button("Close",false,()->confirmNative("Close "+name(c,e),"cover.close_cover",entityPayload(e))));
                addButtonStrip(p,bs);
            } else if("toggle".equals(f)&&SWITCHABLE.contains(domain(e))&&c.optJSONObject("tap_action")!=null&&"details".equals(c.optJSONObject("tap_action").optString("kind"))) {
                Button b=button("Toggle",false,()->invoke(domain(e)+".toggle",entityPayload(e),null));
                b.setEnabled(available(states.get(e)));append(p,b,5);
            }
        }
    }
    private void details(String e,String title) {
        JSONObject s=states.get(e);
        LinearLayout in=vertical();in.setPadding(dp(20),dp(10),dp(20),dp(10));
        append(in,word("State: "+display(s),16,Color.GRAY,false),0);
        if(HomeApi.entity(e)&&"light".equals(domain(e))&&available(s)){
            addLightSlider(in,e,false);addLightSlider(in,e,true);
        }
        if(HomeApi.entity(e)&&("select".equals(domain(e))||"input_select".equals(domain(e)))&&available(s))
            append(in,button("Choose option",false,()->options(e)),7);
        new AlertDialog.Builder(this).setTitle(title).setView(in).setPositiveButton("Done",null).show();
    }
    private void addLightSlider(LinearLayout p,String e,boolean temperature) {
        JSONObject a=attrs(states.get(e));int min,max,initial;
        if(temperature) {
            min=a.optInt("min_color_temp_kelvin",-1);max=a.optInt("max_color_temp_kelvin",-1);
            if(min<1200||max>12000||max<=min)return;
            initial=a.optInt("color_temp_kelvin",(min+max)/2);
        } else {
            if(!a.has("brightness")&&!hasColorMode(a)) return;
            min=1;max=100;initial=Math.max(1,a.optInt("brightness",128)*100/255);
        }
        final String key=temperature?"color_temp_kelvin":"brightness_pct";
        final String caption=temperature?"Color temperature":"Brightness";
        append(p,word(caption,13,muted,false),5);
        SeekBar slider=new SeekBar(this);slider.setMax(max-min);slider.setProgress(Math.max(0,Math.min(max-min,initial-min)));
        slider.setContentDescription(caption);append(p,slider,2);
        boolean off=states.containsKey(e)&&"off".equals(states.get(e).optString("state"));
        Button apply=button(off?"Turn on at this setting":temperature?"Set white tone":"Set brightness",false,()->{
            JSONObject data=entityPayload(e);
            put(data,key,min+slider.getProgress());invoke("light.turn_on",data,null);
        });
        append(p,apply,2);
    }
    private static boolean hasColorMode(JSONObject attrs) {
        JSONArray modes=attrs.optJSONArray("supported_color_modes");if(modes==null)return false;
        for(int i=0;i<modes.length();i++)if(!Arrays.asList("onoff","unknown").contains(modes.optString(i)))return true;
        return false;
    }
    private void options(String e) {
        JSONArray raw=attrs(states.get(e)).optJSONArray("options");
        if(raw==null)return;
        ArrayList<String> values=new ArrayList<>();
        for(int i=0;i<Math.min(raw.length(),100);i++) {
            String v=raw.optString(i,"");if(!v.isEmpty()&&v.length()<=160)values.add(v);
        }
        if(values.isEmpty())return;
        CharSequence[] titles=new CharSequence[values.size()];for(int i=0;i<values.size();i++)titles[i]=label(values.get(i),160);
        new AlertDialog.Builder(this).setTitle("Choose option").setItems(titles,(d,n)->{
            JSONObject input=entityPayload(e);put(input,"option",values.get(n));invoke(domain(e)+".select_option",input,null);
        }).setNegativeButton("Cancel",null).show();
    }
    private View player(String e,JSONObject cfg) {
        LinearLayout card=surface();
        JSONObject s=states.get(e),a=attrs(s);String title=name(cfg,e);
        append(card,word(title,16,text,true),0);
        String playing=a.optString("media_title","");if(playing.isEmpty())playing=display(s);
        append(card,word(label(playing,130),14,text,false),5);
        String artist=label(a.optString("media_artist",""),110);if(!artist.isEmpty())append(card,word(artist,13,muted,false),3);
        int features=a.optInt("supported_features",0);boolean ok=available(s);ArrayList<Button> row=new ArrayList<>();
        if((features&16)!=0)row.add(playerButton("Previous","media_previous_track",e,ok));
        if((features&(1|16384))!=0) {
            boolean playingNow=s!=null&&"playing".equals(s.optString("state"));
            String work=playingNow?"media_pause":(features&16384)!=0?"media_play":"media_play_pause";
            row.add(playerButton(playingNow?"Pause":"Play",work,e,ok));
        }
        if((features&32)!=0)row.add(playerButton("Next","media_next_track",e,ok));
        if((features&4096)!=0)row.add(playerButton("Stop","media_stop",e,ok));
        addButtonStrip(card,row);
        if(ok&&(features&4)!=0&&a.has("volume_level")){
            SeekBar slide=new SeekBar(this);slide.setMax(100);
            slide.setProgress((int)Math.round(100*a.optDouble("volume_level",0)));
            slide.setContentDescription("Volume");append(card,slide,4);
            append(card,button("Set volume",false,()->{JSONObject x=entityPayload(e);put(x,"volume_level",slide.getProgress()/100d);invoke("media_player.volume_set",x,null);}),3);
        }
        return card;
    }
    private Button playerButton(String label,String command,String e,boolean enabled) {
        Button b=button(label,false,()->invoke("media_player."+command,entityPayload(e),null));b.setEnabled(enabled);return b;
    }
    private boolean conditionList(JSONArray a,boolean and,int depth) {
        if(a==null||a.length()==0||a.length()>32||depth>12)return false;
        for(int i=0;i<a.length();i++)if(condition(a.optJSONObject(i),depth+1)!=and)return !and;
        return and;
    }
    private boolean condition(JSONObject c,int depth) {
        if(c==null||depth>12)return false;
        String k=c.optString("condition");
        if("and".equals(k)||"or".equals(k)||"not".equals(k)) {
            JSONArray a=c.optJSONArray("conditions");
            if(a==null||a.length()==0||a.length()>32)return false;
            return "not".equals(k)?!conditionList(a,true,depth):conditionList(a,"and".equals(k),depth);
        }
        String e=c.optString("entity","");JSONObject s=states.get(e);
        if(s==null)return false;
        String val=s.optString("state");
        if("state".equals(k)) {
            if(c.has("state")&&!valueMatch(val,c.opt("state")))return false;
            if(c.has("state_not")&&valueMatch(val,c.opt("state_not")))return false;
            return c.has("state")||c.has("state_not");
        }
        if("numeric_state".equals(k)) {
            try{
                double n=Double.parseDouble(val);
                return (c.has("above")||c.has("below"))&&n>c.optDouble("above",Double.NEGATIVE_INFINITY)&&n<c.optDouble("below",Double.POSITIVE_INFINITY);
            }catch(NumberFormatException ex){return false;}
        }
        return false;
    }
    private static boolean valueMatch(String s,Object x) {
        if(x instanceof String)return s.equals(x);
        if(x instanceof JSONArray){JSONArray a=(JSONArray)x;for(int i=0;i<Math.min(a.length(),32);i++)if(s.equals(a.optString(i)))return true;}
        return false;
    }
    private JSONArray validateLiteral(JSONObject cfg) {
        if(cfg==null||!"service".equals(cfg.optString("kind"))||!cfg.optBoolean("enabled",false)||
            !cfg.optBoolean("confirmation",false)||!cfg.optString("review_id").matches("[a-f0-9]{64}"))return null;
        String s=cfg.optString("service","");if(!LITERAL.contains(s))return null;
        JSONArray a=cfg.optJSONArray("entities"),target=new JSONArray();
        if(a==null||a.length()==0||a.length()>32)return null;
        for(int i=0;i<a.length();i++){
            String e=a.optString(i,"");
            if(!HomeApi.entity(e)||!domain(s).equals(domain(e)))return null;
            target.put(e);
        }
        String canonical="{\"confirmation\":true,\"entities\":"+target.toString()+",\"kind\":\"service\",\"service\":\""+s+"\"}";
        try {
            byte[] digest=java.security.MessageDigest.getInstance("SHA-256").digest(canonical.getBytes(StandardCharsets.UTF_8));
            StringBuilder hex=new StringBuilder();
            for(byte b:digest)hex.append(String.format(Locale.ROOT,"%02x",b&255));
            if(!hex.toString().equals(cfg.optString("review_id")))return null;
        }catch(Exception ex){return null;}
        return target;
    }
    private void literal(JSONObject c) {
        JSONArray a=validateLiteral(c);if(a==null||api==null)return;
        String s=c.optString("service");
        JSONObject body=new JSONObject();put(body,"entity_id",a);
        List<String> targets=new ArrayList<>();for(int i=0;i<a.length();i++)targets.add(a.optString(i));
        new AlertDialog.Builder(this).setTitle("Run dashboard action?")
            .setMessage(s+"\n\nTargets:\n"+String.join("\n",targets)).setNegativeButton("Cancel",null)
            .setPositiveButton("Run",(d,w)->invoke(s,body,null)).show();
    }
    private void confirmNative(String title,String action,JSONObject data) {
        new AlertDialog.Builder(this).setTitle(title+"?").setNegativeButton("Cancel",null)
            .setPositiveButton("Confirm",(d,w)->invoke(action,data,null)).show();
    }
    private static JSONObject entityPayload(String e){JSONObject p=new JSONObject();put(p,"entity_id",e);return p;}
    private static void put(JSONObject p,String k,Object v){try{p.put(k,v);}catch(JSONException ex){throw new IllegalArgumentException();}}
    private void invoke(String service,JSONObject data,Runnable after) {
        HomeApi source=api;if(source==null||commandBusy||!allowedInvocation(service,data))return;
        commandBusy=true;setStatus("Sending command…");
        commands.execute(()->{
            String msg;
            try{source.service(service,data);msg="Command sent";}
            catch(Exception e){msg=e instanceof java.io.IOException?e.getMessage():"Could not send the command.";}
            final String output=msg;
            handler.post(()->{
                if(isDestroyed())return;commandBusy=false;
                if(source!=api)return;
                setStatus(output);Toast.makeText(this,output,Toast.LENGTH_SHORT).show();
                if(after!=null)after.run();
                handler.postDelayed(()->refresh(false),900);
            });
        });
    }
    private static boolean allowedInvocation(String service,JSONObject p) {
        if(p==null||(!LITERAL.contains(service)&&!NATIVE_ADDITIONS.contains(service)))return false;
        Iterator<String> keys=p.keys();
        while(keys.hasNext()){
            String key=keys.next();
            if(key.equals("entity_id"))continue;
            if(service.equals("light.turn_on")&&key.equals("brightness_pct")){
                int n=p.optInt(key,-1);if(n<1||n>100)return false;continue;
            }
            if(service.equals("light.turn_on")&&key.equals("color_temp_kelvin")){
                int n=p.optInt(key,-1);if(n<1200||n>12000)return false;continue;
            }
            if(service.equals("media_player.volume_set")&&key.equals("volume_level")){
                double n=p.optDouble(key,Double.NaN);if(!Double.isFinite(n)||n<0||n>1)return false;continue;
            }
            if((service.equals("select.select_option")||service.equals("input_select.select_option"))&&key.equals("option")){
                String x=p.optString(key,"");if(x.isEmpty()||x.length()>160)return false;continue;
            }
            return false;
        }
        Object target=p.opt("entity_id");
        if(target instanceof String)return HomeApi.entity((String)target)&&domain(service).equals(domain((String)target));
        if(!LITERAL.contains(service)||p.length()!=1||!(target instanceof JSONArray))return false;
        JSONArray a=(JSONArray)target;if(a.length()<1||a.length()>32)return false;
        for(int i=0;i<a.length();i++){
            String e=a.optString(i,"");if(!HomeApi.entity(e)||!domain(service).equals(domain(e)))return false;
        }
        return true;
    }
    private void renderMusic() {
        append(body,word("Music Assistant",23,text,true),14);
        append(body,word(maStatus,14,muted,false),4);
        ArrayList<Button> top=new ArrayList<>();
        top.add(button("Music connection",musicApi==null,()->connectMusic()));
        if(musicApi!=null)top.add(button("Refresh Music",false,()->refreshMusic(true)));
        addButtonStrip(body,top);
        if(musicApi==null){
            append(body,word("Pair your Music Assistant server separately to browse the library, choose a player, and play or queue music.",14,muted,false),10);
        }else{
            JSONObject p=maPlayers.get(maPlayer);
            LinearLayout summary=surface();
            String who=p==null?"No player selected":label(p.optString("name","Player"),100);
            append(summary,word(who,17,text,true),0);
            append(summary,button("Choose player",false,()->chooseMusicPlayer()),7);
            if(p!=null){
                JSONObject current=maActiveQueue==null?null:maActiveQueue.optJSONObject("current_item");
                JSONObject media=current==null?p.optJSONObject("current_media"):current.optJSONObject("media_item");
                if(media==null)media=current;
                if(media!=null)append(summary,word(label(media.optString("name",media.optString("title","")),120),15,text,false),7);
                append(summary,word(p.optBoolean("available",false)?label(p.optString("playback_state","Ready"),40):"Unavailable",13,muted,false),3);
                ArrayList<Button> transport=new ArrayList<>();
                transport.add(musicButton("Previous","previous",p));transport.add(musicButton("Play / pause","play_pause",p));
                transport.add(musicButton("Next","next",p));transport.add(musicButton("Stop","stop",p));
                addButtonStrip(summary,transport);
                if(p.optBoolean("available",false)&&p.has("volume_level")&&!p.isNull("volume_level")){
                    SeekBar volume=new SeekBar(this);volume.setMax(100);volume.setProgress(p.optInt("volume_level",0));
                    volume.setContentDescription("Music Assistant player volume");append(summary,volume,6);
                    final String target=maPlayer;
                    append(summary,button("Set volume",false,()->{
                        JSONObject args=maArgs("player_id",target);put(args,"volume_level",volume.getProgress());
                        actMusic("players/cmd/volume_set",args);
                    }),3);
                }
            }
            append(body,summary,10);
            ArrayList<Button> modes=new ArrayList<>();
            String[] labels={"Tracks","Albums","Artists","Playlists","Radio"};
            String[] ids={"tracks","albums","artists","playlists","radios"};
            for(int i=0;i<ids.length;i++){
                final String id=ids[i];
                modes.add(button(labels[i],!maQueueOpen&&id.equals(maType),()->{
                    maType=id;maOffset=0;maQueueOpen=false;maLibrary=new JSONArray();changeMusicView();
                }));
            }
            modes.add(button("Queue",maQueueOpen,()->{maQueueOpen=true;maQueue=new JSONArray();changeMusicView();}));
            addButtonStrip(body,modes);
            if(!maQueueOpen){
                ArrayList<Button> filter=new ArrayList<>();
                filter.add(button(maFilter.isEmpty()?"Filter library":"Filter: "+label(maFilter,35),false,()->musicFilter()));
                if(!maFilter.isEmpty())filter.add(button("Clear filter",false,()->{maFilter="";maOffset=0;maLibrary=new JSONArray();changeMusicView();}));
                addButtonStrip(body,filter);
                renderMusicItems(maLibrary,false);
                ArrayList<Button> pages=new ArrayList<>();
                if(maOffset>0)pages.add(button("Previous page",false,()->{maOffset=Math.max(0,maOffset-MA_PAGE);changeMusicView();}));
                if(maLibrary.length()>=MA_PAGE)pages.add(button("Next page",false,()->{maOffset+=MA_PAGE;changeMusicView();}));
                if(!pages.isEmpty())addButtonStrip(body,pages);
            }else renderMusicItems(maQueue,true);
        }
        if(!musicEntities.isEmpty()) {
            append(body,word("Home Assistant media players",18,text,true),14);
            for(String e:musicEntities)if(HomeApi.entity(e)&&"media_player".equals(domain(e)))append(body,player(e,null),8);
        }
    }
    private void renderMusicItems(JSONArray items,boolean queue) {
        if(items.length()==0) {
            append(body,word(maBusy?"Loading…":queue?"No queue items to show.":"No items on this page.",14,muted,false),10);return;
        }
        for(int i=0;i<Math.min(items.length(),MA_PAGE);i++){
            JSONObject row=items.optJSONObject(i);if(row==null)continue;
            JSONObject item=queue?row.optJSONObject("media_item"):row;
            if(item==null)item=row;
            final JSONObject selected=item;
            LinearLayout group=surface();String title=label(item.optString("name",item.optString("title","Unknown")),76);
            append(group,word(title,15,text,true),0);
            JSONArray artists=item.optJSONArray("artists");
            if(artists!=null&&artists.optJSONObject(0)!=null){
                String artist=label(artists.optJSONObject(0).optString("name",""),60);
                if(!artist.isEmpty())append(group,word(artist,13,muted,false),2);
            }
            if(!queue){
                JSONObject player=maPlayers.get(maPlayer);
                Button choose=button("Play or queue",false,()->offerMusic(selected,title));
                choose.setEnabled(player!=null&&player.optBoolean("available",false)&&validMediaUri(item.optString("uri")));
                append(group,choose,5);
            }
            append(body,group,7);
        }
    }
    private static boolean validMediaUri(String s) {
        return s!=null&&s.length()<=320&&s.matches("[A-Za-z0-9_.-]{1,65}://(track|album|artist|playlist|radio)/[A-Za-z0-9_./%+~-]+");
    }
    private static JSONObject maArgs(String k,Object v) {JSONObject o=new JSONObject();put(o,k,v);return o;}
    private static String maId(JSONObject o,String key) {
        if(o==null)return "";
        String x=o.optString(key,"");return x.matches("[A-Za-z0-9. _:@/-]{1,160}")?x:"";
    }
    private Button musicButton(String title,String command,JSONObject p) {
        final String e=maId(p,"player_id");
        Button b=button(title,false,()->actMusic("players/cmd/"+command,maArgs("player_id",e)));
        b.setEnabled(!e.isEmpty()&&p.optBoolean("available",false));return b;
    }
    private void chooseMusicPlayer() {
        if(maPlayers.isEmpty()){refreshMusic(true);return;}
        List<String> keys=new ArrayList<>(maPlayers.keySet()); CharSequence[] captions=new CharSequence[keys.size()];
        for(int i=0;i<keys.size();i++){
            JSONObject p=maPlayers.get(keys.get(i));
            captions[i]=label(p.optString("name","Player"),100)+(p.optBoolean("available",false)?"":" (offline)");
        }
        new AlertDialog.Builder(this).setTitle("Music Assistant player")
            .setSingleChoiceItems(captions,keys.indexOf(maPlayer),(d,n)->{
                maPlayer=keys.get(n);maActiveQueue=null;maQueue=new JSONArray();d.dismiss();changeMusicView();
            }).setNegativeButton("Cancel",null).show();
    }
    private void musicFilter() {
        EditText filter=new EditText(this);filter.setSingleLine(true);filter.setHint("Search this library");filter.setText(maFilter);
        new AlertDialog.Builder(this).setTitle("Filter library").setView(filter)
            .setNegativeButton("Cancel",null).setPositiveButton("Filter",(d,n)->{
                maFilter=filter.getText().toString().trim();if(maFilter.length()>120)maFilter=maFilter.substring(0,120);
                maOffset=0;maLibrary=new JSONArray();changeMusicView();
            }).show();
    }
    private void offerMusic(JSONObject item,String title) {
        String uri=item.optString("uri");if(!validMediaUri(uri))return;
        JSONObject p=maPlayers.get(maPlayer);if(p==null||!p.optBoolean("available",false))return;
        String target=maId(p,"player_id");if(target.isEmpty())return;
        String where=label(p.optString("name","Player"),60);
        String[] labels={"Play now","Play next","Add to queue"};
        String[] opts={"play","next","add"};
        new AlertDialog.Builder(this).setTitle(title+" • "+where)
            .setItems(labels,(d,n)->{
                JSONObject args=maArgs("queue_id",target);put(args,"media",uri);put(args,"option",opts[n]);
                actMusic("player_queues/play_media",args);
            }).setNegativeButton("Cancel",null).show();
    }
    private void changeMusicView(){maGeneration++;maBusy=false;render(true);refreshMusic(true);}
    private void connectMusic() {
        LinearLayout c=vertical();c.setPadding(dp(22),dp(5),dp(22),dp(5));
        EditText origin=new EditText(this);origin.setSingleLine(true);origin.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_URI);
        origin.setHint("https://your-music-assistant");origin.setSaveEnabled(false);
        if(musicApi!=null)origin.setText(musicApi.origin);
        EditText token=new EditText(this);token.setSingleLine(true);token.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD);
        token.setHint("Music Assistant access token");token.setSaveEnabled(false);token.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
        TextView hint=new TextView(this);hint.setText("Use a Music Assistant access token and the server’s direct HTTPS origin. This app stores the token encrypted on this phone.");
        append(c,origin,8);append(c,token,8);append(c,hint,8);
        AlertDialog.Builder b=new AlertDialog.Builder(this).setTitle("Music Assistant connection").setView(c)
            .setPositiveButton("Test and save",null).setNegativeButton("Cancel",null);
        if(musicApi!=null)b.setNeutralButton("Forget",(d,n)->forgetMusic());
        AlertDialog d=b.create();d.show();
        if(d.getWindow()!=null)d.getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE);
        Button save=d.getButton(AlertDialog.BUTTON_POSITIVE);
        save.setOnClickListener(v->{
            final MusicApi next;
            String raw=token.getText().toString().trim();
            try { next=new MusicApi(origin.getText().toString(),raw);}
            catch(IllegalArgumentException e){hint.setText(e.getMessage());return;}
            save.setEnabled(false);hint.setText("Checking Music Assistant…");
            musicWorker.execute(()->{
                String error=null;
                try(MusicApi.Session session=next.open()){musicStore.save(next.origin,raw);}
                catch(Exception e){error=e instanceof java.io.IOException&&e.getMessage()!=null?e.getMessage():"Could not securely connect to Music Assistant.";}
                final String finding=error;
                handler.post(()->{
                    if(isDestroyed())return;
                    if(finding!=null){if(d.isShowing()){hint.setText(finding);save.setEnabled(true);}return;}
                    musicApi=next;maPlayers.clear();maPlayer="";maQueue=new JSONArray();maLibrary=new JSONArray();maActiveQueue=null;
                    maStatus="Music Assistant connected";token.setText("");d.dismiss();changeMusicView();
                });
            });
        });
    }
    private void forgetMusic(){
        new AlertDialog.Builder(this).setTitle("Forget Music Assistant?")
            .setMessage("This only removes the saved connection from this phone. Revoke the token in Music Assistant if you want to disable it.")
            .setNegativeButton("Cancel",null).setPositiveButton("Forget",(d,n)->{
                musicStore.forget();musicApi=null;maPlayers.clear();maPlayer="";maLibrary=new JSONArray();maQueue=new JSONArray();maActiveQueue=null;
                maStatus="Music Assistant isn’t connected";changeMusicView();
            }).show();
    }
    private static final class MaResult {
        final LinkedHashMap<String,JSONObject> players=new LinkedHashMap<>();
        String player="";JSONObject queue;JSONArray rows=new JSONArray();
    }
    private void refreshMusic(boolean force) {
        MusicApi api=musicApi;
        if(api==null||!showMusic||maBusy)return;
        final int generation=maGeneration;final String kind=maType,filter=maFilter,oldPlayer=maPlayer;
        final boolean queuePage=maQueueOpen, loadLibrary=force||maLibrary.length()==0;final int offset=maOffset;
        maBusy=true;
        if(force){maStatus="Loading Music Assistant…";render(true);}
        musicWorker.execute(()->{
            if(generation!=maGeneration||api!=musicApi)return;
            MaResult result=new MaResult();String error=null;
            try(MusicApi.Session connection=api.open()) {
                Object list=connection.call("players/all",new JSONObject());
                if(!(list instanceof JSONArray))throw new java.io.IOException("The player catalog is unavailable.");
                JSONArray p=(JSONArray)list;
                for(int i=0;i<Math.min(p.length(),150);i++){
                    JSONObject v=p.optJSONObject(i);String id=maId(v,"player_id");
                    if(!id.isEmpty()&&v.optBoolean("enabled",true)&&!v.optBoolean("hide_in_ui",false)&&!v.optBoolean("private",false))result.players.put(id,v);
                }
                result.player=result.players.containsKey(oldPlayer)?oldPlayer:"";
                if(result.player.isEmpty()) for(Map.Entry<String,JSONObject> row:result.players.entrySet())if(row.getValue().optBoolean("available",false)){result.player=row.getKey();break;}
                if(result.player.isEmpty()&&!result.players.isEmpty())result.player=result.players.keySet().iterator().next();
                if(!result.player.isEmpty()) {
                    Object q=connection.call("player_queues/all",new JSONObject());
                    if(q instanceof JSONArray) {
                        JSONArray queues=(JSONArray)q;JSONObject selected=result.players.get(result.player);
                        List<String> possible=Arrays.asList(maId(selected,"active_source"),maId(selected,"synced_to"),result.player);
                        for(String wanted:possible){
                            if(wanted.isEmpty())continue;
                            for(int i=0;i<Math.min(queues.length(),150);i++)if(wanted.equals(maId(queues.optJSONObject(i),"queue_id"))){result.queue=queues.optJSONObject(i);break;}
                            if(result.queue!=null)break;
                        }
                    }
                }
                if(queuePage){
                    String id=maId(result.queue,"queue_id");
                    if(!id.isEmpty()){
                        JSONObject args=maArgs("queue_id",id).put("limit",MA_PAGE).put("offset",0);
                        Object q=connection.call("player_queues/items",args);if(q instanceof JSONArray)result.rows=(JSONArray)q;
                    }
                }else if(loadLibrary){
                    JSONObject args=new JSONObject().put("limit",MA_PAGE).put("offset",offset);
                    if(!filter.isEmpty())args.put("search",filter);
                    Object lib=connection.call("music/"+kind+"/library_items",args);
                    if(lib instanceof JSONArray)result.rows=(JSONArray)lib;
                }
            }catch(Exception ex){error=ex instanceof java.io.IOException&&ex.getMessage()!=null?ex.getMessage():"Could not load Music Assistant.";}
            final String err=error;
            handler.post(()->{
                if(isDestroyed()||generation!=maGeneration||api!=musicApi)return;
                maBusy=false;
                if(err!=null){maStatus=err;maPlayers.clear();maActiveQueue=null;}
                else{
                    maPlayers.clear();maPlayers.putAll(result.players);maPlayer=result.player;maActiveQueue=result.queue;
                    if(queuePage)maQueue=result.rows;else if(loadLibrary)maLibrary=result.rows;
                    maStatus="Connected • "+maPlayers.size()+" Music Assistant players";
                }
                if(showMusic)render(true);
            });
        });
    }
    private void actMusic(String command,JSONObject args) {
        MusicApi api=musicApi;if(api==null||maBusy||commandBusy)return;
        commandBusy=true;maStatus="Sending Music Assistant command…";render(true);
        musicWorker.execute(()->{
            String err=null;
            try(MusicApi.Session s=api.open()){s.call(command,args);}catch(Exception ex){err=ex instanceof java.io.IOException&&ex.getMessage()!=null?ex.getMessage():"Music Assistant command failed.";}
            final String result=err;
            handler.post(()->{
                if(isDestroyed())return;commandBusy=false;if(api!=musicApi)return;
                maStatus=result==null?"Music Assistant command sent":result;
                if(showMusic)render(true);
                if(result==null)handler.postDelayed(()->refreshMusic(false),500);
            });
        });
    }
}
