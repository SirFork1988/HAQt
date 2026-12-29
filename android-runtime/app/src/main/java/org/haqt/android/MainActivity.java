package org.haqt.android;

import android.app.Activity;
import android.app.AlertDialog;
import android.os.Bundle;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.content.res.Configuration;
import android.content.res.ColorStateList;
import android.graphics.drawable.ClipDrawable;
import android.graphics.drawable.LayerDrawable;
import android.graphics.Color;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.SweepGradient;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.view.MotionEvent;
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
        "vertical-stack","horizontal-stack","conditional","thermostat","empty","select","cover","notice","status","assistant-insights");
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
    private MobileThemes themes;
    private volatile MusicApi musicApi;
    private final LocalPlaybackLifetime.Observer localObserver=this::observeLocalPlayback;
    private boolean pendingLocalEnable=false,autoRestoreAttempted=false;
    private static final int LOCAL_NOTIFICATION_PERMISSION=702;
    private volatile String localDeviceId=""; // confirmed canonical MA player ID
    private volatile String localProtocolId=""; // SDK identity, never used as a player target
    private String lastLocalCanonical="";
    private boolean localDeviceWanted=false, resumeLocalSelection=false;
    private int registrationRetries=0;
    private final Runnable localRegistrationRetry=()->{if(this.active&&this.showMusic&&localDeviceWanted&&!localProtocolId.isEmpty())refreshMusic(false);};
    private String localDeviceStatus="This Device disabled";
    private LocalDevice.AudioState localAudioState=LocalDevice.AudioState.IDLE;
    private boolean requirePlayerChoice=false;
    private final ExecutorService musicWorker=Executors.newSingleThreadExecutor();
    private boolean maCommandBusy=false;
    private int maCommandEpoch=0,maReadbackAttempts=0;
    private final Runnable maCommandReadback=new Runnable(){@Override public void run(){
        if(isDestroyed()||!active||!showMusic||musicApi==null)return;
        if(maBusy||maCommandBusy){if(maReadbackAttempts-->0)handler.postDelayed(this,125);return;}
        lastMaPlayersRead=-1;refreshMusic(false);
    }};
    private final LinkedHashMap<String,JSONObject> maPlayers=new LinkedHashMap<>();
    private JSONArray maLibrary=new JSONArray(), maQueue=new JSONArray();
    private JSONObject maActiveQueue;
    private boolean maBusy=false, maQueueOpen=false, maShowHomePlayers=false;
    private String maPlayer="", maType="tracks", maFilter="", maStatus="Music Assistant isn’t connected";
    private int maOffset=0;
    private volatile int maGeneration=0;
    private boolean maSearching=false, maBigNowPlaying=false;
    private String maSearchSource="both", maSearchType="all";
    private static final String[] MA_SEARCH_TYPES={"all","track","album","artist","playlist","genre","radio"};
    private static final String[] MA_SEARCH_LABELS={"All music","Tracks","Albums","Artists","Playlists","Genres","Radio stations"};
    private JSONObject maCollection;
    private String maArtistTab="albums",maArtistSource="";
    private volatile int maBrowseGeneration=0;
    private boolean maBrowseBusy=false;
    private String maBrowseError="",maBrowseNotice="";
    private final LinkedHashMap<String,JSONObject> maArtistDetails=new LinkedHashMap<>(12,.75f,true);
    // Two active queries, only the newest queued query; playback/player reads
    // use their existing serial worker and cannot be blocked by Spotify search.
    private final ThreadPoolExecutor browseWorker=new ThreadPoolExecutor(2,2,0L,TimeUnit.MILLISECONDS,new ArrayBlockingQueue<Runnable>(1),new ThreadPoolExecutor.DiscardOldestPolicy());

    private final ArrayDeque<MusicLevel> maHistory=new ArrayDeque<>();
    private final ExecutorService itemActionWorker=Executors.newSingleThreadExecutor();
    private int itemActionGeneration=0;
    private final ExecutorService artWorker=Executors.newFixedThreadPool(2);
    private final LinkedHashMap<String,android.graphics.Bitmap> maArtCache=new LinkedHashMap<>(32,.75f,true);
    private final Map<String,ArrayList<java.lang.ref.WeakReference<ImageView>>> maArtPending=new HashMap<>();
    private final LinkedHashMap<String,Long> maArtFailed=new LinkedHashMap<>();
    private void clearMusicArt(){maArtCache.clear();maArtPending.clear();maArtFailed.clear();}


    private static final int MA_PAGE=24;
    private volatile HomeApi api;
    private JSONObject manifest;
    private String appName="HAQt", loadProblem=null, status="Not connected";
    private int dash=0, view=0;
    private volatile int generation=0;
    private boolean music=false, showMusic=false, loading=false, active=false, commandBusy=false;
    private StableScrollView scroll;
    private long lastMaPlayersRead=-1;
    private TextView maStatusView, maProgressText;
    private ProgressBar maProgressBar;
    private LinearLayout maDeckView,maOptionsView;
    private NowPlayingTimeline maTimeline;
    private String maRenderedTimelineKey="",maSeekDraftKey="";
    private int maSeekDraftPosition=-1;
    private boolean maSeekTracking=false,musicForeground=false;
    private MusicReadLane maReadLane;
    private final Runnable nowPlayingPoll=new Runnable(){@Override public void run(){
        if(!musicForeground||!active||!showMusic||!music)return;
        refreshMusic(false);handler.postDelayed(this,2000);
    }};
    private final Runnable timelineTick=new Runnable(){@Override public void run(){
        if(!musicForeground||!active||!showMusic||!music)return;
        updateMobileProgress();handler.postDelayed(this,500);
    }};
    private void startMusicTicker(){
        handler.removeCallbacks(nowPlayingPoll);handler.removeCallbacks(timelineTick);
        if(musicForeground&&active&&showMusic&&music){handler.post(nowPlayingPoll);handler.post(timelineTick);}
    }
    private void closeMusicReads(){
        handler.removeCallbacks(nowPlayingPoll);handler.removeCallbacks(timelineTick);handler.removeCallbacks(playbackRender);
        maGeneration++;maBusy=false;lastMaPlayersRead=-1;maTimeline=null;
        maSeekDraftKey="";maSeekDraftPosition=-1;maSeekTracking=false;
        MusicReadLane old=maReadLane;maReadLane=null;if(old!=null)old.close();
    }
    private static final class MusicPage { final JSONArray rows; final long at=android.os.SystemClock.elapsedRealtime(); final String notice; MusicPage(JSONArray r,String n){rows=r;notice=n;} }
    private final LinkedHashMap<String,MusicPage> maPageCache=new LinkedHashMap<>(16,.75f,true);
    private final Runnable passiveRender=new Runnable(){ @Override public void run(){
        if(isDestroyed()||!active)return;
        if(scroll!=null&&scroll.busy()){handler.postDelayed(this,160);return;}
        render(true);
    }};
    private final Runnable playbackRender=new Runnable(){@Override public void run(){
        if(isDestroyed()||!active||!musicForeground||!showMusic)return;
        if(maSeekTracking||(scroll!=null&&scroll.busy())){handler.postDelayed(this,160);return;}
        replacePlaybackDeck();
    }};
    private void requestPlaybackRender(){
        handler.removeCallbacks(playbackRender);
        handler.postDelayed(playbackRender,35);
    }
    // Repaint only the controls affected by a playback read. Library rows,
    // album thumbnails and navigation stay attached to the existing screen.
    private void replacePlaybackDeck(){
        if(maDeckView==null||maDeckView.getParent()!=body){render(true);return;}
        maProgressText=null;maProgressBar=null;maRenderedTimelineKey="";maSeekTracking=false;
        LinearLayout next=musicDeck();
        int index=body.indexOfChild(maDeckView);
        android.view.ViewGroup.LayoutParams params=maDeckView.getLayoutParams();
        body.removeViewAt(index);body.addView(next,index,params);maDeckView=next;
        if(maOptionsView!=null&&maOptionsView.getParent()==body){
            LinearLayout options=musicQueueSettings();
            index=body.indexOfChild(maOptionsView);params=maOptionsView.getLayoutParams();
            body.removeViewAt(index);body.addView(options,index,params);maOptionsView=options;
        }
        updateMobileProgress();
    }
    private void requestPassiveRender(){
        handler.removeCallbacks(passiveRender);
        handler.postDelayed(passiveRender,scroll!=null&&scroll.busy()?300:35);
    }
    private static final class StableScrollView extends ScrollView{
        private boolean touching=false;
        private long lastMovement=-1;
        StableScrollView(android.content.Context c){super(c);}
        boolean busy(){return RefreshPolicy.scrollBusy(touching,android.os.SystemClock.elapsedRealtime(),lastMovement);}
        @Override public boolean dispatchTouchEvent(MotionEvent event){
            int a=event.getActionMasked();
            if(a==MotionEvent.ACTION_DOWN)touching=true;
            if(a==MotionEvent.ACTION_UP||a==MotionEvent.ACTION_CANCEL){touching=false;lastMovement=android.os.SystemClock.elapsedRealtime();}
            return super.dispatchTouchEvent(event);
        }
        @Override protected void onScrollChanged(int l,int t,int oldl,int oldt){super.onScrollChanged(l,t,oldl,oldt);if(t!=oldt)lastMovement=android.os.SystemClock.elapsedRealtime();}
    }
    private void setMusicStatus(String value){if(!maCommandBusy)setMusicStatusRaw(value);}
    private void setMusicStatusRaw(String value){maStatus=value;if(maStatusView!=null)maStatusView.setText(value);}

    private LinearLayout root, body;
    private TextView connection;
    private int page, panel, field, text, muted, accent, onAccent, border, highlight, secondary;
    private static final String ROOM="@room";
    private String expandedLight="";
    private final Map<String,LightDraft> drafts=new HashMap<>();
    private final List<Runnable> fixtureUpdates=new ArrayList<>();
    private final Runnable poll=new Runnable() { @Override public void run() {
        if (!active) return; if(!showMusic||!music||maShowHomePlayers)refresh(false); handler.postDelayed(this,20000);
    }};

    private static Set<String> set(String... v) { return new HashSet<>(Arrays.asList(v)); }
    private static String domain(String e) { return e.substring(0,e.indexOf('.')); }
    private int dp(float n) { return Math.round(getResources().getDisplayMetrics().density*n); }
    @Override public void onCreate(Bundle b) {
        super.onCreate(b);
        store=new SecureStore(this);musicStore=new SecureStore(this,"ma");
        themes=MobileThemes.load(this);

        if (b!=null) { dash=b.getInt("dash"); view=b.getInt("view"); showMusic=b.getBoolean("music");maBigNowPlaying=b.getBoolean("now_playing"); }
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
        applyNativeTheme();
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
    @Override public boolean dispatchKeyEvent(android.view.KeyEvent event){
        String command=null;
        switch(event.getKeyCode()){
            case android.view.KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE:case android.view.KeyEvent.KEYCODE_HEADSETHOOK:command="play_pause";break;
            case android.view.KeyEvent.KEYCODE_MEDIA_NEXT:command="next";break;
            case android.view.KeyEvent.KEYCODE_MEDIA_PREVIOUS:command="previous";break;
            case android.view.KeyEvent.KEYCODE_MEDIA_STOP:command="stop";break;
        }
        JSONObject selected=maPlayers.get(maPlayer);
        if(command!=null&&showMusic&&musicApi!=null&&selected!=null&&selected.optBoolean("available",false)){
            if(event.getAction()==android.view.KeyEvent.ACTION_DOWN&&event.getRepeatCount()==0)actMusic("players/cmd/"+command,maArgs("player_id",maPlayer));
            return true;
        }
        return super.dispatchKeyEvent(event);
    }
    @Override public void onBackPressed(){
        if(showMusic&&music&&maBigNowPlaying){maBigNowPlaying=false;maSeekDraftKey="";maSeekDraftPosition=-1;render(false);return;}
        if(showMusic&&music&&!maHistory.isEmpty()){backMusic();return;}
        if(!expandedLight.isEmpty()){expandedLight="";drafts.clear();render(true);return;}
        super.onBackPressed();
    }
    @Override protected void onSaveInstanceState(Bundle b) {
        super.onSaveInstanceState(b); b.putInt("dash",dash);b.putInt("view",view);b.putBoolean("music",showMusic);b.putBoolean("now_playing",maBigNowPlaying);
    }
    @Override protected void onStart() {
        super.onStart();active=true;
        // Reattach to an existing user-enabled service. Observation is not
        // permission to create/restart a background player.
        LocalPlaybackService.observe(musicApi,localObserver);
        handler.removeCallbacks(poll);handler.post(poll);
    }
    @Override protected void onResume(){
        super.onResume();musicForeground=true;
        // A fresh launch respects the previously granted, origin/account-scoped
        // opt-in. Do not retry on every foreground transition or ask for
        // notification permission automatically.
        if(!autoRestoreAttempted&&music&&musicApi!=null){
            autoRestoreAttempted=true;
            if(musicStore.rememberedLocalPlayback()&&!LocalPlaybackService.restore(this,musicApi)){
                localDeviceStatus="This Device auto reconnect pending; reconnect or disable in the player menu.";
                if(showMusic)requestPlaybackRender();
            }
        }
        // Invalidate every pre-pause reply and immediately request authoritative state.
        lastMaPlayersRead=-1;startMusicTicker();
    }
    @Override protected void onPause(){
        musicForeground=false;closeMusicReads();handler.removeCallbacks(passiveRender);super.onPause();
    }
    @Override protected void onStop() {
        if(assistantControls!=null)assistantControls.stop();active=false;handler.removeCallbacks(poll);closeMusicControl();handler.removeCallbacks(localRegistrationRetry);LocalPlaybackService.detach(localObserver);super.onStop();
    }
    @Override protected void onDestroy() {
        closeMusicControl();closeMusicReads();LocalPlaybackService.detach(localObserver);generation++;maGeneration++;handler.removeCallbacksAndMessages(null);coord.shutdownNow();reads.shutdownNow();commands.shutdownNow();musicWorker.shutdownNow();browseWorker.shutdownNow();itemActionWorker.shutdownNow();artWorker.shutdownNow();super.onDestroy();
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
    private String themeId(){
        JSONObject app=manifest==null?null:manifest.optJSONObject("app");
        String initial=app==null?"":app.optString("default_mobile_theme","");
        return themes.resolve(store.settings.getString("appearance_preset",""),store.settings.getInt("appearance",-1),exportedPalette()!=null,initial);
    }
    private MobileThemes.Preset preset(){return themes.get(themeId());}
    private int appearanceMode(){
        int n=Arrays.asList(MobileThemes.BASE_IDS).indexOf(themeId());return n<0?5:n;
    }
    private void applyNativeTheme(){
        MobileThemes.Preset p=preset();
        int res=p==null?0:getResources().getIdentifier(p.styleName(),"style",getPackageName());
        setTheme(res!=0?res:darkStyle()?android.R.style.Theme_Material_NoActionBar:android.R.style.Theme_Material_Light_NoActionBar);
    }
    private int themeColor(JSONObject p,String key,int fallback){
        String v=p.optString(key,"");return v.matches("#[0-9a-fA-F]{6}")?Color.parseColor(v):fallback;
    }
    private boolean darkStyle() {
        MobileThemes.Preset chosen=preset();if(chosen!=null)return chosen.dark;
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
        highlight=appearanceMode()==4&&p!=null?themeColor(p,"accent",accent):accent;
        secondary=appearanceMode()==4&&p!=null?themeColor(p,"secondary",muted):muted;
        MobileThemes.Preset chosen=preset();
        if(chosen!=null){
            page=chosen.page;panel=chosen.panel;field=chosen.field;text=chosen.text;muted=chosen.muted;
            accent=chosen.primary;highlight=chosen.accent;secondary=chosen.secondary;border=chosen.border;onAccent=chosen.onPrimary();
        }
        getWindow().setStatusBarColor(page);getWindow().setNavigationBarColor(page);
        int flags=dark?0:View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR|View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
        getWindow().getDecorView().setSystemUiVisibility(flags);
    }
    private boolean segmented(){MobileThemes.Preset p=preset();return p!=null?p.segmented:appearanceMode()==4&&exportedPalette()!=null&&"segmented".equals(exportedPalette().optString("layout_style"));}
    private GradientDrawable box(int c,int radius,int stroke) {
        GradientDrawable g=new GradientDrawable();g.setColor(c);MobileThemes.Preset p=preset();g.setCornerRadius(dp(p!=null?p.radius:appearanceMode()==4&&exportedPalette()!=null?Math.max(0,Math.min(32,exportedPalette().optInt("radius",radius))):radius));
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
        MobileThemes.Preset p=preset();String family=p!=null?p.font:appearanceMode()==4&&exportedPalette()!=null?exportedPalette().optString("font_family",""):"";
        if(!family.matches("[A-Za-z0-9 ._-]{0,100}"))family="";
        return Typeface.create(family.isEmpty()?"sans-serif":family,bold?Typeface.BOLD:Typeface.NORMAL);
    }
    private float scaledFont(int base){return appearanceMode()==4&&exportedPalette()!=null?base*Math.max(10,Math.min(24,exportedPalette().optInt("font_size",13)))/13f:base;}
    private Button button(String name,boolean filled,Runnable tap) {
        Button b=new Button(this);b.setText(name);b.setAllCaps(false);b.setTextSize(scaledFont(14));b.setTypeface(portableFont(true));
        b.setMinHeight(dp(48));b.setMinWidth(dp(48));b.setPadding(dp(11),dp(3),dp(11),dp(3));
        b.setTextColor(filled?onAccent:text);
        b.setBackground(segmented()?capsule(filled?accent:field):box(filled?accent:field,12,0));b.setOnClickListener(v->tap.run());return b;
    }
    private GradientDrawable capsule(int color){
        GradientDrawable g=new GradientDrawable();g.setColor(color);float a=dp(5),b=dp(26);g.setCornerRadii(new float[]{a,a,b,b,b,b,a,a});return g;
    }
    private View band(){
        LinearLayout row=horizontal();
        int[] colors={highlight,accent,secondary};float[] weights={.53f,.28f,.19f};
        for(int i=0;i<colors.length;i++){View v=new View(this);v.setBackground(box(colors[i],6,0));LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,dp(9),weights[i]);if(i>0)lp.setMarginStart(dp(4));row.addView(v,lp);}
        return row;
    }
    private void stationButtons(LinearLayout p,ArrayList<Button> buttons){
        int cols=getResources().getConfiguration().screenWidthDp>=700?4:2;
        for(int i=0;i<buttons.size();i+=cols){
            LinearLayout row=horizontal();row.setGravity(Gravity.TOP);
            for(int j=0;j<cols;j++)addWeighted(row,i+j<buttons.size()?buttons.get(i+j):new View(this),5);
            append(p,row,5);
        }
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
        handler.removeCallbacks(passiveRender);handler.removeCallbacks(playbackRender);
        maDeckView=null;maOptionsView=null;
        int old=keep&&scroll!=null?scroll.getScrollY():0;
        palette();
        fixtureUpdates.clear();maStatusView=null;maProgressText=null;maProgressBar=null;maRenderedTimelineKey="";maSeekTracking=false;
        if(root==null){
        root=vertical();root.setBackgroundColor(page);
        root.setOnApplyWindowInsetsListener((v,insets)->{
            if(Build.VERSION.SDK_INT>=30) {
                android.graphics.Insets i=insets.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout());
                v.setPadding(i.left,i.top,i.right,i.bottom);
            }
            return insets;
        });
        scroll=new StableScrollView(this);scroll.setFillViewport(true);scroll.setClipToPadding(false);
        root.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));setContentView(root);root.requestApplyInsets();
        }
        root.setBackgroundColor(page);
        LinearLayout center=vertical(); center.setGravity(Gravity.CENTER_HORIZONTAL);
        body=vertical();body.setPadding(dp(14),dp(10),dp(14),dp(24));
        int width=getResources().getConfiguration().screenWidthDp;
        center.addView(body,new LinearLayout.LayoutParams(width>980?dp(960):-1,-2));
        try {
        if(segmented()){append(body,band(),0);append(body,word(appName.toUpperCase(Locale.ROOT),28,highlight,true),7);}
        else append(body,word(appName,28,text,true),0);
        connection=word(status,14,muted,false);append(body,connection,4);
        ArrayList<Button> tools=new ArrayList<>();
        tools.add(button("Appearance",false,()->chooseTheme()));
        tools.add(button("Connection",api==null,()->connect()));
        tools.add(button("Refresh",false,()->refresh(true)));
        tools.add(button("Compatibility",false,()->compatibility()));
        if(segmented()){
            Button operations=button("SYSTEM ▾",false,()->{});
            operations.setOnClickListener(v->{PopupMenu menu=new PopupMenu(this,operations);String[] options={"Connection","Refresh","Appearance","Compatibility"};for(int i=0;i<options.length;i++)menu.getMenu().add(0,i,0,options[i]);menu.setOnMenuItemClickListener(item->{switch(item.getItemId()){case 0:connect();break;case 1:refresh(true);break;case 2:chooseTheme();break;case 3:compatibility();break;}return true;});menu.show();});append(body,operations,6);
        }else addButtonStrip(body,tools);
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
        if(music&&(dashboards.size()>1||!segmented())) tabs.add(button("Music",showMusic,()->{if(!showMusic){showMusic=true;navigate();}}));
        if(tabs.size()>1){if(segmented())stationButtons(body,tabs);else addButtonStrip(body,tabs);}
        if(showMusic&&music) {
            if(segmented()&&dashboards.size()==1)append(body,button("‹ HOME STATIONS",false,()->{showMusic=false;navigate();}),8);
            renderMusic();
        } else if(!views.isEmpty()) {
            ArrayList<Button> subtabs=new ArrayList<>();
            for(int i=0;i<views.size();i++) {
                final int n=i;
                subtabs.add(button(label(views.get(i).optString("title","View"),80),i==view,
                    ()->{if(view!=n){view=n;navigate();}}));
            }
            if(segmented()&&music&&dashboards.size()==1)subtabs.add(button("MUSIC ASSISTANT",false,()->{showMusic=true;navigate();}));
            if(subtabs.size()>1){if(segmented())stationButtons(body,subtabs);else addButtonStrip(body,subtabs);}
            JSONObject curr=views.get(view);
            append(body,word(label(curr.optString("title","Dashboard"),100),23,segmented()?highlight:text,true),15);if(segmented())append(body,band(),5);
            if(roomVisible())append(body,roomCard(),8);
            JSONArray cards=curr.optJSONArray("cards");
            if(cards==null||cards.length()==0) append(body,word("No compatible cards in this view.",15,muted,false),10);
            else renderCards(body,cards,width>=700?2:1,0);
        }
        }finally{
            scroll.removeAllViews();scroll.addView(center);
            final View installed=center;
            if(old>0)scroll.post(()->{if(scroll.getChildCount()>0&&scroll.getChildAt(0)==installed)scroll.scrollTo(0,old);});
            else scroll.scrollTo(0,0);
        }
    }
    private void navigate() {
        expandedLight="";drafts.clear();generation++; loading=false; status=api==null?"Not connected":"Updating this view";
        if(!showMusic)closeMusicReads();render(false); refresh(false);if(showMusic&&music){refreshMusic(true);startMusicTicker();}
    }
    private void setStatus(String value) { status=value;if(connection!=null)connection.setText(value); }
    private void chooseTheme() {
        LinkedHashMap<String,Integer> groups=new LinkedHashMap<>();
        groups.put("System & dashboard",exportedPalette()==null?4:5);
        for(MobileThemes.Preset p:themes.all())groups.put(p.category,groups.getOrDefault(p.category,0)+1);
        String[] keys=groups.keySet().toArray(new String[0]);String[] names=new String[keys.length];
        for(int i=0;i<keys.length;i++)names[i]=keys[i]+"  ·  "+groups.get(keys[i]);
        new AlertDialog.Builder(this).setTitle("Appearance · "+themes.name(themeId())).setItems(names,(d,n)->showThemeGroup(keys[n]))
            .setNegativeButton("Cancel",null).show();
    }
    private void chooseMobileAppearance(String id){
        if(!themes.valid(id,exportedPalette()!=null))return;
        // Apply in place: do not recreate the Activity, reconnect or disturb the selected player.
        if(!id.equals(themeId())){
            store.settings.edit().putString("appearance_preset",id).apply();
            applyNativeTheme();render(true);
        }else store.settings.edit().putString("appearance_preset",id).apply();
    }
    private void showThemeGroup(String name){
        if(name.equals("System & dashboard")){
            int count=exportedPalette()==null?4:5;String[] names=Arrays.copyOf(MobileThemes.BASE_NAMES,count);
            int selected=Arrays.asList(MobileThemes.BASE_IDS).indexOf(themeId());
            new AlertDialog.Builder(this).setTitle(name).setSingleChoiceItems(names,selected>=count?-1:selected,
                (d,n)->{d.dismiss();chooseMobileAppearance(MobileThemes.BASE_IDS[n]);})
                .setNegativeButton("Back",(d,n)->chooseTheme()).show();
            return;
        }
        LinearLayout list=vertical();list.setPadding(dp(12),dp(8),dp(12),dp(8));
        ScrollView scroller=new ScrollView(this);scroller.addView(list);
        AlertDialog dialog=new AlertDialog.Builder(this).setTitle(name).setView(scroller)
            .setNegativeButton("Back",(d,n)->chooseTheme()).create();
        for(MobileThemes.Preset p:themes.all())if(name.equals(p.category)){
            LinearLayout row=vertical();row.setPadding(dp(12),dp(10),dp(12),dp(10));row.setMinimumHeight(dp(70));
            GradientDrawable bg=new GradientDrawable();bg.setColor(p.page);bg.setCornerRadius(dp(p.radius));bg.setStroke(dp(p.id.equals(themeId())?3:1),p.id.equals(themeId())?p.primary:p.border);row.setBackground(bg);
            TextView title=new TextView(this);title.setText(p.name+(p.id.equals(themeId())?"  ✓":""));title.setTextSize(16);title.setTextColor(p.text);title.setTypeface(Typeface.create(p.font,Typeface.BOLD));append(row,title,0);
            LinearLayout swatches=horizontal();
            for(int color:new int[]{p.panel,p.field,p.primary,p.accent,p.secondary}){View swatch=new View(this);GradientDrawable tile=new GradientDrawable();tile.setColor(color);tile.setCornerRadius(dp(Math.min(8,p.radius)));swatch.setBackground(tile);
                LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,dp(20),1);if(swatches.getChildCount()>0)lp.setMarginStart(dp(4));swatches.addView(swatch,lp);}
            append(row,swatches,5);row.setContentDescription(p.name+(p.id.equals(themeId())?", selected":""));row.setFocusable(true);row.setClickable(true);
            row.setOnClickListener(v->{dialog.dismiss();chooseMobileAppearance(p.id);});append(list,row,8);
        }
        dialog.show();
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
        else if(!views.isEmpty()){if(roomVisible()){addEntity(room().optString("state"),needed,false);addEntity(room().optString("selection"),needed,false);}
            RokuAdapter roku=rokuView();if(roku!=null){addEntity(roku.remote,needed,false);addEntity(roku.player,needed,false);}
            entities(views.get(view).optJSONArray("cards"),needed,false,0);}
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
                if(different&&expandedLight.isEmpty())requestPassiveRender();else {setStatus(next);for(Runnable f:fixtureUpdates)f.run();}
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
            boolean full=cols==1||"heading".equals(c.optString("type"))||"vertical-stack".equals(c.optString("type"))||rokuCard(c)!=null;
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
        LinearLayout p=vertical();p.setPadding(dp(13),dp(12),dp(13),dp(12));p.setBackground(box(panel,14,border));if(segmented()){GradientDrawable base=box(panel,14,border);GradientDrawable rail=box(accent,4,0);LayerDrawable layers=new LayerDrawable(new android.graphics.drawable.Drawable[]{base,rail});layers.setLayerWidth(1,dp(5));layers.setLayerGravity(1,Gravity.LEFT|Gravity.FILL_VERTICAL);p.setBackground(layers);}return p;
    }
    private View compatibilityNotice(JSONObject c) {
        LinearLayout p=surface();append(p,word(label(c.optString("name","Unsupported control"),100),15,text,true),0);
        append(p,word(label(c.optString("heading","This feature is unavailable in the native app."),160),13,muted,false),4);return p;
    }
    private static final Set<String> STATUS_ATTRS=set("effect","brightness","rgb_color","color_temp_kelvin","color_mode","timestamp","valid","renderer_available","control_session","rendered_fixtures","recipe_ids","selected_scene_ids","selected_scene_labels","scene_labels","fixtures","scenes","sessions","turns","effects","lan","scene","updated","light_on","kelvin","color","r","g","b","source","media_title","media_artist","volume_level","unit_of_measurement");
    private static Object statusValue(JSONObject source,JSONArray path) {
        if(source==null)return null;
        if(path==null)return source.optString("state","unknown");
        if(path.length()==0||path.length()>3)return null;
        Object at=attrs(source);
        for(int i=0;i<path.length();i++){
            String key=path.optString(i,"");if(!STATUS_ATTRS.contains(key)&&!key.matches("[0-9]{1,3}"))return null;
            if(at instanceof JSONObject)at=((JSONObject)at).opt(key);
            else if(at instanceof JSONArray&&key.matches("[0-9]{1,3}"))at=((JSONArray)at).opt(Integer.parseInt(key));
            else return null;
        }
        return at==JSONObject.NULL?null:at;
    }
    private static double timestamp(Object value) {
        if(value instanceof Number)return ((Number)value).doubleValue();
        if(value instanceof String)try{return java.time.Instant.parse((String)value).toEpochMilli()/1000.0;}catch(Exception ignored){}
        return Double.NaN;
    }
    private String reportedStatus(JSONObject r) {
        JSONObject state=states.get(r.optString("entity"));if(!available(state))return "Unavailable";
        JSONObject freshness=r.optJSONObject("freshness");
        if(freshness!=null){double age=System.currentTimeMillis()/1000.0-timestamp(statusValue(state,freshness.optJSONArray("attribute")));int seconds=freshness.optInt("seconds",0);if(!Double.isFinite(age)||age<0||seconds<1||seconds>120||age>seconds)return "No fresh report";}
        JSONObject membership=r.optJSONObject("membership");
        if(membership!=null){Object a=statusValue(state,membership.optJSONArray("attribute"));int index=membership.optInt("index",-1);boolean found=false;if(a instanceof JSONArray&&index>=0&&index<=299){JSONArray values=(JSONArray)a;for(int i=0;i<Math.min(values.length(),300);i++)if(values.opt(i) instanceof Number&&values.optInt(i,-1)==index)found=true;}if(!found)return "Not reported active";}
        Object value=statusValue(state,r.optJSONArray("attribute"));
        if(value==null)return "Not reported";
        String shown=String.valueOf(value);String lookup=r.optString("lookup","");
        if(!lookup.isEmpty()&&manifest!=null){JSONObject lookups=manifest.optJSONObject("status_lookups"),mapping=lookups==null?null:lookups.optJSONObject(lookup);if(mapping!=null)shown=mapping.optString(shown,shown);}
        if(value instanceof JSONObject)return "Not reported";
        return label(shown,160);
    }
    private View statusCard(JSONObject c) {
        LinearLayout p=surface();append(p,word(label(c.optString("name","Live status"),100),16,text,true),0);
        JSONArray rows=c.optJSONArray("entities");if(rows==null)return p;
        for(int i=0;i<Math.min(96,rows.length());i++){
            JSONObject r=rows.optJSONObject(i);if(r==null||!HomeApi.entity(r.optString("entity")))continue;
            LinearLayout line=horizontal();line.addView(word(label(r.optString("name","Reported state"),80),13,muted,false),new LinearLayout.LayoutParams(0,-2,1));
            TextView value=word(reportedStatus(r),14,text,true);line.addView(value,new LinearLayout.LayoutParams(0,-2,2));append(p,line,6);fixtureUpdates.add(()->value.setText(reportedStatus(r)));
        }
        return p;
    }
    private boolean findSection(JSONObject c,String section){
        if(c==null)return false;if(section.equals(c.optString("section_id")))return true;
        JSONArray cards=c.optJSONArray("cards");if(cards!=null)for(int i=0;i<Math.min(cards.length(),300);i++)if(findSection(cards.optJSONObject(i),section))return true;
        return findSection(c.optJSONObject("card"),section);
    }
    private int[] destination(JSONObject a){
        if(a==null||!"navigate".equals(a.optString("kind")))return null;
        String section=a.optString("section","");
        for(int d=0;d<dashboards.size();d++){JSONObject dashboard=dashboards.get(d);if(!dashboard.optString("id").equals(a.optString("dashboard")))continue;JSONArray vs=dashboard.optJSONArray("views");if(vs==null)continue;
            for(int v=0;v<vs.length();v++){JSONObject target=vs.optJSONObject(v);if(target==null||!target.optString("id").equals(a.optString("view")))continue;
                if(section.isEmpty()||findSection(target,section))return new int[]{d,v};
            }
        }return null;
    }
    private void navigateLiteral(JSONObject a){
        int[] dst=destination(a);if(dst==null)return;
        showMusic=false;dash=dst[0];loadViews();view=dst[1];navigate();String section=a.optString("section","");
        if(!section.isEmpty())scroll.post(()->{View target=scroll.findViewWithTag("haqt-section:"+section);if(target!=null){int[] loc=new int[2],origin=new int[2];target.getLocationInWindow(loc);scroll.getLocationInWindow(origin);scroll.smoothScrollTo(0,Math.max(0,scroll.getScrollY()+loc[1]-origin[1]));}});
    }
    private boolean reviewedScript(JSONObject a){
        if(a==null||!"script".equals(a.optString("kind"))||!a.optBoolean("enabled")||!a.optBoolean("confirmation"))return false;
        String service=a.optString("service","");if(!HomeApi.entity(service)||!service.startsWith("script.")||set("script.turn_on","script.turn_off","script.toggle","script.reload").contains(service))return false;
        String canonical="{\"confirmation\":true,\"kind\":\"script\",\"service\":\""+service+"\"}";
        try{byte[] bytes=java.security.MessageDigest.getInstance("SHA-256").digest(canonical.getBytes(StandardCharsets.UTF_8));StringBuilder hex=new StringBuilder();for(byte b:bytes)hex.append(String.format(Locale.ROOT,"%02x",b&255));return hex.toString().equals(a.optString("review_id"));}catch(Exception ignored){return false;}
    }
    private boolean scriptPresent(JSONObject c,String service,int depth){
        if(c==null||depth>12)return false;
        JSONObject a=c.optJSONObject("tap_action");if(reviewedScript(a)&&service.equals(a.optString("service")))return true;
        JSONArray cards=c.optJSONArray("cards");if(cards!=null)for(int i=0;i<Math.min(300,cards.length());i++)if(scriptPresent(cards.optJSONObject(i),service,depth+1))return true;
        return scriptPresent(c.optJSONObject("card"),service,depth+1);
    }
    private boolean currentReviewedScript(String service){
        if(showMusic||views.isEmpty()||view<0||view>=views.size())return false;return scriptPresent(views.get(view),service,0);
    }
    private AssistantControls assistantControls;
    private AssistantControls assistant(){if(assistantControls==null)assistantControls=new AssistantControls(this,commands,()->api,()->new HashMap<>(states),()->refresh(false));return assistantControls;}
    private boolean assistantKind(String kind){return set("script-args","script-form","assist","web-page","home-tool").contains(kind);}
    private View insightsCard(JSONObject c){
        LinearLayout p=surface();append(p,word(label(c.optString("name","Read-only insights"),100),16,text,true),0);
        append(p,word("Analyze the current Home Assistant snapshot through your configured AI task. No direct device commands.",13,muted,false),4);
        EditText q=new EditText(this);q.setHint("Your question about current device status");q.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(500)});append(p,q,5);
        for(String task:AssistantControls.TASKS){Button b=button(task,false,()->assistant().insights(c,task,q.getText().toString()));b.setEnabled(api!=null&&AssistantPolicy.approved(c));append(p,b,5);}
        if(!AssistantPolicy.approved(c))append(p,word("Snapshot action requires review.",12,muted,false),5);return p;
    }
    private View literalButton(JSONObject c){
        JSONObject a=c.optJSONObject("tap_action");String kind=a==null?"none":a.optString("kind");String n=label(c.optString("name","Dashboard control"),100);
        boolean rich=assistantKind(kind),script="script".equals(kind),nav="navigate".equals(kind),enabled=rich?assistant().enabled(a):script?reviewedScript(a)&&api!=null:nav?destination(a)!=null:validateLiteral(a)!=null&&api!=null;
        Button run=button(n,false,()->{if(rich)assistant().launch(a,n);else if(nav)navigateLiteral(a);else if(script){if(reviewedScript(a)&&currentReviewedScript(a.optString("service")))confirmNative(n,a.optString("service"),new JSONObject());}else literal(a);});run.setEnabled(enabled);
        if(enabled)return run;
        LinearLayout p=surface();append(p,run,0);append(p,word(nav?"Navigation unavailable":api==null?"Connect to Home Assistant; action requires approval":"Action not reviewed or unavailable",12,muted,false),3);return p;
    }
    private View card(JSONObject c,int depth) {
        if(depth>12)return null;
        String kind=c.optString("type"), e=c.optString("entity","");
        if(!TYPES.contains(kind))return null;
        switch(kind) {
            case "empty":return null;
            case "notice":return compatibilityNotice(c);
            case "status":return statusCard(c);
            case "assistant-insights":return insightsCard(c);
            case "heading":return word(label(c.optString("heading",c.optString("title","Section")),120),17,segmented()?accent:text,true);
            case "conditional":
                JSONArray conditions=c.optJSONArray("conditions");JSONObject nested=c.optJSONObject("card");
                return nested!=null&&conditions!=null&&conditions.length()>0&&conditionList(conditions,true,0)?card(nested,depth+1):null;
            case "vertical-stack":case "horizontal-stack":case "grid":{
                LinearLayout list=vertical();String section=c.optString("section_id","");if(!section.isEmpty())list.setTag("haqt-section:"+section);String title=c.optString("title","");
                if(!title.isEmpty()){append(list,word(label(segmented()?title.toUpperCase(Locale.ROOT):title,120),17,segmented()?highlight:text,true),0);if(segmented())append(list,band(),4);}
                int max=getResources().getConfiguration().screenWidthDp>=700?3:getResources().getConfiguration().screenWidthDp>=460?2:1;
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
            case "media-control": {
                RokuAdapter roku=rokuCard(c);if(roku!=null)return rokuRemoteCard(roku,c);
                return HomeApi.entity(e)&&"media_player".equals(domain(e))?player(e,c):null;
            }
            default:
                if("button".equals(kind)&&(!HomeApi.entity(e)||c.optJSONObject("tap_action")!=null&&(set("script","navigate").contains(c.optJSONObject("tap_action").optString("kind"))||assistantKind(c.optJSONObject("tap_action").optString("kind")))))return literalButton(c);
                if(!HomeApi.entity(e))return compatibilityNotice(c);
                if("light".equals(domain(e))&&editableLight(c))return lightCard(c,e);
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
        if("light".equals(domain(e))&&editableLight(c))return lightCard(c,e);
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
        if(assistantKind(kind)){
            Button b=button("Options",false,()->assistant().launch(action,n));b.setEnabled(assistant().enabled(action));line.addView(b,new LinearLayout.LayoutParams(-2,-2));
        } else if("input_datetime".equals(domain(e))&&("default".equals(kind)||"details".equals(kind))&&attrs(s).optBoolean("has_time",false)&&!attrs(s).optBoolean("has_date",false)){
            Button b=button("Set time",false,()->chooseTime(e,n));b.setEnabled(available(s)&&api!=null);line.addView(b,new LinearLayout.LayoutParams(-2,-2));
        } else if("service".equals(kind)) {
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
    private void chooseTime(String e,String name){
        JSONObject s=states.get(e);if(!available(s)||!attrs(s).optBoolean("has_time",false)||attrs(s).optBoolean("has_date",false))return;
        String value=s.optString("state","");if(!value.matches("(?:[01][0-9]|2[0-3]):[0-5][0-9](?::[0-5][0-9])?"))return;
        String[] parts=value.split(":");int hour=Integer.parseInt(parts[0]),minute=Integer.parseInt(parts[1]);
        new android.app.TimePickerDialog(this,(picker,h,m)->{String time=String.format(Locale.ROOT,"%02d:%02d:00",h,m);JSONObject input=entityPayload(e);put(input,"time",time);confirmNative(name+" to "+time,"input_datetime.set_datetime",input);},hour,minute,android.text.format.DateFormat.is24HourFormat(this)).show();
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
                // Compact fixture cards own their capability-aware controls. Do not duplicate them.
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
            // Explicit details use the same compact picker; no duplicate sliders.
            append(in,button("Expand fixture controls",false,()->{expandedLight=e;drafts.put(e,initialLight(e));render(true);}),5);
        }
        if(HomeApi.entity(e)&&("select".equals(domain(e))||"input_select".equals(domain(e)))&&available(s))
            append(in,button("Choose option",false,()->options(e)),7);
        new AlertDialog.Builder(this).setTitle(title).setView(in).setPositiveButton("Done",null).show();
    }
    private boolean editableLight(JSONObject c){
        JSONObject a=c.optJSONObject("tap_action");String k=a==null?"default":a.optString("kind");
        return "default".equals(k)||"details".equals(k)||"toggle".equals(k);
    }
    private JSONObject adapter(){return manifest==null?null:manifest.optJSONObject("lighting_adapter");}
    private JSONObject room(){JSONObject a=adapter();return a==null?null:a.optJSONObject("room");}
    private boolean roomVisible(){
        JSONObject r=room();
        return r!=null&&!showMusic&&!views.isEmpty()&&!dashboards.isEmpty()&&r.optString("dashboard").equals(dashboards.get(dash).optString("id"))&&r.optString("view").equals(views.get(view).optString("id"));
    }
    private boolean isRoom(String e){return ROOM.equals(e)&&roomVisible();}
    private String roomStatus(){
        JSONObject st=room()==null?null:states.get(room().optString("state"));
        return !available(st)?"Room status unavailable":"on".equals(st.optString("state"))?"STATIC OVERRIDE ACTIVE":"ROTATION ACTIVE";
    }
    private View roomCard(){
        LinearLayout p=surface();
        TextView title=word("ROOM LIGHTING",16,segmented()?highlight:text,true);append(p,title,0);
        TextView state=word(roomStatus(),12,muted,true);append(p,state,3);fixtureUpdates.add(()->state.setText(roomStatus()));
        LinearLayout power=horizontal();
        addWeighted(power,button("ALL ON",true,()->invoke(room().optString("all_on_script"),new JSONObject(),null)),0);
        addWeighted(power,button("ALL OFF",false,()->new AlertDialog.Builder(this).setTitle("Turn off all room lights?").setNegativeButton("Cancel",null).setPositiveButton("Turn off",(d,w)->invoke(room().optString("all_off_script"),new JSONObject(),null)).show()),6);append(p,power,6);
        boolean open=ROOM.equals(expandedLight);
        append(p,button(open?"SET STATIC COLOR  ▴":"SET STATIC COLOR  ▾",true,()->{if(open){expandedLight="";drafts.clear();}else{expandedLight=ROOM;drafts.clear();drafts.put(ROOM,initialLight(ROOM));}render(true);}),6);
        if(open)lightControls(p,ROOM,drafts.computeIfAbsent(ROOM,this::initialLight));
        return p;
    }
    private boolean managed(String e){
        JSONObject a=adapter();if(a==null||!"haqt-static-v1".equals(a.optString("contract"))||!a.optString("script").startsWith("script.")||!HomeApi.entity(a.optString("script")))return false;
        JSONArray xs=a.optJSONArray("entities");if(xs==null||xs.length()>96)return false;
        for(int i=0;i<xs.length();i++)if(e.equals(xs.optString(i))&&HomeApi.entity(e)&&"light".equals(domain(e)))return true;return false;
    }
    private static boolean mode(JSONObject a,String... supported){
        JSONArray v=a.optJSONArray("supported_color_modes");if(v==null)return false;
        for(int i=0;i<v.length();i++)for(String x:supported)if(x.equals(v.optString(i)))return true;
        return false;
    }
    private static int clamp(int n,int lo,int hi){return Math.max(lo,Math.min(hi,n));}
    private static int[] rgb(JSONArray a){
        if(a==null||a.length()!=3)return null;int[] v=new int[3];
        for(int i=0;i<3;i++){Object o=a.opt(i);if(!(o instanceof Number))return null;double n=((Number)o).doubleValue();if(n!=Math.rint(n)||n<0||n>255)return null;v[i]=(int)n;}return v;
    }
    private static JSONArray arr(int[] rgb){JSONArray a=new JSONArray();for(int v:rgb)a.put(v);return a;}
    private static int[] whiteRgb(int k){
        double t=clamp(k,2000,9000)/100d;
        return new int[]{clamp((int)Math.round(t<=66?255:329.698727446*Math.pow(t-60,-.1332047592)),0,255),
            clamp((int)Math.round(t<=66?99.4708025861*Math.log(t)-161.1195681661:288.1221695283*Math.pow(t-60,-.0755148492)),0,255),
            clamp((int)Math.round(t>=66?255:t<=19?0:138.5177312231*Math.log(t-10)-305.0447927307),0,255)};
    }
    private static final class LightDraft {
        int hue=0,sat=100,brightness=100,kelvin=4000,choice=0,transition=0;int[] exactRgb=null;
        int[] color(){if(exactRgb!=null)return exactRgb.clone();int c=Color.HSVToColor(new float[]{hue,sat/100f,1});return new int[]{Color.red(c),Color.green(c),Color.blue(c)};}
        void setRgb(int[] r){exactRgb=r.clone();float[] hsv=new float[3];Color.RGBToHSV(r[0],r[1],r[2],hsv);hue=clamp(Math.round(hsv[0]),0,359);sat=clamp(Math.round(hsv[1]*100),0,100);}
    }
    private LightDraft initialLight(String e){
        JSONObject a=attrs(states.get(e));LightDraft d=new LightDraft();
        if(isRoom(e)){
            d.choice=1;JSONObject selected=states.get(room().optString("selection"));
            try{JSONObject saved=new JSONObject(selected==null?"{}":selected.optString("state","{}"));int[] r=rgb(saved.optJSONArray("rgb"));if(r!=null)d.setRgb(r);
                d.brightness=clamp(saved.optInt("brightness",100),1,100);int k=saved.optInt("kelvin",0);if(k>=2000&&k<=9000){d.choice=2;d.kelvin=Math.round(k/100f)*100;}
            }catch(Exception ignored){}
            return d;
        }
        d.brightness=clamp((int)Math.round(a.optInt("brightness",255)*100d/255),1,100);
        int[] r=rgb(a.optJSONArray("rgb_color"));d.setRgb(r==null?new int[]{255,255,255}:r);
        d.kelvin=clamp(a.optInt("color_temp_kelvin",4000),1200,12000);
        if("color_temp".equals(a.optString("color_mode")))d.choice=2;
        else if(managed(e)||mode(a,"rgb","rgbw","rgbww","hs","xy"))d.choice=1;
        return d;
    }
    private View lightCard(JSONObject c,String e){
        JSONObject state=states.get(e),a=attrs(state);
        LinearLayout p=surface();p.setPadding(dp(12),dp(5),dp(7),dp(5));
        LinearLayout row=horizontal();boolean on=state!=null&&"on".equals(state.optString("state")),ok=available(state);
        boolean open=expandedLight.equals(e);
        int[] rc=rgb(a.optJSONArray("rgb_color"));
        int chip=rc==null?accent:Color.rgb(rc[0],rc[1],rc[2]);
        View dot=new View(this);dot.setBackground(box(on?chip:field,18,border));LinearLayout.LayoutParams dl=new LinearLayout.LayoutParams(dp(19),dp(30));dl.setMarginEnd(dp(9));row.addView(dot,dl);
        LinearLayout names=vertical();
        append(names,word(name(c,e)+(open?"  ▴":"  ▾"),14,text,true),0);
        String info=ok?(on?"ON":"OFF"):"Unavailable";
        if(on&&a.has("brightness"))info+="  •  "+clamp((int)Math.round(a.optInt("brightness",0)*100d/255),0,100)+"%";
        TextView infoText=word(info,11,muted,false);append(names,infoText,1);
        names.setMinimumHeight(dp(48));names.setGravity(Gravity.CENTER_VERTICAL);names.setContentDescription(name(c,e)+(open?", collapse":", expand controls"));names.setOnClickListener(v->{
            if(open){expandedLight="";drafts.remove(e);}else{expandedLight=e;drafts.clear();drafts.put(e,initialLight(e));}render(true);
        });
        row.addView(names,new LinearLayout.LayoutParams(0,-2,1));
        Button power=button(on?"ON":"OFF",on,()->{JSONObject current=states.get(e);if(available(current))invoke("on".equals(current.optString("state"))?"light.turn_off":"light.turn_on",entityPayload(e),null);});
        power.setContentDescription((on?"Turn off ":"Turn on ")+name(c,e));power.setEnabled(ok);
        LinearLayout.LayoutParams pl=new LinearLayout.LayoutParams(-2,-2);pl.setMarginStart(dp(6));row.addView(power,pl);
        fixtureUpdates.add(()->{JSONObject st=states.get(e),at=attrs(st);boolean live=available(st),lit=live&&"on".equals(st.optString("state"));
            String status=live?(lit?"ON":"OFF"):"Unavailable";if(lit&&at.has("brightness"))status+="  •  "+clamp((int)Math.round(at.optInt("brightness",0)*100d/255),0,100)+"%";
            infoText.setText(status);int[] rcNow=rgb(at.optJSONArray("rgb_color"));int shade=rcNow==null?accent:Color.rgb(rcNow[0],rcNow[1],rcNow[2]);
            dot.setBackground(box(lit?shade:field,18,border));power.setEnabled(live);power.setText(lit?"ON":"OFF");power.setTextColor(lit?onAccent:text);power.setBackground(segmented()?capsule(lit?accent:field):box(lit?accent:field,12,0));
        });
        append(p,row,0);
        if(open){if(ok)lightControls(p,e,drafts.computeIfAbsent(e,this::initialLight));else append(p,word("Device is unavailable. Collapse and retry after reconnecting.",13,muted,false),8);}
        return p;
    }
    private interface IntUpdate {void change(int n);}
    private SeekBar valueSlider(LinearLayout p,String title,String units,int min,int max,int step,int initial,int[] gradient,IntUpdate change){
        TextView label=word(title+"  •  "+initial+units,13,segmented()?highlight:text,true);append(p,label,7);
        LinearLayout r=horizontal();SeekBar slider=new SeekBar(this);slider.setMax(Math.max(1,(max-min)/step));slider.setProgress(clamp(Math.round((initial-min)/(float)step),0,slider.getMax()));
        slider.setMinimumHeight(dp(48));slider.setContentDescription(title);slider.setProgressTintList(ColorStateList.valueOf(highlight));slider.setThumbTintList(ColorStateList.valueOf(accent));
        if(gradient!=null){
            GradientDrawable g=new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,gradient);g.setCornerRadius(dp(8));g.setSize(dp(200),dp(12));
            slider.setProgressDrawable(g);
        }
        slider.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){public void onStartTrackingTouch(SeekBar b){}public void onStopTrackingTouch(SeekBar b){}public void onProgressChanged(SeekBar b,int n,boolean fromUser){int value=min+n*step;label.setText(title+"  •  "+value+units);change.change(value);}});
        Button minus=button("−",false,()->slider.setProgress(slider.getProgress()-1));minus.setContentDescription("Decrease "+title);
        Button plus=button("+",false,()->slider.setProgress(slider.getProgress()+1));plus.setContentDescription("Increase "+title);
        r.addView(minus,new LinearLayout.LayoutParams(dp(48),-2));r.addView(slider,new LinearLayout.LayoutParams(0,-2,1));r.addView(plus,new LinearLayout.LayoutParams(dp(48),-2));append(p,r,1);return slider;
    }
    private interface WheelUpdate {void color(int hue,int saturation);}
    private static final class ColorWheel extends View {
        private final LightDraft d;private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);WheelUpdate onColor;
        ColorWheel(android.content.Context c,LightDraft d){super(c);this.d=d;setFocusable(true);setContentDescription("Color wheel. Use hue and saturation sliders for accessible adjustment.");}
        @Override protected void onDraw(Canvas canvas){
            super.onDraw(canvas);float x=getWidth()/2f,y=getHeight()/2f,r=Math.max(1,Math.min(x,y)-10);
            paint.setShader(new SweepGradient(x,y,new int[]{Color.RED,Color.YELLOW,Color.GREEN,Color.CYAN,Color.BLUE,Color.MAGENTA,Color.RED},null));paint.setStyle(Paint.Style.FILL);canvas.drawCircle(x,y,r,paint);
            paint.setShader(new RadialGradient(x,y,r,new int[]{Color.WHITE,0x00ffffff},null,Shader.TileMode.CLAMP));canvas.drawCircle(x,y,r,paint);paint.setShader(null);
            double angle=Math.toRadians(d.hue);float sx=x+(float)Math.cos(angle)*r*d.sat/100f,sy=y+(float)Math.sin(angle)*r*d.sat/100f;
            paint.setStyle(Paint.Style.STROKE);paint.setStrokeWidth(5);paint.setColor(Color.BLACK);canvas.drawCircle(sx,sy,9,paint);paint.setStrokeWidth(3);paint.setColor(Color.WHITE);canvas.drawCircle(sx,sy,9,paint);paint.setStyle(Paint.Style.FILL);
        }
        @Override public boolean onTouchEvent(MotionEvent event){
            int action=event.getActionMasked();if(action==MotionEvent.ACTION_CANCEL){getParent().requestDisallowInterceptTouchEvent(false);return true;}
            if(action!=MotionEvent.ACTION_DOWN&&action!=MotionEvent.ACTION_MOVE&&action!=MotionEvent.ACTION_UP)return true;
            if(action==MotionEvent.ACTION_DOWN)getParent().requestDisallowInterceptTouchEvent(true);
            float x=event.getX()-getWidth()/2f,y=event.getY()-getHeight()/2f,r=Math.max(1,Math.min(getWidth(),getHeight())/2f-10);
            int hue=((int)Math.round(Math.toDegrees(Math.atan2(y,x)))+360)%360,sat=clamp((int)Math.round(Math.hypot(x,y)*100/r),0,100);
            if(onColor!=null)onColor.color(hue,sat);
            if(action==MotionEvent.ACTION_UP){getParent().requestDisallowInterceptTouchEvent(false);performClick();}return true;
        }
        @Override public boolean performClick(){super.performClick();return true;}
    }
    private void lightControls(LinearLayout p,String e,LightDraft d){
        JSONObject a=attrs(states.get(e));boolean roomTarget=isRoom(e),own=managed(e)||roomTarget;
        boolean color=own||mode(a,"rgb","rgbw","rgbww","hs","xy"),white=own||mode(a,"color_temp"),bright=own||hasColorMode(a)||a.has("brightness");
        int lo=own?2000:clamp(a.optInt("min_color_temp_kelvin",2000),1200,12000);
        int hi=own?9000:clamp(a.optInt("max_color_temp_kelvin",6500),1200,12000);
        if(hi<=lo)white=false;
        if(d.choice==1&&!color||d.choice==2&&!white)d.choice=0;
        if(d.choice==2)d.kelvin=own?clamp(Math.round(d.kelvin/100f)*100,lo,hi):clamp(d.kelvin,lo,hi);
        if(own&&d.choice==0)d.choice=1;
        View swatch=new View(this);TextView swatchInfo=word("",13,text,true);
        Runnable preview=()->{int[] c=d.choice==2?whiteRgb(d.kelvin):d.color();int v=Color.rgb(c[0]*d.brightness/100,c[1]*d.brightness/100,c[2]*d.brightness/100);swatch.setBackground(box(v,14,border));swatchInfo.setText(d.choice==2?d.kelvin+" K":"Hue "+d.hue+"°  •  "+d.sat+"%");};
        if(color||white){LinearLayout previewRow=horizontal();previewRow.addView(swatch,new LinearLayout.LayoutParams(0,dp(42),1));LinearLayout.LayoutParams sl=new LinearLayout.LayoutParams(-2,-2);sl.setMarginStart(dp(10));previewRow.addView(swatchInfo,sl);append(p,previewRow,7);preview.run();}
        if(color||white){
            ArrayList<Button> choices=new ArrayList<>();
            if(!own)choices.add(button("Level",d.choice==0,()->{d.choice=0;render(true);}));
            if(color)choices.add(button("Color",d.choice==1,()->{d.choice=1;render(true);}));
            if(white)choices.add(button("White tones",d.choice==2,()->{d.choice=2;render(true);}));
            LinearLayout r=horizontal();for(Button b:choices)addWeighted(r,b,4);append(p,r,6);
        }
        if(d.choice==1&&color){
            ColorWheel wheel=new ColorWheel(this,d);
            LinearLayout wheelRow=horizontal();wheelRow.setGravity(Gravity.CENTER);
            int wheelSize=Math.min(230,Math.max(150,getResources().getConfiguration().screenWidthDp-76));
            wheelRow.addView(wheel,new LinearLayout.LayoutParams(dp(wheelSize),dp(wheelSize)));append(p,wheelRow,6);
            SeekBar hue=valueSlider(p,"Hue","°",0,359,1,d.hue,new int[]{Color.RED,Color.YELLOW,Color.GREEN,Color.CYAN,Color.BLUE,Color.MAGENTA,Color.RED},n->{d.exactRgb=null;d.hue=n;preview.run();wheel.invalidate();});
            SeekBar sat=valueSlider(p,"Saturation","%",0,100,1,d.sat,null,n->{d.exactRgb=null;d.sat=n;preview.run();wheel.invalidate();});
            wheel.onColor=(h,ss)->{d.exactRgb=null;d.hue=h;d.sat=ss;hue.setProgress(h);sat.setProgress(ss);preview.run();wheel.invalidate();};
            LinearLayout presets=horizontal();for(int preset:new int[]{Color.RED,Color.GREEN,Color.BLUE,Color.MAGENTA,Color.YELLOW,Color.WHITE}){
                View v=new View(this);v.setBackground(box(preset,9,border));v.setContentDescription(String.format(Locale.ROOT,"Color #%06X",preset&0xffffff));v.setMinimumHeight(dp(48));
                v.setOnClickListener(w->{d.setRgb(new int[]{Color.red(preset),Color.green(preset),Color.blue(preset)});render(true);});addWeighted(presets,v,6);
            }append(p,presets,6);
        }else if(d.choice==2&&white){
            final int start=lo,end=hi;int step=own?100:Math.max(1,(hi-lo)/100);
            valueSlider(p,"White temperature"," K",start,end,step,d.kelvin,new int[]{0xffff8b1a,0xfffff8ef,0xffa5c6ff},n->{d.kelvin=n;preview.run();});
            LinearLayout presets=horizontal();for(int k:new int[]{2700,4000,6500})if(k>=start&&k<=end)addWeighted(presets,button(k+" K",false,()->{d.kelvin=k;render(true);}),5);if(presets.getChildCount()>0)append(p,presets,4);
        }
        if(bright)valueSlider(p,"Brightness","%",1,100,1,d.brightness,null,n->{d.brightness=n;preview.run();});
        if(!own&&(a.optInt("supported_features",0)&32)!=0)valueSlider(p,"Transition"," s",0,30,1,d.transition,null,n->d.transition=n);
        append(p,button(own?"APPLY STATIC COLOR":"Apply settings",true,()->applyLight(e,d)),7);
        if(roomTarget)append(p,button("SWITCH TO REGULAR MODE",false,()->invoke(room().optString("return_script"),new JSONObject(),null)),5);
        else if(own)append(p,button("RETURN TO ROTATION",false,()->{JSONObject data=new JSONObject();put(data,"command","return");put(data,"fixture_entity",e);invoke(adapter().optString("script"),data,null);}),5);
        else if(a.optJSONArray("effect_list")!=null&&a.optJSONArray("effect_list").length()>0)append(p,button("Native effects",false,()->chooseLightEffect(e)),5);
        append(p,button("Collapse",false,()->{expandedLight="";drafts.remove(e);render(true);}),4);
    }
    private void applyLight(String e,LightDraft d){
        JSONObject state=states.get(e);
        if(isRoom(e)){JSONObject data=new JSONObject();put(data,"command","white_on");put(data,"static_rgb",arr(d.choice==2?whiteRgb(d.kelvin):d.color()));put(data,"static_kelvin",d.choice==2?clamp(d.kelvin,2000,9000):0);put(data,"static_brightness",d.brightness);invoke(room().optString("apply_script"),data,null);return;}
        if(!available(state))return;JSONObject a=attrs(state),data;
        if(managed(e)){data=new JSONObject();put(data,"command","apply");put(data,"fixture_entity",e);put(data,"static_rgb",arr(d.choice==2?whiteRgb(d.kelvin):d.color()));put(data,"static_kelvin",d.choice==2?clamp(d.kelvin,2000,9000):0);put(data,"static_brightness",d.brightness);invoke(adapter().optString("script"),data,null);return;}
        data=entityPayload(e);if(hasColorMode(a)||a.has("brightness"))put(data,"brightness_pct",d.brightness);
        if(d.choice==1&&mode(a,"rgb","rgbw","rgbww","hs","xy"))put(data,"rgb_color",arr(d.color()));
        if(d.choice==2&&mode(a,"color_temp"))put(data,"color_temp_kelvin",clamp(d.kelvin,a.optInt("min_color_temp_kelvin",1200),a.optInt("max_color_temp_kelvin",12000)));
        if(d.transition>0&&(a.optInt("supported_features",0)&32)!=0)put(data,"transition",d.transition);
        invoke("light.turn_on",data,null);
    }
    private void chooseLightEffect(String e){
        JSONArray effects=attrs(states.get(e)).optJSONArray("effect_list");if(effects==null)return;
        ArrayList<String> names=new ArrayList<>();for(int i=0;i<Math.min(256,effects.length());i++){String x=effects.optString(i,"");if(!x.isEmpty()&&x.length()<=160)names.add(x);}
        new AlertDialog.Builder(this).setTitle("Native effect").setItems(names.toArray(new String[0]),(di,n)->{JSONObject data=entityPayload(e);put(data,"effect",names.get(n));invoke("light.turn_on",data,null);}).setNegativeButton("Cancel",null).show();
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
    private RokuAdapter rokuView(){
        if(showMusic||dash<0||dash>=dashboards.size()||view<0||view>=views.size())return null;
        return RokuAdapter.forView(manifest,dashboards.get(dash),views.get(view));
    }
    private RokuAdapter rokuCard(JSONObject c){
        if(c==null||!"media-control".equals(c.optString("type")))return null;
        RokuAdapter roku=rokuView();
        return roku!=null&&roku.player.equals(c.optString("entity"))?roku:null;
    }
    private Button rokuButton(String title,String command,RokuAdapter roku,boolean enabled){
        JSONObject payload=entityPayload(roku.remote);put(payload,"command",command);
        Button b=button(title,false,()->invoke("remote.send_command",payload,null));
        b.setEnabled(enabled);b.setMinHeight(dp(55));b.setContentDescription(title);return b;
    }
    private Button rokuPower(String title,String service,RokuAdapter roku,boolean enabled){
        Button b=button(title,false,()->invoke(service,entityPayload(roku.remote),null));
        b.setEnabled(enabled);b.setMinHeight(dp(50));b.setContentDescription(title);return b;
    }
    private void rokuRow(LinearLayout card,View... items){
        LinearLayout row=horizontal();row.setGravity(Gravity.CENTER_VERTICAL);
        for(View v:items)addWeighted(row,v,6);append(card,row,6);
    }
    private View rokuRemoteCard(RokuAdapter roku,JSONObject cfg){
        LinearLayout card=surface();JSONObject player=states.get(roku.player),remote=states.get(roku.remote),a=attrs(player);
        boolean online=api!=null&&available(remote),awake=online&&!"off".equals(remote.optString("state"));
        boolean playerOnline=api!=null&&available(player)&&!"off".equals(player.optString("state"));
        append(card,word(name(cfg,roku.player),18,segmented()?highlight:text,true),0);
        String source=a.optString("source","");
        String statusText=display(player)+(source.isEmpty()?"":" • "+label(source,100));
        append(card,word(statusText,14,muted,false),4);
        if(!online)append(card,word("Remote unavailable • check the TV connection and refresh.",13,muted,false),4);
        rokuRow(card,rokuPower("POWER ON","remote.turn_on",roku,online),rokuPower("POWER OFF","remote.turn_off",roku,online));
        append(card,word("NAVIGATION",14,segmented()?accent:text,true),12);
        rokuRow(card,rokuButton("Home","home",roku,awake),rokuButton("▲","up",roku,awake),rokuButton("Back","back",roku,awake));
        rokuRow(card,rokuButton("◀","left",roku,awake),rokuButton("OK","select",roku,awake),rokuButton("▶","right",roku,awake));
        rokuRow(card,rokuButton("Replay","replay",roku,awake),rokuButton("▼","down",roku,awake),rokuButton("Options","info",roku,awake));
        append(card,word("PLAYBACK",14,segmented()?accent:text,true),12);
        rokuRow(card,rokuButton("Rewind","reverse",roku,awake),rokuButton("Play / pause","play",roku,awake),rokuButton("Fast forward","forward",roku,awake));
        append(card,word("VOLUME",14,segmented()?accent:text,true),12);
        rokuRow(card,rokuButton("Vol −","volume_down",roku,awake),rokuButton("Mute","volume_mute",roku,awake),rokuButton("Vol +","volume_up",roku,awake));
        List<String> sources=roku.sources(player);
        Button choose=button("Choose input / app",false,()->{
            List<String> live=roku.sources(states.get(roku.player));if(live.isEmpty())return;
            new AlertDialog.Builder(this).setTitle("TV inputs and apps").setItems(live.toArray(new String[0]),(d,n)->{
                JSONObject input=entityPayload(roku.player);put(input,"source",live.get(n));
                invoke("media_player.select_source",input,null);
            }).setNegativeButton("Cancel",null).show();
        });
        choose.setEnabled(playerOnline&&!sources.isEmpty());choose.setMinHeight(dp(50));append(card,choose,12);
        if(sources.isEmpty())append(card,word("Inputs and apps appear when the TV reports its available sources.",12,muted,false),4);
        return card;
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
    private boolean allowedInvocation(String service,JSONObject p) {
        if("input_datetime.set_datetime".equals(service)){
            if(p==null||p.length()!=2||showMusic||views.isEmpty())return false;String e=p.optString("entity_id"),time=p.optString("time");JSONObject state=states.get(e);Set<String> targets=new HashSet<>();entities(views.get(view).optJSONArray("cards"),targets,false,0);
            return HomeApi.entity(e)&&e.startsWith("input_datetime.")&&targets.contains(e)&&available(state)&&attrs(state).optBoolean("has_time",false)&&!attrs(state).optBoolean("has_date",false)&&time.matches("(?:[01][0-9]|2[0-3]):[0-5][0-9]:00");
        }
        if(RokuCommandPolicy.managedService(service)){
            RokuAdapter roku=rokuView();if(roku==null)return false;
            JSONObject state=states.get(service.startsWith("remote.")?roku.remote:roku.player);
            if(!available(state))return false;
            return roku.allows(service,p,states.get(roku.player));
        }
        JSONObject r=room();
        if(r!=null&&roomVisible()&&p!=null&&HomeApi.entity(service)&&service.startsWith("script.")){
            if(service.equals(r.optString("return_script"))||service.equals(r.optString("all_on_script"))||service.equals(r.optString("all_off_script")))return p.length()==0;
            if(service.equals(r.optString("apply_script"))){int k=p.optInt("static_kelvin",-1),b=p.optInt("static_brightness",-1);return p.length()==4&&"white_on".equals(p.optString("command"))&&rgb(p.optJSONArray("static_rgb"))!=null&&(k==0||k>=2000&&k<=9000&&k%100==0)&&b>=1&&b<=100;}
        }
        JSONObject adapter=adapter();
        if(adapter!=null&&service.equals(adapter.optString("script"))&&p!=null&&managed(p.optString("fixture_entity"))){
            String command=p.optString("command");
            if("return".equals(command))return p.length()==2;
            int k=p.optInt("static_kelvin",-1),b=p.optInt("static_brightness",-1);
            return "apply".equals(command)&&p.length()==5&&rgb(p.optJSONArray("static_rgb"))!=null&&(k==0||k>=2000&&k<=9000&&k%100==0)&&b>=1&&b<=100;
        }
        if(p!=null&&p.length()==0&&HomeApi.entity(service)&&service.startsWith("script.")&&currentReviewedScript(service))return true;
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
            if(service.equals("light.turn_on")&&key.equals("rgb_color")){if(rgb(p.optJSONArray(key))==null)return false;continue;}
            if(service.equals("light.turn_on")&&key.equals("transition")){double d=p.optDouble(key,-1);if(!Double.isFinite(d)||d<0||d>30)return false;continue;}
            if(service.equals("light.turn_on")&&key.equals("effect")){
                String target=p.optString("entity_id",""),e=p.optString(key,"");JSONArray effects=attrs(states.get(target)).optJSONArray("effect_list");
                if(effects==null||e.isEmpty()||e.length()>160)return false;boolean found=false;for(int i=0;i<effects.length();i++)if(e.equals(effects.optString(i)))found=true;if(!found)return false;continue;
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
        // Mobile-first player deck, library tabs and queue. Uses only the app's existing theme tokens.
        LinearLayout head=horizontal();
        LinearLayout heading=vertical();
        append(heading,musicCaps("MUSIC ASSISTANT"),0);
        append(heading,word("Your music",25,text,true),1);
        maStatusView=word(maStatus,12,muted,false);append(heading,maStatusView,3);
        head.addView(heading,new LinearLayout.LayoutParams(0,-2,1));
        Button settings=musicPill("⚙",false,()->connectMusic());
        settings.setContentDescription("Music Assistant connection settings");
        head.addView(settings,new LinearLayout.LayoutParams(dp(48),dp(48)));
        append(body,head,12);
        if(musicApi==null){
            LinearLayout welcome=surface();
            append(welcome,word("Your library, anywhere",20,text,true),0);
            append(welcome,word("Connect your Music Assistant server to choose a player, browse your music and manage playback.",14,muted,false),7);
            append(welcome,musicPill("Connect Music Assistant",true,()->connectMusic()),12);
            append(body,welcome,12);
        }else{
            append(body,musicPill(maBigNowPlaying?"‹ Back to library":"Open Now Playing  ›",true,()->{
                maBigNowPlaying=!maBigNowPlaying;maSeekDraftKey="";maSeekDraftPosition=-1;render(false);refreshMusic(false);
            }),8);
            maDeckView=musicDeck();append(body,maDeckView,12);
            if(maBigNowPlaying){
                maOptionsView=musicQueueSettings();append(body,maOptionsView,12);
                return;
            }
            LinearLayout libraryHeader=horizontal();
            LinearLayout heading2=vertical();
            append(heading2,musicCaps(maQueueOpen?"UP NEXT":maSearching?"SEARCH RESULTS":"YOUR LIBRARY"),0);
            append(heading2,word(maQueueOpen?"Playback queue":maCollection!=null?label(maCollection.optString("name","Collection"),55):maSearching?"Search music":musicLibraryLabel(),22,text,true),2);
            libraryHeader.addView(heading2,new LinearLayout.LayoutParams(0,-2,1));
            Button refresh=musicPill("↻",false,()->refreshMusic(true));refresh.setContentDescription("Refresh music library and player");
            libraryHeader.addView(refresh,new LinearLayout.LayoutParams(dp(48),dp(48)));
            append(body,libraryHeader,18);

            if(!maHistory.isEmpty())append(body,musicPill("‹ Back to previous results",false,()->backMusic()),7);
            LinearLayout routes=vertical();
            String[] labels={"Tracks","Albums","Artists","Playlists","Radio","Queue"};
            String[] ids={"tracks","albums","artists","playlists","radios","queue"};
            int width=getResources().getConfiguration().screenWidthDp;
            int cols=width>=570?6:3;
            LinearLayout row=null;
            for(int i=0;i<ids.length;i++){
                if(i%cols==0){row=horizontal();append(routes,row,6);}
                final String id=ids[i]; final boolean queue=id.equals("queue");
                Button tab=musicPill(labels[i],queue?maQueueOpen:!maQueueOpen&&!maSearching&&maCollection==null&&id.equals(maType),()->{
                    maHistory.clear();maCollection=null;maArtistTab="albums";maArtistSource="";maSearching=false;maFilter="";
                    if(queue){maQueueOpen=true;maQueue=new JSONArray();}
                    else {maType=id;maOffset=0;maQueueOpen=false;maLibrary=new JSONArray();}
                    changeMusicView();
                });
                addWeighted(row,tab,6);
            }
            append(body,routes,8);
            if(!maQueueOpen){
                if(isArtistCollection())append(body,artistHeader(),8);
                append(body,musicPill(maSearching?"Search in "+musicSearchLabel():"Search Library & Spotify",true,()->globalMusicSearch()),8);
                if(maSearching)append(body,word("Source: "+musicSearchLabel()+"  •  "+musicSearchTypeLabel(maSearchType),12,muted,false),4);
                LinearLayout search=horizontal();
                Button filter=musicPill(maFilter.isEmpty()?"⌕  Filter "+(isArtistCollection()?maArtistTab:musicLibraryLabel().toLowerCase(Locale.ROOT)):"⌕  "+label(maFilter,38),false,()->{if(maSearching)globalMusicSearch();else musicFilter();});
                search.addView(filter,new LinearLayout.LayoutParams(0,-2,1));
                if(!maFilter.isEmpty()){
                    Button clear=musicPill("×",false,()->{if(maSearching&&!maHistory.isEmpty()){backMusic();return;}maSearching=false;maFilter="";maOffset=0;maLibrary=new JSONArray();changeMusicView();});
                    clear.setContentDescription("Clear library filter");
                    LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(dp(48),-2);lp.setMarginStart(dp(6));search.addView(clear,lp);
                }
                append(body,search,8);
                if(maBrowseBusy&&maLibrary.length()>0)append(body,word("Refreshing results…",12,muted,false),2);
                if(!maBrowseError.isEmpty())append(body,word(maBrowseError,12,muted,false),2);
                if(!maBrowseNotice.isEmpty())append(body,word(maBrowseNotice,12,muted,false),2);
                renderMusicItems(maLibrary,false);
                if(!maSearching){
                LinearLayout pages=horizontal();
                Button prev=musicPill("‹ Previous",false,()->{maOffset=Math.max(0,maOffset-MA_PAGE);changeMusicView();});
                prev.setEnabled(maOffset>0);addWeighted(pages,prev,0);
                TextView pageNumber=word("Page "+(maOffset/MA_PAGE+1),13,muted,true);pageNumber.setGravity(Gravity.CENTER);
                addWeighted(pages,pageNumber,6);
                Button next=musicPill("Next ›",false,()->{maOffset+=MA_PAGE;changeMusicView();});next.setEnabled(maLibrary.length()>=MA_PAGE);
                addWeighted(pages,next,6);append(body,pages,8);
                }else append(body,word("all".equals(maSearchType)?"Up to 12 results per category; genres and radio come from your library.":"Up to 24 results; refine your query for more.",12,muted,false),7);
            } else renderMusicItems(maQueue,true);
        }
        // HA-integrated players are deliberately secondary, not interleaved with the direct MA library.
        if(!musicEntities.isEmpty()){
            Button more=musicPill(maShowHomePlayers?"Hide Home Assistant media players":"Home Assistant media players  ›",false,()->{
                maShowHomePlayers=!maShowHomePlayers;render(true);
            });
            append(body,more,18);
            if(maShowHomePlayers)for(String e:musicEntities)if(HomeApi.entity(e)&&"media_player".equals(domain(e)))append(body,player(e,null),8);
        }
    }
    private String musicSearchLabel(){return "spotify".equals(maSearchSource)?"Spotify":"library".equals(maSearchSource)?"Library":"Library + Spotify";}
    private static String musicSearchTypeLabel(String value){
        for(int i=0;i<MA_SEARCH_TYPES.length;i++)if(MA_SEARCH_TYPES[i].equals(value))return MA_SEARCH_LABELS[i];
        return MA_SEARCH_LABELS[0];
    }
    private static boolean librarySearchType(String type){return "genre".equals(type)||"radio".equals(type);}
    private static String searchResultGroup(String type){return "radio".equals(type)?"radio":type+"s";}
    private static JSONArray musicSearchTypes(String type,String source){
        JSONArray result=new JSONArray();
        if(!"all".equals(type))return result.put(type);
        for(String candidate:MA_SEARCH_TYPES)if(!"all".equals(candidate)&&(!"spotify".equals(source)||!librarySearchType(candidate)))result.put(candidate);
        return result;
    }
    private static String collectionCommand(JSONObject o){
        if(o==null||!o.has("item_id")||o.optString("provider","").isEmpty())return null;
        switch(o.optString("media_type","")){
            case "album":return "music/albums/album_tracks";
            case "artist":return "music/artists/artist_tracks";
            case "playlist":return "music/playlists/playlist_tracks";
            case "genre":return "library".equals(o.optString("provider"))&&o.optString("item_id").matches("[0-9]{1,18}")?"music/genres/tracks":null;
            default:return null;
        }
    }
    private boolean isArtistCollection(){return maCollection!=null&&"artist".equals(maCollection.optString("media_type"));}
    private static String artistIdentity(JSONObject artist){
        return artist==null?"":new JSONArray().put(artist.optString("provider")).put(artist.optString("item_id")).toString();
    }
    private JSONObject artistDetail(JSONObject artist){
        JSONObject detail=maArtistDetails.get(artistIdentity(artist));return detail==null?artist:detail;
    }
    private static JSONObject spotifyArtist(JSONObject artist){
        JSONArray mappings=artist==null?null:artist.optJSONArray("provider_mappings");
        if(mappings!=null)for(int i=0;i<Math.min(32,mappings.length());i++){
            JSONObject map=mappings.optJSONObject(i);if(map==null||!"spotify".equals(map.optString("provider_domain"))||!map.optBoolean("available",true))continue;
            String provider=map.optString("provider_instance"),id=map.optString("item_id");
            if(!provider.isEmpty()&&!id.isEmpty()){JSONObject item=maArgs("provider",provider);put(item,"item_id",id);return item;}
        }
        return null;
    }
    private JSONObject artistBrowseIdentity(){
        if(!isArtistCollection())return maCollection;
        JSONObject spotify=spotifyArtist(artistDetail(maCollection));
        return "spotify".equals(maArtistSource)&&spotify!=null?spotify:maCollection;
    }
    private LinearLayout artistHeader(){
        JSONObject detail=artistDetail(maCollection);
        LinearLayout card=surface(),heading=horizontal();
        ImageView portrait=new ImageView(this);portrait.setBackground(box(field,12,0));portrait.setClipToOutline(true);portrait.setScaleType(ImageView.ScaleType.CENTER_CROP);portrait.setContentDescription("Artist artwork");
        heading.addView(portrait,new LinearLayout.LayoutParams(dp(92),dp(92)));
        loadMusicArt(artworkProxy(detail).isEmpty()?maCollection:detail,portrait,256);
        LinearLayout words=vertical();words.setPadding(dp(10),0,0,0);
        append(words,musicCaps("ARTIST"),0);append(words,word(label(detail.optString("name",maCollection.optString("name","Artist")),100),20,text,true),2);
        JSONObject metadata=detail.optJSONObject("metadata");
        JSONArray genres=metadata==null?null:metadata.optJSONArray("genres");
        if(genres!=null&&genres.length()>0){ArrayList<String> names=new ArrayList<>();for(int i=0;i<Math.min(4,genres.length());i++)if(genres.opt(i) instanceof String)names.add(label(genres.optString(i),30));if(!names.isEmpty())append(words,word(String.join(" • ",names),12,muted,false),3);}
        heading.addView(words,new LinearLayout.LayoutParams(0,-2,1));append(card,heading,0);
        String description=metadata==null?"":label(metadata.optString("description",""),1000);
        if(!description.isEmpty())append(card,word(description,13,text,false),8);
        if("library".equals(maCollection.optString("provider"))&&spotifyArtist(detail)!=null){
            LinearLayout sources=horizontal();
            for(String source:new String[]{"library","spotify"}){
                Button tab=musicPill("spotify".equals(source)?"Spotify catalog":"Saved library",source.equals(maArtistSource)||("library".equals(source)&&maArtistSource.isEmpty()),()->{
                    if(source.equals(maArtistSource))return;maArtistSource=source;maOffset=0;maFilter="";maLibrary=new JSONArray();changeMusicView();
                });addWeighted(sources,tab,5);
            }
            append(card,sources,8);
        }
        LinearLayout routes=horizontal();
        for(String tab:new String[]{"albums","tracks"}){
            Button choice=musicPill("albums".equals(tab)?"Albums":"Tracks",tab.equals(maArtistTab),()->{
                if(tab.equals(maArtistTab))return;maArtistTab=tab;maOffset=0;maFilter="";maLibrary=new JSONArray();changeMusicView();
            });addWeighted(routes,choice,5);
        }
        append(card,routes,7);
        JSONObject source=artistBrowseIdentity();boolean library=source!=null&&"library".equals(source.optString("provider"));
        append(card,word(library?"Saved library "+maArtistTab:("albums".equals(maArtistTab)?"Albums from selected music provider":"Tracks from selected music provider"),12,muted,false),5);
        return card;
    }
    private final class MusicLevel{
        final boolean searching=maSearching, queue=maQueueOpen;
        final JSONObject collection=maCollection;
        final String type=maType,filter=maFilter,source=maSearchSource,searchType=maSearchType,artistTab=maArtistTab,artistSource=maArtistSource;
        final int offset=maOffset,position=scroll==null?0:scroll.getScrollY();
        final JSONArray rows=maLibrary;final String notice=maBrowseNotice;
    }
    private void snapshotMusic(){
        if(maHistory.size()>=8)maHistory.removeLast();
        maHistory.push(new MusicLevel());
    }
    private void openMusic(JSONObject item){
        if(collectionCommand(item)==null)return;
        snapshotMusic();maCollection=item;maArtistTab="albums";maArtistSource=isArtistCollection()&&"library".equals(item.optString("provider"))&&maSearching&&!"library".equals(maSearchSource)&&spotifyArtist(item)!=null?"spotify":"";maSearching=false;maQueueOpen=false;
        maOffset=0;maFilter="";maLibrary=new JSONArray();changeMusicView();
    }
    private void backMusic(){
        if(maHistory.isEmpty())return;
        MusicLevel level=maHistory.pop();maGeneration++;maBusy=false;maBrowseGeneration++;maBrowseBusy=false;maBrowseError="";
        maSearching=level.searching;maQueueOpen=level.queue;maCollection=level.collection;
        maType=level.type;maFilter=level.filter;maSearchSource=level.source;maSearchType=level.searchType;maArtistTab=level.artistTab;maArtistSource=level.artistSource;maOffset=level.offset;maLibrary=level.rows;maBrowseNotice=level.notice;
        maStatus="Restored previous music results";render(false);
        if(scroll!=null)scroll.post(()->scroll.scrollTo(0,level.position));
    }
    private void globalMusicSearch(){
        LinearLayout panel=vertical();panel.setPadding(dp(20),dp(5),dp(20),dp(8));
        EditText query=new EditText(this);query.setHint("Search music by name");query.setSingleLine(true);
        query.setText(maSearching?maFilter:"");
        append(panel,query,6);
        append(panel,word("Result type",13,muted,true),8);
        Spinner category=new Spinner(this,Spinner.MODE_DROPDOWN);
        ArrayAdapter<String> choices=new ArrayAdapter<>(this,android.R.layout.simple_spinner_item,MA_SEARCH_LABELS);
        choices.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        category.setAdapter(choices);
        for(int i=0;i<MA_SEARCH_TYPES.length;i++)if(MA_SEARCH_TYPES[i].equals(maSearchType))category.setSelection(i);
        append(panel,category,5);
        append(panel,word("Search source",13,muted,true),8);
        RadioGroup sources=new RadioGroup(this);sources.setOrientation(RadioGroup.VERTICAL);
        String[] names={"Library + Spotify","Library only","Spotify only"},ids={"both","library","spotify"};
        int[] viewIds={View.generateViewId(),View.generateViewId(),View.generateViewId()};
        RadioButton[] sourceButtons=new RadioButton[3];
        for(int i=0;i<3;i++){RadioButton choice=new RadioButton(this);choice.setId(viewIds[i]);choice.setText(names[i]);sources.addView(choice);sourceButtons[i]=choice;if(ids[i].equals(maSearchSource))sources.check(viewIds[i]);}
        append(panel,sources,5);
        TextView note=word("",12,muted,false);append(panel,note,6);
        category.setOnItemSelectedListener(new android.widget.AdapterView.OnItemSelectedListener(){
            public void onItemSelected(AdapterView<?> parent,View view,int index,long id){
                boolean local=librarySearchType(MA_SEARCH_TYPES[index]);
                sourceButtons[0].setEnabled(!local);sourceButtons[2].setEnabled(!local);
                if(local)sources.check(viewIds[1]);
                note.setText(local?"Music Assistant searches saved library genres and radio stations only. Open a genre to browse its mapped tracks.":"Choose a category to search for matching names. All music also includes saved library genres and stations.");
            }
            public void onNothingSelected(AdapterView<?> parent){}
        });
        ScrollView wrapper=new ScrollView(this);wrapper.addView(panel);
        AlertDialog dialog=new AlertDialog.Builder(this).setTitle("Search music").setView(wrapper).setNegativeButton("Cancel",null).setPositiveButton("Search",null).create();
        dialog.setOnShowListener(ignored->dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
            String text=query.getText().toString().trim();
            if(text.isEmpty()){query.setError("Enter a search term");return;}
            if(text.contains("://")){query.setError("Enter a title or artist instead of a URL");return;}
            String type=MA_SEARCH_TYPES[category.getSelectedItemPosition()];
            String source="both";
            for(int i=0;i<3;i++)if(sources.getCheckedRadioButtonId()==viewIds[i])source=ids[i];
            if(librarySearchType(type))source="library";
            snapshotMusic();maCollection=null;maArtistTab="albums";maArtistSource="";maQueueOpen=false;maSearching=true;maOffset=0;maFilter=label(text,120);maLibrary=new JSONArray();
            maSearchType=type;maSearchSource=source;dialog.dismiss();changeMusicView();
        }));
        dialog.show();
    }
    private static String artworkProxy(JSONObject item){
        if(item==null)return "";
        ArrayList<JSONObject> images=new ArrayList<>();
        if(item.optJSONObject("image")!=null)images.add(item.optJSONObject("image"));
        JSONObject metadata=item.optJSONObject("metadata");
        JSONArray nested=metadata==null?null:metadata.optJSONArray("images");
        if(nested!=null)for(int i=0;i<Math.min(12,nested.length());i++)if(nested.optJSONObject(i)!=null)images.add(nested.optJSONObject(i));
        for(JSONObject image:images){
            String key=image.optString("proxy_id","");if(key.matches("[a-fA-F0-9]{64}"))return key.toLowerCase(Locale.ROOT);
        }
        // PlayerMedia.image_url may be the server's internal generated proxy URL.
        // Ignore its origin entirely; extract only an exact canonical opaque path.
        try{
            String path=new java.net.URI(item.optString("image_url","")).getRawPath();
            if(path!=null&&path.matches("/imageproxy/[a-fA-F0-9]{64}/?"))return path.substring(12,76).toLowerCase(Locale.ROOT);
        }catch(Exception ignored){}
        return "";
    }
    private void loadMusicArt(JSONObject item,ImageView image,int size){
        MusicApi api=musicApi;String proxy=artworkProxy(item);
        if(api==null||proxy.isEmpty())return;
        final String key=api.origin+"/"+proxy+"/"+size;
        android.graphics.Bitmap cached=maArtCache.get(key);
        if(cached!=null){image.setImageBitmap(cached);image.setVisibility(View.VISIBLE);return;}
        Long failed=maArtFailed.get(key);if(failed!=null&&android.os.SystemClock.elapsedRealtime()-failed<60000)return;
        ArrayList<java.lang.ref.WeakReference<ImageView>> pending=maArtPending.get(key);
        if(pending!=null){if(pending.size()<8)pending.add(new java.lang.ref.WeakReference<>(image));return;}
        if(maArtPending.size()>=28)return;
        final ArrayList<java.lang.ref.WeakReference<ImageView>> targets=new ArrayList<>();
        targets.add(new java.lang.ref.WeakReference<>(image));maArtPending.put(key,targets);
        artWorker.execute(()->{
            android.graphics.Bitmap bitmap=null;javax.net.ssl.HttpsURLConnection request=null;
            try{
                request=(javax.net.ssl.HttpsURLConnection)new java.net.URL(api.origin+"/imageproxy/"+proxy+"?size="+size).openConnection();
                request.setConnectTimeout(4000);request.setReadTimeout(4500);request.setInstanceFollowRedirects(false);
                if(request.getResponseCode()==200&&request.getContentLengthLong()<=1000000){
                    byte[] data;try(java.io.InputStream in=request.getInputStream()){data=HomeApi.readBounded(in,1000000);}
                    android.graphics.BitmapFactory.Options bounds=new android.graphics.BitmapFactory.Options();bounds.inJustDecodeBounds=true;
                    android.graphics.BitmapFactory.decodeByteArray(data,0,data.length,bounds);
                    if(bounds.outWidth>0&&bounds.outHeight>0&&bounds.outWidth<=512&&bounds.outHeight<=512)
                        bitmap=android.graphics.BitmapFactory.decodeByteArray(data,0,data.length);
                }
            }catch(Exception ignored){}finally{if(request!=null)request.disconnect();}
            final android.graphics.Bitmap rendered=bitmap;
            handler.post(()->{
                if(api!=musicApi||isDestroyed()||maArtPending.get(key)!=targets)return;
                maArtPending.remove(key);
                if(rendered==null){maArtFailed.put(key,android.os.SystemClock.elapsedRealtime());while(maArtFailed.size()>64)maArtFailed.remove(maArtFailed.keySet().iterator().next());return;}
                maArtCache.put(key,rendered);while(maArtCache.size()>32)maArtCache.remove(maArtCache.keySet().iterator().next());
                for(java.lang.ref.WeakReference<ImageView> ref:targets){ImageView target=ref.get();if(target!=null){target.setImageBitmap(rendered);target.setVisibility(View.VISIBLE);}}
            });
        });
    }
    private String musicLibraryLabel(){
        switch(maType){case"albums":return "Albums";case"artists":return "Artists";case"playlists":return "Playlists";case"radios":return "Radio";default:return "Tracks";}
    }
    private TextView musicCaps(String value) {
        TextView t=word(value,11,accent,true);t.setLetterSpacing(.10f);return t;
    }
    private Button musicPill(String value,boolean chosen,Runnable action) {
        Button b=button(value,chosen,action);b.setTextSize(13);b.setMinHeight(dp(48));b.setMinWidth(0);
        b.setPadding(dp(8),dp(4),dp(8),dp(4));b.setBackground(segmented()?capsule(chosen?accent:field):box(chosen?accent:field,23,chosen?0:border));return b;
    }
    private LinearLayout musicDeck(){
        LinearLayout deck=surface();deck.setPadding(dp(16),dp(14),dp(16),dp(14));
        JSONObject p=maPlayers.get(maPlayer);
        LinearLayout cap=horizontal();TextView now=musicCaps("NOW PLAYING");cap.addView(now,new LinearLayout.LayoutParams(0,-2,1));
        Button output=musicPill(p==null?"Choose player":(maPlayer.equals(localDeviceId)?"This Device":label(p.optString("name","Player"),24))+"  ▾",false,()->chooseMusicPlayer());
        output.setContentDescription("Choose playback player");cap.addView(output,new LinearLayout.LayoutParams(-2,-2));append(deck,cap,0);
        if(localDeviceWanted||!localDeviceStatus.equals("This Device disabled"))append(deck,word(localDeviceStatus,12,muted,false),4);
        if(localDeviceWanted&&maPlayer.equals(localDeviceId)&&!localDeviceId.isEmpty()){
            String audio;
            switch(localAudioState){
                case PLAYING:audio="Local audio pipeline playing";break;
                case BUFFERING:audio="Local audio buffering";break;
                case INTERRUPTED:audio="Local audio interrupted • use Play to retry";break;
                case FAILED:audio="Local audio output failed • use Play to retry";break;
                default:audio="Local audio idle";
            }
            append(deck,word(audio+" · "+LocalPlaybackService.outputHint(this),12,muted,false),3);
        }
        JSONObject current=maActiveQueue==null?null:maActiveQueue.optJSONObject("current_item");
        JSONObject media=current==null?(p==null?null:p.optJSONObject("current_media")):current.optJSONObject("media_item");
        if(media==null)media=current;
        String track=media==null?"Nothing playing":label(media.optString("name",media.optString("title","Nothing playing")),100);
        String artist=media==null?"Select a player to start":musicArtist(media);
        LinearLayout identity=maBigNowPlaying?vertical():horizontal();
        TextView tile=word("♫",30,onAccent,true);tile.setGravity(Gravity.CENTER);
        GradientDrawable artwork=new GradientDrawable(GradientDrawable.Orientation.TL_BR,new int[]{accent,accent});
        artwork.setCornerRadius(dp(14));tile.setBackground(artwork);
        tile.setContentDescription("Music illustration");
        FrameLayout artFrame=new FrameLayout(this);
        artFrame.addView(tile,new FrameLayout.LayoutParams(-1,-1));
        ImageView artView=new ImageView(this);artView.setScaleType(ImageView.ScaleType.CENTER_CROP);
        artView.setBackground(artwork);artView.setClipToOutline(true);
        artView.setContentDescription("Album artwork");artView.setVisibility(View.GONE);
        artFrame.addView(artView,new FrameLayout.LayoutParams(-1,-1));
        if(maBigNowPlaying){
            int size=dp(Math.min(260,Math.max(130,getResources().getConfiguration().screenWidthDp-112)));
            LinearLayout.LayoutParams artSize=new LinearLayout.LayoutParams(size,size);artSize.gravity=Gravity.CENTER_HORIZONTAL;artSize.bottomMargin=dp(16);
            identity.addView(artFrame,artSize);
        }else identity.addView(artFrame,new LinearLayout.LayoutParams(dp(76),dp(76)));
        JSONObject artMedia=media;
        if(artworkProxy(artMedia).isEmpty()&&current!=null&&!artworkProxy(current).isEmpty())artMedia=current;
        if(artworkProxy(artMedia).isEmpty()&&p!=null)artMedia=p.optJSONObject("current_media");
        loadMusicArt(artMedia,artView,maBigNowPlaying?512:256);
        LinearLayout details=vertical();details.setPadding(dp(13),0,0,0);
        append(details,word(track,19,text,true),0);
        if(!artist.isEmpty())append(details,word(artist,13,muted,false),4);
        String state=p==null?"No player selected":p.optBoolean("available",false)?label(p.optString("playback_state","Ready"),40):"Player unavailable";
        append(details,word(state,12,accent,true),4);
        if(maBigNowPlaying){details.setPadding(0,0,0,0);identity.addView(details,new LinearLayout.LayoutParams(-1,-2));}
        else identity.addView(details,new LinearLayout.LayoutParams(0,-2,1));
        append(deck,identity,8);
        Button lyrics=musicPill("Lyrics",false,()->showMusicLyrics());
        lyrics.setEnabled(currentLyricsTrack()!=null&&musicApi!=null);
        append(deck,lyrics,6);
        if(p!=null){
            LinearLayout transport=horizontal();String[] captions={"⏮","▶ / Ⅱ","⏭","■"};
            String[] actions={"previous","play_pause","next","stop"};String[] descriptions={"Previous track","Play or pause","Next track","Stop playback"};
            final String playerId=maId(p,"player_id");
            for(int i=0;i<actions.length;i++){
                final String cmd=actions[i];Button b=musicPill(captions[i],i==1,()->actMusic("players/cmd/"+cmd,maArgs("player_id",playerId)));
                b.setContentDescription(descriptions[i]);b.setEnabled(!playerId.isEmpty()&&p.optBoolean("available",false));addWeighted(transport,b,7);
            }
            append(deck,transport,12);
            final String timelineKey=NowPlayingTimeline.key(maPlayer,maActiveQueue);
            maRenderedTimelineKey=timelineKey;
            boolean fresh=maTimeline!=null&&timelineKey.equals(maTimeline.key)&&!maTimeline.staleAt(android.os.SystemClock.elapsedRealtime());
            long seconds=fresh?maTimeline.secondsAt(android.os.SystemClock.elapsedRealtime()):maActiveQueue==null?0:maActiveQueue.optLong("elapsed_time",0);
            long length=NowPlayingTimeline.duration(maActiveQueue);
            if(!timelineKey.equals(maSeekDraftKey)){maSeekDraftKey="";maSeekDraftPosition=-1;}
            if(length>0){
                TextView times=word(musicTime(seconds)+"  /  "+musicTime(length),12,muted,false);times.setGravity(Gravity.END);maProgressText=times;
                if(maBigNowPlaying&&p.optBoolean("available",false)&&!playerId.isEmpty()&&length<Integer.MAX_VALUE){
                    SeekBar seek=new SeekBar(this);maProgressBar=seek;seek.setMax((int)length);
                    seek.setProgress(maSeekDraftPosition>=0?Math.min((int)length,maSeekDraftPosition):(int)Math.min(length,Math.max(seconds,0)));
                    if(maSeekDraftPosition>=0)times.setText(musicTime(seek.getProgress())+"  /  "+musicTime(length));
                    seek.setProgressTintList(android.content.res.ColorStateList.valueOf(accent));seek.setContentDescription("Track position");
                    seek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){
                        public void onProgressChanged(SeekBar b,int n,boolean fromUser){
                            if(fromUser){maSeekDraftKey=timelineKey;maSeekDraftPosition=n;}
                            times.setText(musicTime(n)+"  /  "+musicTime(length));
                        }
                        public void onStartTrackingTouch(SeekBar b){maSeekTracking=true;}
                        public void onStopTrackingTouch(SeekBar b){maSeekTracking=false;}
                    });
                    append(deck,seek,8);append(deck,musicPill("Seek to selected time",false,()->{
                        if(maTimeline==null||maTimeline.staleAt(android.os.SystemClock.elapsedRealtime())||!timelineKey.equals(maTimeline.key)||!timelineKey.equals(NowPlayingTimeline.key(maPlayer,maActiveQueue))){setMusicStatus("Track changed; wait for the current position.");return;}
                        JSONObject args=maArgs("player_id",playerId);put(args,"position",seek.getProgress());maSeekDraftKey="";maSeekDraftPosition=-1;actMusic("players/cmd/seek",args);
                    }),3);
                }else {
                    ProgressBar progress=new ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal);
                    progress.setMax((int)Math.min(Integer.MAX_VALUE,length));progress.setProgress((int)Math.min(length,Math.max(seconds,0)));
                    progress.setProgressTintList(android.content.res.ColorStateList.valueOf(accent));maProgressBar=progress;append(deck,progress,7);
                }
                append(deck,times,1);
            }
            if(maBigNowPlaying&&p.optBoolean("available",false)&&!playerId.isEmpty()&&p.has("volume_muted")&&!p.isNull("volume_muted")){
                boolean mutedNow=p.optBoolean("volume_muted");
                append(deck,musicPill(mutedNow?"Unmute":"Mute",mutedNow,()->{
                    JSONObject args=maArgs("player_id",playerId);put(args,"muted",!mutedNow);actMusic("players/cmd/volume_mute",args);
                }),6);
            }
            if(p.optBoolean("available",false)&&p.has("volume_level")&&!p.isNull("volume_level")) {
                LinearLayout volumeLine=horizontal();SeekBar volume=new SeekBar(this);volume.setMax(100);volume.setProgress(p.optInt("volume_level",0));
                volume.setContentDescription("Music Assistant player volume");
                TextView val=word("VOL "+volume.getProgress()+"%",12,muted,true);volumeLine.addView(val,new LinearLayout.LayoutParams(dp(70),-2));
                volumeLine.addView(volume,new LinearLayout.LayoutParams(0,dp(46),1));
                volume.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){
                    public void onProgressChanged(SeekBar b,int n,boolean fromUser){val.setText("VOL "+n+"%");}
                    public void onStartTrackingTouch(SeekBar b){}
                    public void onStopTrackingTouch(SeekBar b){}
                });
                Button apply=musicPill("Set",false,()->{JSONObject args=maArgs("player_id",playerId);put(args,"volume_level",volume.getProgress());actMusic("players/cmd/volume_set",args);});
                apply.setEnabled(!playerId.isEmpty());volumeLine.addView(apply,new LinearLayout.LayoutParams(dp(54),-2));append(deck,volumeLine,6);
            }
        }
        return deck;
    }
    private JSONObject currentLyricsTrack(){
        JSONObject queue=maActiveQueue;
        if(queue==null||!queue.optBoolean("active",false))return null;
        JSONObject current=queue.optJSONObject("current_item"),track=current==null?null:current.optJSONObject("media_item");
        if(track==null||!"track".equals(track.optString("media_type"))||track.optString("item_id","").isEmpty()||track.optString("provider","").isEmpty())return null;
        return track;
    }
    private static String boundedLyrics(Object obj){
        if(!(obj instanceof String))return "";
        String value=(String)obj;
        if(value.length()>64000)value=value.substring(0,64000);
        return value.replaceAll("[\\p{Cc}&&[^\\n\\r\\t]]","").trim();
    }
    private static String lyricDisplay(String plain,String timed){
        if(timed.isEmpty())return plain;
        StringBuilder output=new StringBuilder();
        java.util.regex.Pattern stamp=java.util.regex.Pattern.compile("^\\[(\\d{1,3}:\\d{2})(?:[.:]\\d{1,3})?\\]\\s*(.*)$");
        for(String line:timed.split("\\r?\\n",1200)){
            java.util.regex.Matcher match=stamp.matcher(line);
            if(match.matches()&&!match.group(2).isEmpty()){
                output.append(match.group(1)).append("   ").append(match.group(2)).append('\n');
                if(output.length()>64000)break;
            }
        }
        return output.length()>0?output.toString().trim():plain;
    }
    private void showMusicLyrics(){
        MusicApi api=musicApi;JSONObject track=currentLyricsTrack();
        if(api==null||track==null)return;
        JSONObject metadata=track.optJSONObject("metadata");
        String plain=boundedLyrics(metadata==null?null:metadata.opt("lyrics")),timed=boundedLyrics(metadata==null?null:metadata.opt("lrc_lyrics"));
        String title=label(track.optString("name","Current track"),90);
        LinearLayout panel=vertical();panel.setPadding(dp(20),dp(6),dp(20),dp(10));
        TextView detail=word("Lyrics for selected track",12,muted,true);append(panel,detail,0);
        TextView content=word("Loading lyrics from Music Assistant…",16,text,false);content.setTextIsSelectable(true);content.setLineSpacing(dp(5),1.06f);append(panel,content,8);
        ScrollView body=new ScrollView(this);body.addView(panel);
        AlertDialog dialog=new AlertDialog.Builder(this).setTitle("Lyrics • "+title).setView(body).setPositiveButton("Close",null).create();
        dialog.show();
        java.util.function.BiConsumer<String,String> display=(p,t)->{
            String value=lyricDisplay(p,t);
            detail.setText(t.isEmpty()?"Lyrics":"Lyrics • timestamps if provided");
            content.setText(value.isEmpty()?"No lyrics are available for this track from Music Assistant.":value);
        };
        if(!plain.isEmpty()||!timed.isEmpty()){display.accept(plain,timed);return;}
        if(track.toString().length()>128000){content.setText("Lyrics unavailable for this track.");return;}
        // Read only; use MA's own provider selection, never a lyrics site or URL.
        reads.execute(()->{
            String p="",t="";boolean failed=false;
            try(MusicApi.Session connection=api.open()){
                Object value=connection.call("metadata/get_track_lyrics",maArgs("track",track));
                if(value instanceof JSONArray){p=boundedLyrics(((JSONArray)value).opt(0));t=boundedLyrics(((JSONArray)value).opt(1));}
                else failed=true;
            }catch(Exception ex){failed=true;}
            final String lyric=p,lrc=t;final boolean error=failed;
            handler.post(()->{
                if(isDestroyed()||!dialog.isShowing()||api!=musicApi)return;
                if(error)content.setText("Lyrics are unavailable right now. Music Assistant could not return them.");
                else display.accept(lyric,lrc);
            });
        });
    }
    private LinearLayout musicQueueSettings(){
        LinearLayout card=surface();append(card,musicCaps("PLAYBACK OPTIONS"),0);
        JSONObject queue=maActiveQueue, player=maPlayers.get(maPlayer);
        String id=maId(queue,"queue_id");
        boolean usable=player!=null&&player.optBoolean("available",false)&&!id.isEmpty();
        if(!usable||queue==null){
            append(card,word("Select an available player and Music Assistant queue.",14,muted,false),6);return card;
        }
        String repeat=queue.optString("repeat_mode","off");
        LinearLayout top=horizontal();
        Button shuffle=musicQueueToggle(queue,id,"Shuffle","shuffle_enabled","shuffle",!queue.optBoolean("is_dynamic",false));
        addWeighted(top,shuffle,0);
        String repeatName=Arrays.asList("off","all","one").contains(repeat)?repeat:"off";
        Button cycle=musicPill("Repeat: "+repeatName,!repeatName.equals("off"),()->{
            String next=repeatName.equals("off")?"all":repeatName.equals("all")?"one":"off";
            JSONObject args=maArgs("queue_id",id);put(args,"repeat_mode",next);actMusic("player_queues/repeat",args);
        });
        cycle.setEnabled(queue.has("repeat_mode"));addWeighted(top,cycle,7);append(card,top,7);
        LinearLayout bottom=horizontal();
        addWeighted(bottom,musicQueueToggle(queue,id,"Crossfade","crossfade_enabled","crossfade",queue.optBoolean("crossfade_available",false)),0);
        addWeighted(bottom,musicQueueToggle(queue,id,"Autoplay","autoplay_enabled","autoplay",repeatName.equals("off")||queue.optBoolean("autoplay_enabled")),7);
        append(card,bottom,7);
        return card;
    }
    private Button musicQueueToggle(JSONObject queue,String id,String title,String key,String command,boolean enabled){
        boolean before=queue.optBoolean(key,false);
        Button action=musicPill(title+": "+(before?"On":"Off"),before,()->{
            JSONObject args=maArgs("queue_id",id);put(args,key,!before);actMusic("player_queues/"+command,args);
        });
        action.setEnabled(enabled&&queue.has(key));return action;
    }
    private static String musicTime(long seconds){long s=Math.max(0,seconds);return String.format(Locale.ROOT,"%d:%02d",s/60,s%60);}
    private String musicArtist(JSONObject item){
        JSONArray artists=item.optJSONArray("artists");
        if(artists!=null&&artists.optJSONObject(0)!=null)return label(artists.optJSONObject(0).optString("name",""),90);
        return label(item.optString("artist",item.optString("owner","")),90);
    }
    private void renderMusicItems(JSONArray items,boolean queue) {
        LinearLayout list=surface();list.setPadding(dp(11),dp(7),dp(11),dp(7));
        if(items.length()==0) {
            append(list,word((queue?maBusy:maBrowseBusy)?"Loading music…":queue?"No tracks in this queue.":"No items on this page.",14,muted,false),2);
        }
        for(int i=0;i<Math.min(items.length(),maSearching&&!queue?72:MA_PAGE);i++){
            JSONObject row=items.optJSONObject(i);if(row==null)continue;
            JSONObject item=queue?row.optJSONObject("media_item"):row;if(item==null)item=row;
            final JSONObject selected=item;
            String title=label(item.optString("name",item.optString("title","Unknown")),86);
            LinearLayout entry=horizontal();entry.setMinimumHeight(dp(62));
            TextView marker=word(queue?String.format(Locale.ROOT,"%02d",i+1):"♫",17,accent,true);marker.setGravity(Gravity.CENTER);
            marker.setBackground(box(field,9,0));FrameLayout thumbFrame=new FrameLayout(this);
            thumbFrame.addView(marker,new FrameLayout.LayoutParams(-1,-1));
            ImageView thumb=new ImageView(this);thumb.setVisibility(View.GONE);thumb.setScaleType(ImageView.ScaleType.CENTER_CROP);
            thumb.setBackground(box(field,9,0));thumb.setClipToOutline(true);thumb.setContentDescription("Album artwork");
            thumbFrame.addView(thumb,new FrameLayout.LayoutParams(-1,-1));entry.addView(thumbFrame,new LinearLayout.LayoutParams(dp(42),dp(42)));
            if(i<24)loadMusicArt(artworkProxy(item).isEmpty()?row:item,thumb,160);
            LinearLayout copy=vertical();copy.setPadding(dp(10),0,dp(5),0);append(copy,word(title,15,text,true),0);
            String artist=musicArtist(item);if(!artist.isEmpty())append(copy,word(artist,12,muted,false),3);
            entry.addView(copy,new LinearLayout.LayoutParams(0,-2,1));
            if(!queue){
                if(maSearching){
                    String type=label(item.optString("media_type",""),24), provider=label(item.optString("provider",""),40);
                    if(!type.isEmpty())append(copy,word(type+(provider.isEmpty()?"":" · "+provider),11,muted,false),2);
                }
                if(collectionCommand(item)!=null){
                    Button open=musicPill("Open",false,()->openMusic(selected));
                    open.setContentDescription("Open "+title);
                    entry.addView(open,new LinearLayout.LayoutParams(dp(64),dp(48)));
                }
                JSONObject p=maPlayers.get(maPlayer);
                if(MusicItemActions.valid(item)){
                Button choose=musicPill("⋮",false,()->offerMusic(selected,title));
                choose.setContentDescription("Music actions for "+title);
                choose.setEnabled(musicApi!=null);
                entry.addView(choose,new LinearLayout.LayoutParams(dp(48),dp(48)));
                }
            }
            if(i>0){View separator=new View(this);separator.setBackgroundColor(border);list.addView(separator,new LinearLayout.LayoutParams(-1,dp(1)));}
            append(list,entry,0);
        }
        append(body,list,8);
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
        if(maPlayers.isEmpty()&&musicApi!=null)refreshMusic(true);
        List<String> keys=new ArrayList<>(maPlayers.keySet()); CharSequence[] captions=new CharSequence[keys.size()];
        for(int i=0;i<keys.size();i++){
            JSONObject p=maPlayers.get(keys.get(i));
            captions[i]=(keys.get(i).equals(localDeviceId)?"This Device":label(p.optString("name","Player"),100))+(p.optBoolean("available",false)?"":" (offline)");
        }
        new AlertDialog.Builder(this).setTitle("Music Assistant player")
            .setSingleChoiceItems(captions,keys.indexOf(maPlayer),(d,n)->{
                maPlayer=keys.get(n);LocalPlaybackService.selectFromUi(this,musicApi,!localDeviceId.isEmpty()&&maPlayer.equals(localDeviceId));requirePlayerChoice=false;resumeLocalSelection=false;maActiveQueue=null;maQueue=new JSONArray();d.dismiss();changeMusicView();
            }).setNegativeButton("Cancel",null)
            .setNeutralButton(LocalDevice.supported()?(localDeviceWanted?"Disable Your Device Playback":musicStore.rememberedLocalPlayback()?"Reconnect / disable phone":"Enable Your Device for Playback"):"Local playback info",(d,n)->{
                if(LocalDevice.supported())toggleLocalDevice();else new AlertDialog.Builder(this).setTitle("This Device").setMessage("Build HAQt with the optional Sendspin SDK to enable real phone playback. This lightweight build controls remote players only.").setPositiveButton("OK",null).show();
            }).show();
    }
    private void musicFilter() {
        EditText filter=new EditText(this);filter.setSingleLine(true);filter.setHint("Search this library");filter.setText(maFilter);
        new AlertDialog.Builder(this).setTitle("Filter library").setView(filter)
            .setNegativeButton("Cancel",null).setPositiveButton("Filter",(d,n)->{
                maFilter=filter.getText().toString().trim();if(maFilter.length()>120)maFilter=maFilter.substring(0,120);
                maOffset=0;maLibrary=new JSONArray();changeMusicView();
            }).show();
    }
    private void itemActionMessage(String message){new AlertDialog.Builder(this).setTitle("Music Assistant").setMessage(message).setPositiveButton("OK",null).show();}
    private void confirmItemAction(String action,String details,String command,JSONObject args){
        if(args==null){itemActionMessage("This action is not available for the selected item.");return;}
        final MusicApi intendedApi=musicApi;
        new AlertDialog.Builder(this).setTitle(action).setMessage(details)
            .setNegativeButton("Cancel",null).setPositiveButton("Confirm",(d,n)->{if(intendedApi==musicApi)actMusic(command,args);else itemActionMessage("Music Assistant connection changed; reopen this item to try again.");}).show();
    }
    private void offerMusic(JSONObject item,String title) {
        if(!MusicItemActions.valid(item)||musicApi==null||maCommandBusy)return;
        final MusicApi api=musicApi;final int ticket=++itemActionGeneration;
        final String target=maPlayer;JSONObject p=maPlayers.get(target);
        final boolean available=p!=null&&p.optBoolean("available",false)&&MusicItemActions.target(target);
        final String where=available?label(p.optString("name","Player"),80):"No available playback player";
        // A read-only exact provider lookup distinguishes membership from favorites.
        // Do not infer that absence of a favorite means the item is outside the library.
        final AlertDialog loading=new AlertDialog.Builder(this).setTitle(title).setMessage("Checking available music actions…").setNegativeButton("Cancel",(d,n)->itemActionGeneration++).create();
        loading.setOnCancelListener(d->itemActionGeneration++);loading.show();
        itemActionWorker.execute(()->{
            JSONObject library=null;boolean lookupOk=false;
            JSONArray providers=new JSONArray();
            try(MusicApi.Session c=api.open()){
                try{Object value=c.call("music/get_library_item",MusicItemActions.lookup(item));if(value instanceof JSONObject)library=(JSONObject)value;lookupOk=true;}catch(Exception ignored){}
                try{Object value=c.call("providers",new JSONObject());if(value instanceof JSONArray)providers=(JSONArray)value;}catch(Exception ignored){}
            }catch(Exception ignored){}
            final JSONObject saved=library;final boolean checked=lookupOk;final JSONArray loadedProviders=providers;
            handler.post(()->{if(isDestroyed()||api!=musicApi||ticket!=itemActionGeneration){loading.dismiss();return;}loading.dismiss();
                ArrayList<String> labels=new ArrayList<>();ArrayList<Runnable> actions=new ArrayList<>();
                if(available&&!"genre".equals(item.optString("media_type"))){
                    String[] names={"Play now","Play next","Add to queue","Shuffle + play"};String[] opts={"play","next","add","replace"};
                    for(int i=0;i<names.length;i++){final int n=i;labels.add(names[n]);actions.add(()->actMusic("player_queues/play_media",MusicItemActions.play(item,target,opts[n],n==3)));}
                }
                if(MusicItemActions.seed(item)){
                    final boolean supportsMix=MusicItemActions.mixSupported(item,loadedProviders);
                    labels.add("Play "+title+" Endless Mix"+(available&&supportsMix?"":" (unavailable)"));
                    actions.add(()->{if(!available||!supportsMix){itemActionMessage("An available player and compatible similar-tracks provider are required for Endless Mix.");return;}
                        confirmItemAction("Play Endless Mix","Replace the queue on "+where+" with an endless mix seeded by "+title+"?","player_queues/play_media",MusicItemActions.endless(item,target));});
                    labels.add("Create Quiz");actions.add(()->prepareItemQuiz(api,item,title,target,where,available));
                }
                if("playlist".equals(item.optString("media_type"))){labels.add("Create AI Radio Station");actions.add(()->prepareItemRadio(api,item,title,target,where,available));}
                boolean starred=saved!=null&&saved.optBoolean("favorite",false);
                if(starred){labels.add("★ Remove star");actions.add(()->confirmItemAction("Remove star","Unfavorite "+title+" without removing it from your library?","music/favorites/set_item",MusicItemActions.unstar(item)));}
                else{labels.add("☆ Star and save to library");actions.add(()->confirmItemAction("Star and save","Add "+title+" to your Music Assistant library and favorites?","music/favorites/set_item",MusicItemActions.save(item,true)));}
                if(!"genre".equals(item.optString("media_type"))&&!MusicItemActions.inLibrary(saved)){labels.add(checked?"Add to library":"Add to library (membership unverified)");actions.add(()->confirmItemAction("Add to library","Save "+title+" without starring it?","music/library/add_item",MusicItemActions.save(item,false)));}
                else if(!"genre".equals(item.optString("media_type"))&&MusicItemActions.remove(saved)!=null){labels.add("Remove from library");actions.add(()->confirmItemAction("Remove from library","Remove "+title+" from Music Assistant and any enabled source-library sync? Dependent-item removal is disabled.","music/library/remove_item",MusicItemActions.remove(saved)));}
                new AlertDialog.Builder(this).setTitle(title+" • "+where).setItems(labels.toArray(new String[0]),(d,n)->{if(api==musicApi)actions.get(n).run();}).setNegativeButton("Cancel",null).show();
            });
        });
    }
    private void prepareItemRadio(MusicApi api,JSONObject item,String title,String target,String where,boolean available){
        if(!available||!target.equals(maPlayer)||api!=musicApi){itemActionMessage("Choose an available playback player before creating an AI Radio station.");return;}
        setMusicStatusRaw("Checking configured AI Radio hosts…");final int ticket=++itemActionGeneration;
        itemActionWorker.execute(()->{
            JSONArray hosts=new JSONArray();try(MusicApi.Session c=api.open()){Object result=c.call("ai_radio/hosts/list",new JSONObject());if(result instanceof JSONArray)hosts=(JSONArray)result;}catch(Exception ignored){}
            final JSONArray choices=hosts;handler.post(()->{
                if(isDestroyed()||api!=musicApi||ticket!=itemActionGeneration)return;
                ArrayList<String> names=new ArrayList<>(),ids=new ArrayList<>();
                for(int i=0;i<choices.length();i++){JSONObject host=choices.optJSONObject(i);if(host!=null&&MusicItemActions.target(host.optString("id"))){ids.add(host.optString("id"));names.add(label(host.optString("name","Host"),80));}}
                if(ids.isEmpty()){setMusicStatusRaw("AI Radio unavailable");itemActionMessage("AI Radio needs an enabled plugin, permission to read and edit provider configuration, and at least one configured host.");return;}
                setMusicStatusRaw("Choose an existing AI Radio host");
                new AlertDialog.Builder(this).setTitle("AI Radio host").setItems(names.toArray(new String[0]),(d,n)->{
                    EditText name=new EditText(this);name.setSingleLine(true);name.setText(label(title+" Radio",145));
                    new AlertDialog.Builder(this).setTitle("Create AI Radio Station").setMessage("Playlist: "+title+"\nHost: "+names.get(n)+"\nDefault player: "+where+"\nSaves a station only; does not begin playback.").setView(name)
                        .setNegativeButton("Cancel",null).setPositiveButton("Create",(dialog,k)->{
                            if(api==musicApi)confirmItemAction("Save AI Radio Station","Create this station using "+names.get(n)+"? Future playback may use configured AI services.","ai_radio/stations/save",MusicItemActions.station(item,ids.get(n),target,name.getText().toString().trim()));
                        }).show();
                }).setNegativeButton("Cancel",null).show();
            });
        });
    }
    private void prepareItemQuiz(MusicApi api,JSONObject item,String title,String target,String where,boolean available){
        if(!available||!target.equals(maPlayer)||api!=musicApi){itemActionMessage("Choose an available playback player before creating a quiz.");return;}
        setMusicStatusRaw("Checking Music Quiz availability…");final int ticket=++itemActionGeneration;
        itemActionWorker.execute(()->{
            boolean allowed=false;
            try(MusicApi.Session c=api.open()){
                Object types=c.call("music_quiz/available_quiz_types",new JSONObject()), options=c.call("music_quiz/playback_options",new JSONObject());
                boolean typeOk=false;if(types instanceof JSONArray)for(int i=0;i<((JSONArray)types).length();i++)if("guess_the_song".equals(((JSONArray)types).optString(i)))typeOk=true;
                if(typeOk&&options instanceof JSONObject){JSONArray venues=((JSONObject)options).optJSONArray("venue_players");if(venues!=null)for(int i=0;i<venues.length();i++){JSONObject v=venues.optJSONObject(i);if(v!=null&&target.equals(v.optString("player_id")))allowed=true;}}
            }catch(Exception ignored){}
            final boolean supported=allowed;handler.post(()->{
                if(isDestroyed()||api!=musicApi||ticket!=itemActionGeneration)return;
                if(!supported){setMusicStatusRaw("Music Quiz unavailable");itemActionMessage("Music Quiz needs the enabled plugin, host permission, Guess the Song, and a compatible selected venue player.");return;}
                setMusicStatusRaw("Music Quiz available");String[] rounds={"5 rounds","10 rounds","15 rounds"};
                new AlertDialog.Builder(this).setTitle("Create Guess the Song Quiz").setItems(rounds,(d,n)->{
                    if(api==musicApi)confirmItemAction("Create Quiz","Create a "+rounds[n]+" game using only "+title+" on "+where+"? This may replace a finished game or use the configured AI distractor service; it will not start playback.","music_quiz/create",MusicItemActions.quiz(item,"guess_the_song",target,(n+1)*5));
                }).setNegativeButton("Cancel",null).show();
            });
        });
    }
    private String musicPageKey(){return new JSONArray().put(maType).put(maSearchSource).put(maSearchType).put(maSearching).put(maFilter).put(maOffset).put(maCollection==null?"":maCollection.optString("provider")).put(maCollection==null?"":maCollection.optString("item_id")).put(maArtistTab).put(maArtistSource).toString();}
    private void clearMusicPages(){maPageCache.clear();maArtistDetails.clear();maBrowseGeneration++;maBrowseBusy=false;maBrowseError="";maBrowseNotice="";lastMaPlayersRead=-1;}
    private void changeMusicView(){
        maGeneration++;maBusy=false;maBrowseGeneration++;maBrowseBusy=false;maBrowseError="";
        MusicPage cached=maQueueOpen?null:maPageCache.get(musicPageKey());
        if(!maQueueOpen){maLibrary=cached==null?new JSONArray():cached.rows;maBrowseNotice=cached==null?"":cached.notice;}
        // Explicit navigation should immediately show the new page, not keep
        // painting old artist results while a slow provider responds.
        if(!maQueueOpen)maBrowseBusy=cached==null;
        render(false);
        if(!maQueueOpen)maBrowseBusy=false;
        refreshMusic(cached==null||android.os.SystemClock.elapsedRealtime()-cached.at>=60000,true);
    }
    private void refreshBrowse(boolean force){
        final MusicApi api=musicApi;
        if(api==null||!showMusic||maQueueOpen||maBrowseBusy)return;
        final String key=musicPageKey();
        MusicPage cached=maPageCache.get(key);
        if(!force&&cached!=null)return;
        final int ticket=++maBrowseGeneration;
        final String kind=maType,filter=maFilter,sourceName=maSearchSource,searchType=maSearchType,artistTab=maArtistTab;
        final boolean searching=maSearching,artist=isArtistCollection();
        final int offset=maOffset;
        final JSONObject collection=maCollection,identity=artist?artistBrowseIdentity():collection;
        final boolean detailNeeded=artist&&!maArtistDetails.containsKey(artistIdentity(collection));
        maBrowseBusy=true;maBrowseError="";
        browseWorker.execute(()->{
            if(ticket!=maBrowseGeneration||api!=musicApi)return;
            JSONArray rows=new JSONArray();String failure="",notice="";
            try(MusicApi.Session connection=api.open()){
                if(searching){
                    if(!filter.isEmpty()&&!filter.contains("://")){
                        JSONArray providers="library".equals(sourceName)?new JSONArray().put("library"):
                            "spotify".equals(sourceName)?new JSONArray().put("spotify"):new JSONArray().put("library").put("spotify");
                        JSONArray types=musicSearchTypes(searchType,sourceName);int limit="all".equals(searchType)?12:24;
                        Object value=connection.call("music/search",new JSONObject().put("search_query",filter).put("media_types",types).put("limit",limit).put("providers",providers));
                        if(value instanceof JSONObject){JSONObject groups=(JSONObject)value;for(int category=0;category<types.length();category++){
                            JSONArray found=groups.optJSONArray(searchResultGroup(types.optString(category)));
                            if(found!=null)for(int i=0;i<Math.min(limit,found.length());i++)if(found.optJSONObject(i)!=null)rows.put(found.optJSONObject(i));
                        }}else throw new java.io.IOException("Search results unavailable.");
                    }
                }else{
                    JSONObject args=new JSONObject().put("limit",MA_PAGE).put("offset",offset);
                    if(!filter.isEmpty())args.put("search",filter);
                    String command="music/"+kind+"/library_items";
                    if(collection!=null&&collectionCommand(collection)!=null){
                        command=artist?("albums".equals(artistTab)?"music/artists/artist_albums":"music/artists/artist_tracks"):collectionCommand(collection);
                        args.put("item_id",identity.optString("item_id"));if(!"music/genres/tracks".equals(command))args.put("provider_instance_id_or_domain",identity.optString("provider"));
                    }
                    Object value=connection.call(command,args);
                    if(value instanceof JSONArray)rows=(JSONArray)value;else throw new java.io.IOException("Music listing unavailable.");
                    // Spotify no longer exposes ARTIST_TRACKS (MA 2.11.2 intentionally returns
                    // an empty list). Make one bounded artist-qualified search; do not enumerate
                    // albums or substitute same-name artists. Saved library stays authoritative.
                    if(artist&&"tracks".equals(artistTab)&&rows.length()==0){
                        ArtistTrackSearch.Request fallback=ArtistTrackSearch.request(collection,identity,filter,offset);
                        if(fallback!=null){
                            Object response=connection.call("music/search",fallback.args());
                            if(!(response instanceof JSONObject))throw new java.io.IOException("Artist catalog search unavailable.");
                            rows=ArtistTrackSearch.rows((JSONObject)response,fallback);
                            notice=rows.length()>0?"Spotify matching tracks • limited search results, not the full discography. Browse Albums for all available releases.":"No exact artist matches in Spotify's limited track search. Browse Albums for available releases.";
                        }else if(offset==0&&"library".equals(identity.optString("provider"))){
                            notice=filter.isEmpty()?"No saved tracks credited to this artist. Try Spotify catalog or Albums.":"No saved tracks match this filter.";
                        }
                    }
                }
            }catch(Exception ex){failure="Could not load these music results. Tap Refresh to retry.";}
            final JSONArray loaded=rows;final String error=failure,viewNotice=notice;
            handler.post(()->{
                if(isDestroyed()||ticket!=maBrowseGeneration||api!=musicApi||!key.equals(musicPageKey())||maQueueOpen)return;
                maBrowseBusy=false;maBrowseError=error;
                boolean changed=!maLibrary.toString().equals(loaded.toString())||maLibrary.length()==0||!error.isEmpty()||!maBrowseNotice.equals(viewNotice);
                if(error.isEmpty()){maLibrary=loaded;maBrowseNotice=viewNotice;maPageCache.put(key,new MusicPage(loaded,viewNotice));while(maPageCache.size()>12)maPageCache.remove(maPageCache.keySet().iterator().next());}
                if(showMusic&&changed)requestPassiveRender();
            });
            // Details enrich the already-published list, never block first paint.
            if(detailNeeded&&ticket==maBrowseGeneration&&api==musicApi){
                try(MusicApi.Session connection=api.open()){
                    JSONObject args=new JSONObject().put("item_id",collection.optString("item_id")).put("provider_instance_id_or_domain",collection.optString("provider")).put("allow_update_metadata",false);
                    Object value=connection.call("music/artists/get",args);
                    if(value instanceof JSONObject){
                        JSONObject detail=(JSONObject)value;
                        handler.post(()->{
                            if(isDestroyed()||api!=musicApi)return;
                            maArtistDetails.put(artistIdentity(collection),detail);while(maArtistDetails.size()>12)maArtistDetails.remove(maArtistDetails.keySet().iterator().next());
                            if(showMusic&&isArtistCollection()&&artistIdentity(collection).equals(artistIdentity(maCollection)))requestPassiveRender();
                        });
                    }
                }catch(Exception ignored){}
            }
        });
    }
    private void toggleLocalDevice() {
        if(localDeviceWanted){disableLocalDevice();changeMusicView();return;}
        if(musicApi==null||!active||!LocalDevice.supported())return;
        if(musicStore.rememberedLocalPlayback()){
            new AlertDialog.Builder(this).setTitle("This Device auto reconnect")
                .setMessage("Your phone is remembered for this Music Assistant connection. Reconnect now or disable automatic connection on future launches.")
                .setPositiveButton("Reconnect",(d,n)->requestLocalNotification())
                .setNeutralButton("Disable",(d,n)->{disableLocalDevice();changeMusicView();})
                .setNegativeButton("Cancel",null).show();
            return;
        }
        new AlertDialog.Builder(this).setTitle("Enable This Device")
            .setMessage("Remember this phone for this Music Assistant connection and reconnect whenever you open HAQt, including after closing it. A background playback notification will stay visible. Stop / disable turns off automatic reconnect. This does not start music automatically.")
            .setNegativeButton("Cancel",null).setPositiveButton("Enable",(dialog,n)->requestLocalNotification()).show();
    }
    private void requestLocalNotification(){
        if(!active||musicApi==null)return;
        if(Build.VERSION.SDK_INT>=33&&checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)!=android.content.pm.PackageManager.PERMISSION_GRANTED){
            pendingLocalEnable=true;
            requestPermissions(new String[]{android.Manifest.permission.POST_NOTIFICATIONS},LOCAL_NOTIFICATION_PERMISSION);
            return;
        }
        startLocalDevice();
    }
    @Override public void onRequestPermissionsResult(int requestCode,String[] permissions,int[] grantResults){
        super.onRequestPermissionsResult(requestCode,permissions,grantResults);
        if(assistantControls!=null&&assistantControls.permission(requestCode,grantResults))return;
        if(requestCode!=LOCAL_NOTIFICATION_PERMISSION)return;
        boolean wanted=pendingLocalEnable;pendingLocalEnable=false;
        if(wanted&&active&&musicApi!=null&&grantResults.length>0&&grantResults[0]==android.content.pm.PackageManager.PERMISSION_GRANTED)startLocalDevice();
        else if(wanted){localDeviceStatus="Notifications are required for visible background playback controls.";if(showMusic)requestPassiveRender();}
    }
    private void startLocalDevice(){
        if(!active||musicApi==null||!LocalDevice.supported())return;
        if(!LocalPlaybackService.notificationsAvailable(this)){
            new AlertDialog.Builder(this).setTitle("Playback notifications disabled")
                .setMessage("Allow HAQt playback notifications so the background player has a visible Stop / disable control.")
                .setNegativeButton("Cancel",null).setPositiveButton("Settings",(d,n)->{
                    try{startActivity(new android.content.Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(android.provider.Settings.EXTRA_APP_PACKAGE,getPackageName()));}catch(Exception ignored){}
                }).show();return;
        }
        boolean started=musicStore.rememberedLocalPlayback()?LocalPlaybackService.restore(this,musicApi):LocalPlaybackService.enable(this,musicApi);
        if(!started){
            localDeviceStatus="This Device could not start background playback";
            if(showMusic)requestPassiveRender();
        }
    }
    private void observeLocalPlayback(LocalPlaybackLifetime.Snapshot snapshot){
        if(!active||isDestroyed())return;
        boolean wasWanted=localDeviceWanted;String oldProtocol=localProtocolId;
        LocalDevice.AudioState oldAudio=localAudioState;localAudioState=snapshot.audio;
        localDeviceWanted=snapshot.enabled;
        if(!snapshot.enabled){
            if(wasWanted||!localDeviceId.isEmpty()){clearConfirmedLocalDevice(false);maGeneration++;maBusy=false;lastMaPlayersRead=-1;}
            localProtocolId="";registrationRetries=0;resumeLocalSelection=false;handler.removeCallbacks(localRegistrationRetry);
            localDeviceStatus=snapshot.status;
            if(showMusic&&wasWanted){requestPassiveRender();handler.postDelayed(()->{if(active&&showMusic)refreshMusic(false);},150);}
            return;
        }
        if(snapshot.selectedLocal&&localDeviceId.isEmpty()){resumeLocalSelection=true;requirePlayerChoice=true;}
        localProtocolId=snapshot.protocolId;
        if(!oldProtocol.equals(localProtocolId)){clearConfirmedLocalDevice(true);registrationRetries=6;}
        if(localProtocolId.isEmpty()||snapshot.status.startsWith("This Device could not start"))localDeviceStatus=snapshot.status;
        else if(localDeviceId.isEmpty())localDeviceStatus="This Device connected; waiting for MA registration";
        // Reattaching with the same verified protocol identity does not clear
        // confirmed selection or trigger a fresh registration.
        if(showMusic&&oldAudio!=localAudioState){requestPlaybackRender();refreshMusic(false);}
        if(showMusic&&(!wasWanted||!oldProtocol.equals(localProtocolId)||localDeviceId.isEmpty())){
            maGeneration++;maBusy=false;lastMaPlayersRead=-1;requestPassiveRender();refreshMusic(false);
        }
    }
    private void clearConfirmedLocalDevice(boolean resume){
        String previous=localDeviceId;localDeviceId="";
        if(!previous.isEmpty()){
            lastLocalCanonical=previous;maPlayers.remove(previous);
            if(previous.equals(maPlayer)){requirePlayerChoice=true;resumeLocalSelection=resume;maPlayer="";maActiveQueue=null;maQueue=new JSONArray();}
        }
    }
    private void disableLocalDevice(){
        pendingLocalEnable=false;
        LocalPlaybackService.stop(this);
        localDeviceWanted=false;resumeLocalSelection=false;clearConfirmedLocalDevice(false);
        localProtocolId="";registrationRetries=0;handler.removeCallbacks(localRegistrationRetry);localDeviceStatus="This Device disabled";
    }
    private void retryLocalRegistration(){
        handler.removeCallbacks(localRegistrationRetry);
        if(registrationRetries>0&&active&&showMusic&&localDeviceWanted&&!localProtocolId.isEmpty()){
            registrationRetries--;handler.postDelayed(localRegistrationRetry,1800);
        }
    }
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
                try(MusicApi.Session session=next.open()){musicStore.save(next.origin,raw);LocalPlaybackService.stop(getApplicationContext());}
                catch(Exception e){error=e instanceof java.io.IOException&&e.getMessage()!=null?e.getMessage():"Could not securely connect to Music Assistant.";}
                final String finding=error;
                handler.post(()->{
                    if(isDestroyed())return;
                    if(finding!=null){if(d.isShowing()){hint.setText(finding);save.setEnabled(true);}return;}
                    closeMusicControl();closeMusicReads();disableLocalDevice();lastLocalCanonical="";musicApi=next;if(active)LocalPlaybackService.observe(musicApi,localObserver);maPlayers.clear();maPlayer="";maQueue=new JSONArray();maLibrary=new JSONArray();maActiveQueue=null;
                    maHistory.clear();maSearching=false;maBigNowPlaying=false;maCollection=null;clearMusicArt();clearMusicPages();maStatus="Music Assistant connected";token.setText("");d.dismiss();changeMusicView();startMusicTicker();
                });
            });
        });
    }
    private void forgetMusic(){
        new AlertDialog.Builder(this).setTitle("Forget Music Assistant?")
            .setMessage("This only removes the saved connection from this phone. Revoke the token in Music Assistant if you want to disable it.")
            .setNegativeButton("Cancel",null).setPositiveButton("Forget",(d,n)->{
                closeMusicControl();closeMusicReads();disableLocalDevice();lastLocalCanonical="";musicStore.forget();musicApi=null;if(active)LocalPlaybackService.observe(null,localObserver);maPlayers.clear();maPlayer="";maLibrary=new JSONArray();maQueue=new JSONArray();maActiveQueue=null;
                maHistory.clear();maSearching=false;maBigNowPlaying=false;maCollection=null;clearMusicArt();clearMusicPages();maStatus="Music Assistant isn’t connected";changeMusicView();
            }).show();
    }
    private static final class MaResult {
        final LinkedHashMap<String,JSONObject> players=new LinkedHashMap<>();
        String player="",localCanonical="";boolean localReady=false;JSONObject queue;JSONArray rows=new JSONArray();boolean refreshedPlayers=false;NowPlayingTimeline timeline;
    }
    private void refreshMusic(boolean force){refreshMusic(force,false);}
    private void refreshMusic(boolean force,boolean browseOnly) {
        MusicApi api=musicApi;
        if(api==null||!showMusic||!musicForeground||!active)return;
        if(localAudioState!=LocalDevice.AudioState.PLAYING&&localAudioState!=LocalDevice.AudioState.BUFFERING)api.controlLane().warm();
        if(!maQueueOpen&&!maBigNowPlaying)refreshBrowse(force);
        if(maBusy)return;
        final int generation=maGeneration;final String oldPlayer=maPlayer,sdkId=localProtocolId,knownLocal=lastLocalCanonical,priorLocal=localDeviceId;
        final boolean queuePage=maQueueOpen,selectRequired=requirePlayerChoice||(!priorLocal.isEmpty()&&priorLocal.equals(oldPlayer)),restoreLocal=resumeLocalSelection;
        final Map<String,JSONObject> cachedPlayers=new LinkedHashMap<>(maPlayers);
        final JSONObject cachedQueue=maActiveQueue;
        final boolean readPlayers=(force&&!browseOnly)||(!sdkId.isEmpty()&&priorLocal.isEmpty())||restoreLocal||RefreshPolicy.refreshPlayers(browseOnly,queuePage,!cachedPlayers.isEmpty()&&cachedPlayers.containsKey(oldPlayer),cachedQueue!=null,android.os.SystemClock.elapsedRealtime(),lastMaPlayersRead);
        if(browseOnly&&!readPlayers&&!queuePage)return;
        maBusy=true;
        if(force&&!browseOnly)setMusicStatus("Loading Music Assistant…");
        if(maReadLane==null||maReadLane.api!=api){if(maReadLane!=null)maReadLane.close();maReadLane=new MusicReadLane(api);}
        final MusicReadLane reader=maReadLane;
        if(!reader.execute(()->{
            if(generation!=maGeneration||api!=musicApi)return;
            MaResult result=new MaResult();String error=null;
            try {
                MusicApi.Session connection=reader.connection();
                if(!readPlayers){
                    result.players.putAll(cachedPlayers);result.player=oldPlayer;result.queue=cachedQueue;result.localCanonical=priorLocal;result.localReady=!priorLocal.isEmpty()&&cachedPlayers.containsKey(priorLocal)&&cachedPlayers.get(priorLocal).optBoolean("available",false);
                    Object selected=connection.call("players/get",maArgs("player_id",oldPlayer));
                    if(!(selected instanceof JSONObject)||!oldPlayer.equals(maId((JSONObject)selected,"player_id"))||!((JSONObject)selected).optBoolean("available",false))throw new java.io.IOException("Refresh playback player availability");
                    result.players.put(oldPlayer,(JSONObject)selected);
                }
                else {
                result.refreshedPlayers=true;
                Object list=connection.call("players/all",new JSONObject());
                if(!(list instanceof JSONArray))throw new java.io.IOException("The player catalog is unavailable.");
                JSONArray p=(JSONArray)list;
                LocalPlayerResolver.Resolution resolved=LocalPlayerResolver.resolve(p,sdkId);
                result.localCanonical=resolved.canonicalId;result.localReady=resolved.ready;
                String verifiedLocal=result.localReady?result.localCanonical:"";
                for(int i=0;i<Math.min(p.length(),500);i++){
                    JSONObject v=p.optJSONObject(i);String id=maId(v,"player_id");
                    if(v==null)continue;
                    boolean mappedLocal=LocalPlayerResolver.matches(v,sdkId);
                    boolean previousLocal=id.equals(knownLocal)&&!id.isEmpty();
                    if((mappedLocal||previousLocal)&&!id.equals(verifiedLocal))continue;
                    if(LocalDeviceGate.listable(id,verifiedLocal,v.optBoolean("enabled",true),v.optBoolean("available",false),v.optBoolean("hide_in_ui",false),v.optBoolean("private",false)))result.players.put(id,v);
                }
                result.player=restoreLocal?(result.localReady&&result.players.containsKey(verifiedLocal)?verifiedLocal:""):(result.players.containsKey(oldPlayer)?oldPlayer:"");
                if(!selectRequired&&result.player.isEmpty()) for(Map.Entry<String,JSONObject> row:result.players.entrySet())if(row.getValue().optBoolean("available",false)){result.player=row.getKey();break;}
                if(!selectRequired&&result.player.isEmpty()&&!result.players.isEmpty())result.player=result.players.keySet().iterator().next();
                }
                if(!result.player.isEmpty()){
                    try{
                        Object q=connection.call("player_queues/get_active_queue",maArgs("player_id",result.player));
                        result.queue=q instanceof JSONObject?(JSONObject)q:null;
                    }catch(MusicCommandLane.Rejected unsupported){
                        Object q=connection.call("player_queues/all",new JSONObject());result.queue=null;
                        if(q instanceof JSONArray){JSONArray queues=(JSONArray)q;JSONObject selected=result.players.get(result.player);
                            for(String wanted:Arrays.asList(maId(selected,"active_source"),maId(selected,"synced_to"),result.player)){
                                if(wanted.isEmpty())continue;
                                for(int i=0;i<Math.min(queues.length(),150);i++)if(wanted.equals(maId(queues.optJSONObject(i),"queue_id"))){result.queue=queues.optJSONObject(i);break;}
                                if(result.queue!=null)break;
                            }
                        }
                    }
                    if(result.queue!=null){double serverNow=reader.serverNow(connection);result.timeline=NowPlayingTimeline.capture(result.player,result.players.get(result.player),result.queue,serverNow,android.os.SystemClock.elapsedRealtime());}
                }
                if(queuePage){
                    String id=maId(result.queue,"queue_id");
                    if(!id.isEmpty()){
                        JSONObject args=maArgs("queue_id",id).put("limit",MA_PAGE).put("offset",0);
                        Object q=connection.call("player_queues/items",args);if(q instanceof JSONArray)result.rows=(JSONArray)q;
                    }
                }
            }catch(Exception ex){reader.drop();error=ex instanceof java.io.IOException&&ex.getMessage()!=null?ex.getMessage():"Could not load Music Assistant.";}
            final String err=error;
            handler.post(()->{
                if(isDestroyed()||generation!=maGeneration||api!=musicApi||reader!=maReadLane||!musicForeground||!showMusic)return;
                maBusy=false;
                boolean changed;
                if(err!=null){
                    changed=readPlayers&&(!maPlayers.isEmpty()||!maStatus.equals(err));setMusicStatus(err);lastMaPlayersRead=-1;maTimeline=null;updateMobileProgress();
                    if(readPlayers){maPlayers.clear();maActiveQueue=null;lastMaPlayersRead=-1;if(!localProtocolId.isEmpty()){clearConfirmedLocalDevice(true);localDeviceStatus="This Device: cannot verify MA availability";retryLocalRegistration();}}
                }else{
                    String oldLocalStatus=localDeviceStatus;
                    if(result.refreshedPlayers){
                        if(!result.localCanonical.isEmpty())lastLocalCanonical=result.localCanonical;
                        if(result.localReady){
                            localDeviceId=result.localCanonical;localDeviceStatus="This Device ready";registrationRetries=0;handler.removeCallbacks(localRegistrationRetry);
                            if(result.player.equals(localDeviceId)){requirePlayerChoice=false;resumeLocalSelection=false;LocalPlaybackService.setSelected(musicApi,true);}
                        }else if(!sdkId.isEmpty()){
                            clearConfirmedLocalDevice(true);
                            localDeviceStatus=result.localCanonical.isEmpty()?"This Device waiting for registration":"This Device registered but unavailable";
                            retryLocalRegistration();
                        }
                    }
                    changed=!Objects.equals(oldLocalStatus,localDeviceStatus)||(force&&!browseOnly)||!musicUiFingerprint(maPlayers,maPlayer,maActiveQueue).equals(musicUiFingerprint(result.players,result.player,result.queue))||
                         (queuePage&&!maQueue.toString().equals(result.rows.toString()));
                    maPlayers.clear();maPlayers.putAll(result.players);maPlayer=result.player;maActiveQueue=result.queue;maTimeline=result.timeline;
                    if(maTimeline==null||!maTimeline.key.equals(maRenderedTimelineKey)){maSeekDraftKey="";maSeekDraftPosition=-1;maSeekTracking=false;}
                    if(!localDeviceId.isEmpty()&&maPlayer.equals(localDeviceId)){
                        LocalPlaybackService.updateMetadata(musicApi,maPlayers.get(maPlayer),maActiveQueue,maTimeline);
                    }
                    if(result.refreshedPlayers)lastMaPlayersRead=android.os.SystemClock.elapsedRealtime();
                    if(queuePage)maQueue=result.rows;
                    setMusicStatus("Connected • "+maPlayers.size()+" Music Assistant players");
                    updateMobileProgress();
                }
                if(showMusic&&changed){
                    if(queuePage&&!maBigNowPlaying)requestPassiveRender();
                    else requestPlaybackRender();
                }
            });
        }))maBusy=false;
    }
    private static String musicUiFingerprint(Map<String,JSONObject> players,String player,JSONObject queue){
        StringBuilder b=new StringBuilder(player);
        for(Map.Entry<String,JSONObject> row:players.entrySet()){JSONObject v=row.getValue();b.append('|').append(row.getKey()).append(':').append(v.optBoolean("available")).append(':').append(v.optString("name"));}
        JSONObject v=players.get(player);
        if(v!=null){for(String k:new String[]{"playback_state","volume_level","volume_muted","supported_features"})b.append('|').append(v.opt(k));appendMediaKey(b,v.optJSONObject("current_media"));}
        if(queue!=null){for(String k:new String[]{"queue_id","current_index","state","active","shuffle_enabled","repeat_mode","crossfade_enabled","crossfade_available","autoplay_enabled","is_dynamic"})b.append('|').append(queue.opt(k));JSONObject current=queue.optJSONObject("current_item");if(current!=null){appendMediaKey(b,current);appendMediaKey(b,current.optJSONObject("media_item"));}}
        return b.toString();
    }
    private static void appendMediaKey(StringBuilder b,JSONObject item){
        if(item==null)return;
        for(String k:new String[]{"uri","queue_item_id","item_id","name","title","artist","duration","image_url"})b.append('|').append(item.optString(k));
        b.append('|').append(artworkProxy(item));
    }
    private void updateMobileProgress(){
        if(maProgressBar==null||maProgressText==null)return;
        NowPlayingTimeline timeline=maTimeline;long now=android.os.SystemClock.elapsedRealtime();
        if(timeline==null||!timeline.key.equals(maRenderedTimelineKey)||timeline.staleAt(now)){
            if(!maSeekTracking)maProgressText.setText("Refreshing position…");
            if(maProgressBar instanceof SeekBar)maProgressBar.setEnabled(false);
            return;
        }
        if(maProgressBar instanceof SeekBar)maProgressBar.setEnabled(true);
        if(maSeekTracking)return;
        if(maProgressBar instanceof SeekBar&&maSeekDraftPosition>=0&&timeline.key.equals(maSeekDraftKey)){
            maProgressText.setText(musicTime(maSeekDraftPosition)+"  /  "+musicTime(timeline.duration));return;
        }
        int length=timeline.duration,seconds=timeline.secondsAt(now);
        if(maProgressBar.getMax()!=length)maProgressBar.setMax(length);
        if(maProgressBar.getProgress()!=seconds)maProgressBar.setProgress(seconds);
        String label=musicTime(seconds)+"  /  "+musicTime(length);
        if(!label.contentEquals(maProgressText.getText()))maProgressText.setText(label);
    }
    private boolean musicTargetStillSelected(String command,JSONObject args){
        JSONObject selected=maPlayers.get(maPlayer);
        if(MusicItemActions.playerIndependent(command,args))return true;
        String actionTarget=MusicItemActions.mutationTarget(command,args);
        if(!actionTarget.isEmpty())return actionTarget.equals(maPlayer)&&selected!=null&&selected.optBoolean("available",false);
        return MusicTargetPolicy.matches(command,args.optString("player_id"),args.optString("queue_id"),maPlayer,
            maActiveQueue==null?"":maActiveQueue.optString("queue_id"),selected!=null&&selected.optBoolean("available",false));
    }
    private void closeMusicControl(){
        maCommandEpoch++;maCommandBusy=false;maReadbackAttempts=0;
        handler.removeCallbacks(maCommandReadback);
        MusicApi old=musicApi;if(old!=null)old.closeControl();
    }
    private void requestMusicReadback(){
        // One authoritative, coalesced refresh after the latest command. If a
        // catalog read already owns the old serial worker, wait briefly without
        // blocking the control lane. The normal poll remains a fallback.
        handler.removeCallbacks(maCommandReadback);
        maReadbackAttempts=12;handler.postDelayed(maCommandReadback,150);
    }
    private void actMusic(String command,JSONObject args) {
        MusicApi api=musicApi;if(api==null||maCommandBusy)return;
        if(!musicTargetStillSelected(command,args)){setMusicStatus("Playback player changed or is unavailable. Choose it again.");return;}
        final int epoch=maCommandEpoch;
        final String immutableArgs=args.toString(); // never retarget after the click
        maCommandBusy=true;setMusicStatusRaw("Sending Music Assistant command…");
        boolean queued=api.controlLane().execute(command,immutableArgs,result->handler.post(()->{
            if(isDestroyed()||api!=musicApi||epoch!=maCommandEpoch)return;
            maCommandBusy=false;
            switch(result.status){
                case ACCEPTED:
                    setMusicStatusRaw("Music Assistant accepted command ("+result.elapsedMs+" ms)");
                    if(MusicItemActions.playerIndependent(command,args)||command.equals("ai_radio/stations/save")){
                        clearMusicPages();refreshBrowse(true);
                    }
                    if(command.equals("music_quiz/create"))itemActionMessage("Quiz created on the Music Assistant server. The game has not been started.");
                    if(command.equals("ai_radio/stations/save"))itemActionMessage("AI Radio station saved. The station has not started playing.");
                    requestMusicReadback();break;
                case REJECTED:
                    setMusicStatusRaw("Music Assistant rejected the command.");break;
                case NOT_SENT:
                    setMusicStatusRaw("Could not connect; command was not sent.");break;
                case UNKNOWN:
                    // Never retry a toggle after an uncertain send. Refresh actual
                    // server playback state rather than briefly faking a new state.
                    setMusicStatusRaw("Command outcome unconfirmed. Refreshing server state…");
                    if(MusicItemActions.playerIndependent(command,args)||command.equals("ai_radio/stations/save")){clearMusicPages();refreshBrowse(true);}
                    requestMusicReadback();break;
            }
        }));
        if(!queued){maCommandBusy=false;setMusicStatusRaw("Control connection closed; command was not sent.");}
    }
}
