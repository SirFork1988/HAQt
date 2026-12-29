package org.haqt.android;

import android.app.Activity;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import android.net.wifi.WifiManager;
import android.media.AudioAttributes;
import android.media.AudioDeviceInfo;
import android.media.AudioManager;
import android.media.MediaMetadata;
import android.media.session.MediaSession;
import android.media.session.PlaybackState;
import org.json.JSONArray;
import org.json.JSONObject;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

/** Explicitly enabled foreground mediaPlayback service. Credentials and the SDK
 * instance are held only in this process; intents and notifications contain none.
 * A recreated activity observes the current session, never starts another one. */
public final class LocalPlaybackService extends Service {
    private static final String ACTION_START="org.haqt.android.LOCAL_PLAYBACK_START";
    private static final String ACTION_STOP="org.haqt.android.LOCAL_PLAYBACK_STOP";
    private static final String CHANNEL="haqt_local_playback";
    private static final int NOTIFICATION=42017;
    private static final Handler MAIN=new Handler(Looper.getMainLooper());
    private static LocalPlaybackService running;
    private MediaSession mediaSession;
    private PowerManager.WakeLock streamWakeLock;
    private WifiManager.WifiLock streamWifiLock;
    private LocalDevice.AudioState streamPhase=LocalDevice.AudioState.IDLE;
    private final Runnable bufferDeadline=()->{
        if(streamPhase==LocalDevice.AudioState.BUFFERING)releaseStreamPower();
    };
    // Keep only the network/audio pipeline awake, not the display or UI.
    // One owner, no reference-count accumulation; a stalled buffer has a finite budget.
    @SuppressWarnings("deprecation")
    private void syncStreamPower(LocalPlaybackLifetime.Snapshot snap){
        LocalDevice.AudioState phase=snap.enabled?snap.audio:LocalDevice.AudioState.IDLE;
        if(phase==streamPhase)return;
        streamPhase=phase;
        MAIN.removeCallbacks(bufferDeadline);
        if(phase!=LocalDevice.AudioState.PLAYING&&phase!=LocalDevice.AudioState.BUFFERING){
            releaseStreamPower();return;
        }
        try{
            if(streamWakeLock==null){
                PowerManager power=getSystemService(PowerManager.class);
                if(power!=null){
                    streamWakeLock=power.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK,"HAQt:SendspinStream");
                    streamWakeLock.setReferenceCounted(false);
                    streamWakeLock.acquire();
                }
            }
        }catch(RuntimeException e){android.util.Log.w("HAQtLocalDevice","Streaming CPU lock unavailable");}
        try{
            if(streamWifiLock==null){
                WifiManager wifi=getApplicationContext().getSystemService(WifiManager.class);
                if(wifi!=null){
                    streamWifiLock=wifi.createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF,"HAQt:SendspinStream");
                    streamWifiLock.setReferenceCounted(false);
                    streamWifiLock.acquire();
                }
            }
        }catch(RuntimeException e){android.util.Log.w("HAQtLocalDevice","Streaming Wi-Fi lock unavailable");}
        if(phase==LocalDevice.AudioState.BUFFERING)MAIN.postDelayed(bufferDeadline,60000);
        android.util.Log.i("HAQtLocalDevice","Stream power phase: "+phase.name());
    }
    private void releaseStreamPower(){
        MAIN.removeCallbacks(bufferDeadline);
        if(streamWakeLock!=null){
            try{if(streamWakeLock.isHeld())streamWakeLock.release();}
            catch(RuntimeException e){android.util.Log.w("HAQtLocalDevice","Streaming CPU lock release failed");}
            finally{streamWakeLock=null;}
        }
        if(streamWifiLock!=null){
            try{if(streamWifiLock.isHeld())streamWifiLock.release();}
            catch(RuntimeException e){android.util.Log.w("HAQtLocalDevice","Streaming Wi-Fi lock release failed");}
            finally{streamWifiLock=null;}
        }
    }
    private final ExecutorService mediaCommands=Executors.newSingleThreadExecutor();
    private final AtomicBoolean mediaBusy=new AtomicBoolean(false);
    // One media-session writer, even if the Activity is minimized. Foreground
    // reads can supply fresh samples; a bounded read-only lane fills the gaps.
    private LocalPlaybackLifetime.Target dashboardTarget;
    private DashboardReader dashboardReader;
    private DashboardSample dashboard;
    private long lastDashboardRead=-1;
    private boolean dashboardBusy;
    private String lastMetadataKey="",lastNotificationKey="";
    private long lastPublishedAt=-1;
    private final Runnable dashboardTick=this::pollDashboard;
    private int lastSessionState=-1;
    private boolean lastSessionActive;
    private static final AudioAttributes MEDIA=new AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build();

    // This is connected output capability, not a claim about the actual routed AudioTrack.
    static String outputHint(Context context){
        try {
            AudioManager audio=context.getSystemService(AudioManager.class);
            if(audio==null)return "Android media output";
            for(AudioDeviceInfo d:audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS)){
                int type=d.getType();
                if(type==AudioDeviceInfo.TYPE_BLUETOOTH_A2DP||type==AudioDeviceInfo.TYPE_BLE_HEADSET||type==AudioDeviceInfo.TYPE_BLE_SPEAKER||type==AudioDeviceInfo.TYPE_BLE_BROADCAST)
                    return "Bluetooth media output available";
            }
        }catch(Exception | LinkageError ignored){}
        return "Android media output";
    }
    static void updateMetadata(MusicApi api,JSONObject player,JSONObject queue,NowPlayingTimeline timeline){
        LocalPlaybackService service=running;
        LocalPlaybackLifetime.Target t=LIFETIME.transportTarget();
        if(service==null||t==null||!LIFETIME.authorized(api)||!LIFETIME.current(t)||player==null)return;
        LocalPlayerResolver.Resolution r=LocalPlayerResolver.resolve(new JSONArray().put(player),t.protocolId);
        if(!r.ready||!r.canonicalId.equals(player.optString("player_id")))return;
        service.acceptDashboard(t,DashboardSample.from(player,queue,timeline,SystemClock.elapsedRealtime()));
    }
    static DashboardSample dashboardSample(JSONObject player,JSONObject queue,double serverNow,long at){
        return DashboardSample.from(player,queue,NowPlayingTimeline.capture(player.optString("player_id"),player,queue,serverNow,at),at);
    }
    static final class DashboardSample {
        final String title,artist,album,slot,key;
        final long duration,at;
        final NowPlayingTimeline timeline;
        private DashboardSample(String title,String artist,String album,String slot,long duration,NowPlayingTimeline timeline,long at){
            this.title=title;this.artist=artist;this.album=album;this.slot=slot;this.duration=duration;this.timeline=timeline;this.at=timeline==null?at:timeline.sampledAt;
            key=new JSONArray().put(title).put(artist).put(album).put(slot).put(duration).toString();
        }
        private static String clean(String s){if(s==null||"null".equals(s))return "";return s.substring(0,Math.min(240,s.length())).replaceAll("[\\p{Cntrl}]"," ").trim();}
        private static String field(JSONObject o,String name){return o==null||o.isNull(name)?"":clean(o.optString(name,""));}
        private static String first(String... values){for(String v:values)if(!v.isEmpty())return v;return "";}
        private static String artists(JSONObject media){
            JSONArray names=media==null?null:media.optJSONArray("artists");
            java.util.ArrayList<String> result=new java.util.ArrayList<>();
            if(names!=null)for(int i=0;i<Math.min(12,names.length());i++){
                String name=field(names.optJSONObject(i),"name");if(!name.isEmpty())result.add(name);
            }
            return clean(result.isEmpty()?field(media,"artist"):String.join(", ",result));
        }
        static DashboardSample from(JSONObject player,JSONObject queue,NowPlayingTimeline timeline,long at){
            JSONObject item=queue==null?null:queue.optJSONObject("current_item");
            JSONObject media=item==null?null:item.optJSONObject("media_item");
            JSONObject reported=player==null?null:player.optJSONObject("current_media");
            String slot=field(item,"queue_item_id"), reportedSlot=field(reported,"queue_item_id");
            // Do not combine a previous song's player metadata with a new queue slot.
            if(item!=null&&!reportedSlot.isEmpty()&&!slot.equals(reportedSlot))reported=null;
            String title=first(field(reported,"title"),field(media,"name"),field(item,"name"));
            String artist=first(field(reported,"artist"),artists(media),artists(item));
            String album=first(field(reported,"album"),field(media==null?null:media.optJSONObject("album"),"name"));
            double seconds=item==null?0:item.optDouble("duration",0);
            if(!(seconds>0)&&media!=null)seconds=media.optDouble("duration",0);
            if(!(seconds>0)&&reported!=null)seconds=reported.optDouble("duration",0);
            long duration=Double.isFinite(seconds)&&seconds>0&&seconds<=Integer.MAX_VALUE?Math.round(seconds*1000):0;
            return new DashboardSample(title,artist,album,first(slot,reportedSlot),duration,timeline,at);
        }
        MediaMetadata metadata(){
            MediaMetadata.Builder b=new MediaMetadata.Builder();
            if(!title.isEmpty())b.putString(MediaMetadata.METADATA_KEY_TITLE,title);
            if(!artist.isEmpty())b.putString(MediaMetadata.METADATA_KEY_ARTIST,artist);
            if(!album.isEmpty())b.putString(MediaMetadata.METADATA_KEY_ALBUM,album);
            if(!slot.isEmpty())b.putString(MediaMetadata.METADATA_KEY_MEDIA_ID,slot);
            if(duration>0)b.putLong(MediaMetadata.METADATA_KEY_DURATION,duration);
            return b.build();
        }
        PlaybackState state(LocalDevice.AudioState phase,long now,long actions){
            int state=playbackState(phase);
            long position=PlaybackState.PLAYBACK_POSITION_UNKNOWN;
            float speed=0;
            if(timeline!=null&&!timeline.staleAt(now)){
                position=Math.max(0,Math.min(duration,Math.round((timeline.elapsed+
                    (timeline.advancing?Math.max(0,now-timeline.sampledAt)/1000.0*timeline.speed:0))*1000)));
                if(state==PlaybackState.STATE_PLAYING&&timeline.advancing&&position<duration)speed=(float)timeline.speed;
            }
            PlaybackState.Builder b=new PlaybackState.Builder().setActions(actions).setState(state,position,speed,now);
            if(state==PlaybackState.STATE_ERROR)b.setErrorMessage("Local audio interruption; use Play to retry.");
            return b.build();
        }
    }
    private static final class DashboardReader implements AutoCloseable {
        final MusicReadLane lane;
        String canonical="";
        long checked=-1;
        DashboardReader(MusicApi api){lane=new MusicReadLane(api);}
        DashboardSample read(LocalPlaybackLifetime.Target target)throws Exception{
            MusicApi.Session c=lane.connection();
            long now=SystemClock.elapsedRealtime();
            JSONObject player=null;
            if(!canonical.isEmpty()&&checked>=0&&now-checked<30000){
                Object result=c.call("players/get",new JSONObject().put("player_id",canonical));
                if(result instanceof JSONObject){
                    JSONObject p=(JSONObject)result;
                    LocalPlayerResolver.Resolution r=LocalPlayerResolver.resolve(new JSONArray().put(p),target.protocolId);
                    if(r.ready&&canonical.equals(r.canonicalId))player=p;
                }
            }
            if(player==null){
                Object result=c.call("players/all",new JSONObject());
                if(!(result instanceof JSONArray))throw new java.io.IOException("Player unavailable");
                JSONArray list=(JSONArray)result;
                LocalPlayerResolver.Resolution r=LocalPlayerResolver.resolve(list,target.protocolId);
                if(!r.ready)throw new java.io.IOException("Local identity unavailable");
                canonical=r.canonicalId;checked=now;
                for(int i=0;i<Math.min(list.length(),500);i++){
                    JSONObject p=list.optJSONObject(i);
                    if(p!=null&&canonical.equals(p.optString("player_id"))){player=p;break;}
                }
            }
            if(player==null)throw new java.io.IOException("Local identity unavailable");
            JSONObject queue=null;
            try{
                Object result=c.call("player_queues/get_active_queue",new JSONObject().put("player_id",canonical));
                if(result instanceof JSONObject)queue=(JSONObject)result;
            }catch(MusicCommandLane.Rejected unsupported){
                Object result=c.call("player_queues/all",new JSONObject());
                if(result instanceof JSONArray){
                    JSONArray all=(JSONArray)result;
                    for(String wanted:java.util.Arrays.asList(player.optString("active_source",""),player.optString("synced_to",""),canonical)){
                        if(wanted.isEmpty())continue;
                        for(int i=0;i<Math.min(150,all.length());i++){
                            JSONObject q=all.optJSONObject(i);
                            if(q!=null&&wanted.equals(q.optString("queue_id"))){queue=q;break;}
                        }
                        if(queue!=null)break;
                    }
                }
            }
            double serverNow=lane.serverNow(c);
            return dashboardSample(player,queue,serverNow,SystemClock.elapsedRealtime());
        }
        @Override public void close(){lane.close();}
    }
    private void closeDashboard(){
        MAIN.removeCallbacks(dashboardTick);
        if(dashboardReader!=null)dashboardReader.close();
        dashboardReader=null;dashboardTarget=null;dashboardBusy=false;dashboard=null;lastDashboardRead=-1;lastPublishedAt=-1;
    }
    private void ensureDashboard(){
        LocalPlaybackLifetime.Target t=LIFETIME.transportTarget();
        if(dashboardTarget!=null&&!LIFETIME.current(dashboardTarget))closeDashboard();
        if(t==null||dashboardTarget!=null)return;
        dashboardTarget=t;dashboardReader=new DashboardReader(t.api);
        MAIN.removeCallbacks(dashboardTick);MAIN.post(dashboardTick);
    }
    private void acceptDashboard(LocalPlaybackLifetime.Target target,DashboardSample value){
        if(!LIFETIME.current(target))return;
        ensureDashboard();
        if(dashboardTarget==null||!LIFETIME.current(dashboardTarget))return;
        if(dashboard!=null&&value.at<dashboard.at)return;
        dashboard=value;lastDashboardRead=SystemClock.elapsedRealtime();syncMediaSession();
    }
    private void pollDashboard(){
        ensureDashboard();
        if(dashboardTarget==null||dashboardReader==null)return;
        long now=SystemClock.elapsedRealtime();
        // Foreground activity supplies two-second samples. Avoid a duplicate API
        // request until those stop; while minimized keep publishing for AVRCP.
        boolean playing=LIFETIME.sessionSnapshot().audio==LocalDevice.AudioState.PLAYING||
            LIFETIME.sessionSnapshot().audio==LocalDevice.AudioState.BUFFERING;
        long interval=playing?2800:5000;
        if(dashboard!=null&&dashboard.timeline!=null&&dashboard.timeline.staleAt(now))syncMediaSession();
        if(!dashboardBusy&&(lastDashboardRead<0||now-lastDashboardRead>=interval)){
            final DashboardReader reader=dashboardReader;final LocalPlaybackLifetime.Target target=dashboardTarget;
            dashboardBusy=true;
            if(!reader.lane.execute(()->{
                DashboardSample sample=null;
                try{if(LIFETIME.current(target))sample=reader.read(target);}catch(Exception e){reader.lane.drop();}
                final DashboardSample result=sample;
                MAIN.post(()->{
                    if(reader!=dashboardReader||!LIFETIME.current(target))return;
                    dashboardBusy=false;
                    if(result!=null)acceptDashboard(target,result);else{lastDashboardRead=SystemClock.elapsedRealtime();syncMediaSession();}
                });
            }))dashboardBusy=false;
        }
        MAIN.removeCallbacks(dashboardTick);MAIN.postDelayed(dashboardTick,1000);
    }
    private void syncMediaMetadata(){
        if(mediaSession==null)return;
        String key=dashboard==null?"":dashboard.key;
        if(key.equals(lastMetadataKey))return;
        mediaSession.setMetadata(dashboard==null?new MediaMetadata.Builder().build():dashboard.metadata());
        lastMetadataKey=key;
    }
    private void initMediaSession(){
        mediaSession=new MediaSession(this,"HAQtLocalPlayback");
        mediaSession.setPlaybackToLocal(MEDIA);
        mediaSession.setCallback(new MediaSession.Callback(){
            @Override public void onPlay(){transport("play");}
            @Override public void onPause(){transport("pause");}
            @Override public void onStop(){transport("stop");}
            @Override public void onSkipToNext(){transport("next");}
            @Override public void onSkipToPrevious(){transport("previous");}
        },MAIN);
        PendingIntent open=PendingIntent.getActivity(this,1,new Intent(this,MainActivity.class)
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP|Intent.FLAG_ACTIVITY_CLEAR_TOP),PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE);
        mediaSession.setSessionActivity(open);
        syncMediaMetadata();syncMediaSession();
    }
    static int playbackState(LocalDevice.AudioState state){
        switch(state){
            case PLAYING:return PlaybackState.STATE_PLAYING;
            case BUFFERING:return PlaybackState.STATE_BUFFERING;
            case FAILED:return PlaybackState.STATE_ERROR;
            default:return PlaybackState.STATE_PAUSED;
        }
    }
    private void syncMediaSession(){
        if(mediaSession==null)return;
        ensureDashboard();
        LocalPlaybackLifetime.Snapshot snap=LIFETIME.sessionSnapshot();
        boolean active=LIFETIME.transportTarget()!=null;
        int state=active?playbackState(snap.audio):PlaybackState.STATE_NONE;
        long now=SystemClock.elapsedRealtime();
        boolean fresh=dashboard!=null&&(dashboard.timeline==null||!dashboard.timeline.staleAt(now));
        long sampleAt=fresh?dashboard.at:-1;
        String previousMetadataKey=lastMetadataKey;
        syncMediaMetadata();
        if(state!=lastSessionState||active!=lastSessionActive||sampleAt!=lastPublishedAt||!previousMetadataKey.equals(lastMetadataKey)){
            long actions=active?PlaybackState.ACTION_PLAY|PlaybackState.ACTION_PAUSE|PlaybackState.ACTION_PLAY_PAUSE|
                PlaybackState.ACTION_STOP|PlaybackState.ACTION_SKIP_TO_NEXT|PlaybackState.ACTION_SKIP_TO_PREVIOUS:0;
            PlaybackState value;
            if(active&&dashboard!=null)value=dashboard.state(snap.audio,now,actions);
            else value=new PlaybackState.Builder().setActions(actions).setState(state,PlaybackState.PLAYBACK_POSITION_UNKNOWN,0f,now).build();
            mediaSession.setPlaybackState(value);
            // Avoid repeatedly toggling the active session when only time changes.
            if(active!=lastSessionActive)mediaSession.setActive(active);
            lastSessionState=state;lastSessionActive=active;lastPublishedAt=sampleAt;
        }
        syncMediaNotification();
    }
    // Android SystemUI reloads media-card metadata when the media notification
    // is posted/updated. Keep the existing foreground ID and session token;
    // repost after both metadata and playback state have been written. Do not
    // churn the notification for progress samples or periodically re-activate.
    private String notificationKey(){
        return new JSONArray().put(lastSessionActive).put(lastSessionState).put(lastMetadataKey).toString();
    }
    private void syncMediaNotification(){
        if(running!=this||mediaSession==null)return;
        String key=notificationKey();
        if(key.equals(lastNotificationKey))return;
        try{
            NotificationManager manager=getSystemService(NotificationManager.class);
            if(manager==null)return;
            manager.notify(NOTIFICATION,notification());
            lastNotificationKey=key;
            android.util.Log.d("HAQtLocalDevice","Media notification refreshed");
        }catch(RuntimeException e){android.util.Log.w("HAQtLocalDevice","Media notification refresh not confirmed");}
    }
    // Android transport callbacks are explicit media-control inputs. Re-resolve the exact SDK
    // identity before every command; no default player, remote target, speculative retry or startup play.
    private void transport(String action){
        if(!java.util.Arrays.asList("play","pause","stop","next","previous").contains(action))return;
        LocalPlaybackLifetime.Target t=LIFETIME.transportTarget();
        if(t==null||!LIFETIME.current(t)||!mediaBusy.compareAndSet(false,true))return;
        try{mediaCommands.execute(()->{
            try(MusicApi.Session c=t.api.open()){
                Object list=c.call("players/all",new JSONObject());
                if(!(list instanceof JSONArray)||!LIFETIME.current(t))return;
                LocalPlayerResolver.Resolution r=LocalPlayerResolver.resolve((JSONArray)list,t.protocolId);
                if(!r.ready||r.canonicalId.isEmpty()||!LIFETIME.current(t))return;
                c.call("players/cmd/"+action,new JSONObject().put("player_id",r.canonicalId));
            }catch(Exception e){android.util.Log.w("HAQtLocalDevice","Media transport not confirmed");}
            finally{mediaBusy.set(false);}
        });}catch(java.util.concurrent.RejectedExecutionException e){mediaBusy.set(false);}
    }
    private void releaseMediaSession(){
        closeDashboard();lastMetadataKey="";lastNotificationKey="";
        if(mediaSession!=null){mediaSession.setActive(false);mediaSession.release();mediaSession=null;}
        lastSessionState=-1;lastSessionActive=false;
    }
    private static final LocalPlaybackLifetime LIFETIME=new LocalPlaybackLifetime(MAIN::post,LocalPlaybackService::changed);

    static boolean notificationsAvailable(Context context) {
        NotificationManager manager=context.getSystemService(NotificationManager.class);
        if(manager==null||!manager.areNotificationsEnabled())return false;
        NotificationChannel channel=manager.getNotificationChannel(CHANNEL);
        return channel==null||channel.getImportance()!=NotificationManager.IMPORTANCE_NONE;
    }
    static void observe(MusicApi api,LocalPlaybackLifetime.Observer observer){LIFETIME.attach(api,observer);}
    static void detach(LocalPlaybackLifetime.Observer observer){LIFETIME.detach(observer);}
    static void setSelected(MusicApi api,boolean selected){LIFETIME.setSelected(api,selected);}
    static void selectFromUi(Context context,MusicApi api,boolean selected){
        LIFETIME.setSelected(api,selected);
        new SecureStore(context,"ma").rememberLocalSelection(selected);
    }
    private static boolean canStart(Activity activity,MusicApi api){
        return api!=null&&!activity.isFinishing()&&!activity.isDestroyed()&&notificationsAvailable(activity)&&LocalDevice.supported()&&
            (Build.VERSION.SDK_INT<33||activity.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)==android.content.pm.PackageManager.PERMISSION_GRANTED);
    }
    static boolean enable(Activity activity,MusicApi api) {
        // The explicit Enable button opts in once for this saved connection.
        if(!canStart(activity,api))return false;
        if(!new SecureStore(activity,"ma").rememberLocalPlayback(true))return false;
        return startRequested(activity,api,true);
    }
    static boolean restore(Activity activity,MusicApi api){
        // Called only by a resumed, visible Activity or an explicit reconnect.
        // Never started by a receiver, boot, a recreated service, or a timer.
        SecureStore store=new SecureStore(activity,"ma");
        if(!store.rememberedLocalPlayback()||!canStart(activity,api))return false;
        return startRequested(activity,api,store.rememberedLocalSelection());
    }
    private static boolean startRequested(Activity activity,MusicApi api,boolean preferLocal){
        if(LIFETIME.authorized(api))return true; // same SDK session, no duplicate start
        if(!LIFETIME.request(api,preferLocal))return false;
        try {
            // Explicit component plus action only; never carry a token in an Intent.
            activity.startForegroundService(new Intent(activity,LocalPlaybackService.class).setAction(ACTION_START));
            return true;
        }catch(Exception | LinkageError error){
            LIFETIME.stop(LocalDeviceDiagnostics.failure("foreground-service",error));return false;
        }
    }
    static void stop(Context context) {
        if(Looper.myLooper()!=Looper.getMainLooper()){
            Context app=context.getApplicationContext();MAIN.post(()->stop(app));return;
        }
        new SecureStore(context,"ma").clearLocalPlayback();
        LIFETIME.stop("This Device disabled");
        context.stopService(new Intent(context,LocalPlaybackService.class));
    }
    private static void changed() {
        if(running!=null){if(!LIFETIME.requested())running.stopForegroundSession();else {running.syncStreamPower(LIFETIME.sessionSnapshot());running.syncMediaSession();}}
    }
    @Override public IBinder onBind(Intent intent){return null;}
    @Override public int onStartCommand(Intent intent,int flags,int startId) {
        String action=intent==null?null:intent.getAction();
        if(ACTION_STOP.equals(action)){
            stop(this);stopSelf(startId);return START_NOT_STICKY;
        }
        // No boot/startup receiver, token in an Intent or sticky restart.
        // The saved opt-in is acted on only by the visible Activity. A service
        // recreated on its own has no in-memory request and must stop.
        if(!ACTION_START.equals(action)||!LIFETIME.requested()){
            stopSelf(startId);return START_NOT_STICKY;
        }
        if(running==this)return START_NOT_STICKY;
        try {
            NotificationManager manager=getSystemService(NotificationManager.class);
            NotificationChannel channel=new NotificationChannel(CHANNEL,"HAQt local playback",NotificationManager.IMPORTANCE_LOW);
            channel.setDescription("Shows when This Device is connected for background music playback.");
            manager.createNotificationChannel(channel);
            if(!notificationsAvailable(this)){LIFETIME.stop("Enable notifications to use This Device in the background.");stopSelf(startId);return START_NOT_STICKY;}
            initMediaSession();
            Notification notification=notification();
            if(Build.VERSION.SDK_INT>=29)startForeground(NOTIFICATION,notification,ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK);
            else startForeground(NOTIFICATION,notification);
            running=this;lastNotificationKey=notificationKey();
            // Foreground notification is established before allocating audio or opening a socket.
            LIFETIME.begin((api,listener)->LocalDevice.create(getApplicationContext(),api.origin,api.localPlayerToken(),
                proof->{try{if(!LIFETIME.authorized(api))throw new IllegalStateException("Local playback disabled");api.approveLocalPairing(proof);}catch(Exception e){throw new IllegalStateException("Local pairing failed");}},
                listener));
        }catch(Exception | LinkageError error){
            LIFETIME.stop(LocalDeviceDiagnostics.failure("foreground-service",error));stopForegroundSession();
        }
        return START_NOT_STICKY;
    }
    private Notification notification() {
        PendingIntent open=PendingIntent.getActivity(this,1,new Intent(this,MainActivity.class)
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP|Intent.FLAG_ACTIVITY_CLEAR_TOP),PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE);
        PendingIntent stop=PendingIntent.getService(this,2,new Intent(this,LocalPlaybackService.class)
            .setAction(ACTION_STOP),PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE);
        DashboardSample current=lastSessionActive?dashboard:null;
        boolean hasTrack=current!=null&&!current.title.isEmpty();
        String title=hasTrack?current.title:"HAQt • This Device enabled";
        String subtitle=hasTrack?(!current.artist.isEmpty()?current.artist:current.album):"Background playback is enabled. Stop disconnects this phone.";
        return new Notification.Builder(this,CHANNEL)
            .setSmallIcon(android.R.drawable.ic_media_play).setContentTitle(title)
            .setContentText(subtitle)
            .setContentIntent(open).setOngoing(true).setOnlyAlertOnce(true)
            .setVisibility(Notification.VISIBILITY_PRIVATE).setCategory(Notification.CATEGORY_TRANSPORT)
            .setStyle(new Notification.MediaStyle().setMediaSession(mediaSession.getSessionToken()))
            .addAction(new Notification.Action.Builder(null,"Stop / disable",stop).build()).build();
    }
    private void stopForegroundSession(){
        if(running==this)running=null;
        releaseStreamPower();
        releaseMediaSession();
        stopForeground(STOP_FOREGROUND_REMOVE);stopSelf();
    }
    @Override public void onDestroy(){
        if(running==this){running=null;LIFETIME.stop("This Device disabled");}
        releaseStreamPower();releaseMediaSession();mediaCommands.shutdownNow();
        stopForeground(STOP_FOREGROUND_REMOVE);super.onDestroy();
    }
}
