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
    private String mediaTitle="",mediaArtist="";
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
    static void updateMetadata(MusicApi api,String title,String artist){
        LocalPlaybackService service=running;
        LocalPlaybackLifetime.Target t=LIFETIME.transportTarget();
        if(service==null||t==null||!LIFETIME.authorized(api)||!LIFETIME.current(t))return;
        String a=bounded(title),b=bounded(artist);
        if(a.equals(service.mediaTitle)&&b.equals(service.mediaArtist))return;
        service.mediaTitle=a;service.mediaArtist=b;service.syncMediaMetadata();
    }
    private static String bounded(String s){return s==null?"":s.replaceAll("[\\p{Cntrl}]"," ").substring(0,Math.min(160,s.length()));}
    private void syncMediaMetadata(){
        if(mediaSession==null)return;
        mediaSession.setMetadata(new MediaMetadata.Builder().putString(MediaMetadata.METADATA_KEY_TITLE,mediaTitle.isEmpty()?"HAQt This Device":mediaTitle)
            .putString(MediaMetadata.METADATA_KEY_ARTIST,mediaArtist.isEmpty()?"Music Assistant":mediaArtist).build());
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
        LocalPlaybackLifetime.Snapshot snap=LIFETIME.sessionSnapshot();
        boolean active=LIFETIME.transportTarget()!=null;
        int state=active?playbackState(snap.audio):PlaybackState.STATE_NONE;
        if(state!=lastSessionState||active!=lastSessionActive){
            long actions=active?PlaybackState.ACTION_PLAY|PlaybackState.ACTION_PAUSE|PlaybackState.ACTION_PLAY_PAUSE|
                PlaybackState.ACTION_STOP|PlaybackState.ACTION_SKIP_TO_NEXT|PlaybackState.ACTION_SKIP_TO_PREVIOUS:0;
            PlaybackState.Builder builder=new PlaybackState.Builder().setActions(actions)
                .setState(state,PlaybackState.PLAYBACK_POSITION_UNKNOWN,state==PlaybackState.STATE_PLAYING?1f:0f);
            if(state==PlaybackState.STATE_ERROR)builder.setErrorMessage("Local audio interruption; use Play to retry.");
            mediaSession.setPlaybackState(builder.build());mediaSession.setActive(active);
            lastSessionState=state;lastSessionActive=active;
        }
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
    static boolean enable(Activity activity,MusicApi api) {
        // Called exclusively from the visible user's opt-in interaction.
        if(activity.isFinishing()||activity.isDestroyed()||!notificationsAvailable(activity)||!LocalDevice.supported())return false;
        if(!LIFETIME.request(api))return false;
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
        // No boot/startup receiver, durable flag, token or sticky restart. A
        // process recreated by the OS has no request and must immediately stop.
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
            running=this;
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
        return new Notification.Builder(this,CHANNEL)
            .setSmallIcon(android.R.drawable.ic_media_play).setContentTitle("HAQt • This Device enabled")
            .setContentText("Background playback is enabled. Stop disconnects this phone.")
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
