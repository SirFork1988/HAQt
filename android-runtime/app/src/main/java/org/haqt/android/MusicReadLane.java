package org.haqt.android;

import java.io.IOException;
import java.util.concurrent.*;
import android.os.SystemClock;
import org.json.JSONObject;

/** Foreground-only, serial read connection; independent of browsing and mutations. */
final class MusicReadLane implements AutoCloseable {
    final MusicApi api;
    private final ThreadPoolExecutor worker=new ThreadPoolExecutor(1,1,0L,TimeUnit.MILLISECONDS,new ArrayBlockingQueue<>(1),r->{Thread t=new Thread(r,"haqt-ma-now-playing");t.setDaemon(true);return t;},new ThreadPoolExecutor.DiscardOldestPolicy());
    private volatile boolean closed;
    private MusicApi.Session wire;
    private double clockSeconds=Double.NaN;
    private long clockAt=-1;
    MusicReadLane(MusicApi api){this.api=api;}
    boolean execute(Runnable task){if(closed)return false;try{worker.execute(task);return !closed;}catch(RejectedExecutionException e){return false;}}
    MusicApi.Session connection()throws Exception{
        synchronized(this){if(closed)throw new IOException("Playback view closed");if(wire!=null)return wire;}
        MusicApi.Session next=api.open();
        synchronized(this){if(closed){next.close();throw new IOException("Playback view closed");}wire=next;clockAt=-1;clockSeconds=Double.NaN;return next;}
    }
    // The server's epoch and Android's elapsedRealtime clock are separate.
    // Use the server time probe midpoint to anchor progress, ignoring device wall-clock changes.
    double serverNow(MusicApi.Session session)throws Exception{
        long now=SystemClock.elapsedRealtime();
        if(clockAt<0||now<clockAt||now-clockAt>=60000){
            long sent=now;
            try{
                Object sample=session.call("time",new JSONObject());long received=SystemClock.elapsedRealtime();
                if(sample instanceof Number&&Double.isFinite(((Number)sample).doubleValue())){clockSeconds=((Number)sample).doubleValue();clockAt=sent+(received-sent)/2;}
                else {clockAt=received;clockSeconds=System.currentTimeMillis()/1000.0;}
            }catch(MusicCommandLane.Rejected unsupported){clockAt=SystemClock.elapsedRealtime();clockSeconds=System.currentTimeMillis()/1000.0;}
        }
        return clockSeconds+(SystemClock.elapsedRealtime()-clockAt)/1000.0;
    }
    void drop(){MusicApi.Session old;synchronized(this){old=wire;wire=null;}if(old!=null)old.close();}
    @Override public void close(){
        MusicApi.Session old;synchronized(this){if(closed)return;closed=true;old=wire;wire=null;}
        worker.shutdownNow();
        // TLS close may perform network I/O; never stall Activity.onPause.
        if(old!=null){Thread closer=new Thread(()->{try{old.close();}catch(RuntimeException ignored){}},"haqt-ma-read-close");closer.setDaemon(true);closer.start();}
    }
}
