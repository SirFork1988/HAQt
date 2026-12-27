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
        if(!LIFETIME.requested()&&running!=null)running.stopForegroundSession();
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
            .setVisibility(Notification.VISIBILITY_PRIVATE).setCategory(Notification.CATEGORY_SERVICE)
            .addAction(new Notification.Action.Builder(null,"Stop / disable",stop).build()).build();
    }
    private void stopForegroundSession(){
        if(running==this)running=null;
        stopForeground(STOP_FOREGROUND_REMOVE);stopSelf();
    }
    @Override public void onDestroy(){
        if(running==this){running=null;LIFETIME.stop("This Device disabled");}
        stopForeground(STOP_FOREGROUND_REMOVE);super.onDestroy();
    }
}
