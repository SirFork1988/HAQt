package org.haqt.android;

import java.io.IOException;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Dedicated serial mutation lane. It never shares the catalog/browse worker,
 * and never replays a mutation after the call has been attempted.
 * Only a read-free authenticated connection is reused; one short WebSocket
 * heartbeat keeps idle sessions open. A lost socket is discarded.
 */
final class MusicCommandLane implements AutoCloseable {
    interface Wire extends AutoCloseable {
        void command(String name,String immutableArgs) throws Exception;
        void ping() throws Exception;
        @Override void close();
    }
    interface Factory { Wire open() throws Exception; }
    interface Callback { void complete(Outcome result); }
    enum Status { ACCEPTED, REJECTED, NOT_SENT, UNKNOWN }
    static final class Rejected extends IOException {
        Rejected(){super("Music Assistant rejected the command.");}
    }
    static final class Outcome {
        final Status status;
        final long elapsedMs;
        Outcome(Status status,long elapsedMs){this.status=status;this.elapsedMs=elapsedMs;}
    }
    private final Factory factory;
    private final ScheduledThreadPoolExecutor worker;
    private final AtomicBoolean closed=new AtomicBoolean(false);
    private final AtomicBoolean warming=new AtomicBoolean(false);
    private volatile Wire wire;
    private volatile boolean wantWarm;
    private volatile long lastActivityNs=System.nanoTime();
    private final long idleNs;
    MusicCommandLane(Factory factory){this(factory,12000,8000);}
    MusicCommandLane(Factory factory,long heartbeatMs,long idleMs){
        this.factory=factory;idleNs=TimeUnit.MILLISECONDS.toNanos(idleMs);
        worker=new ScheduledThreadPoolExecutor(1,r->{Thread t=new Thread(r,"haqt-ma-control");t.setDaemon(true);return t;});
        worker.setRemoveOnCancelPolicy(true);
        worker.setExecuteExistingDelayedTasksAfterShutdownPolicy(false);
        worker.setContinueExistingPeriodicTasksAfterShutdownPolicy(false);
        worker.scheduleWithFixedDelay(this::heartbeat,heartbeatMs,heartbeatMs,TimeUnit.MILLISECONDS);
    }
    void warm(){
        if(closed.get())return;
        wantWarm=true;
        if(wire!=null||!warming.compareAndSet(false,true))return;
        try{worker.execute(()->{
            try{ensureConnection();}
            catch(Exception|LinkageError ignored){drop();}
            finally{warming.set(false);}
        });}catch(RejectedExecutionException ex){warming.set(false);}
    }
    boolean execute(String command,String immutableArgs,Callback callback){
        if(closed.get())return false;
        wantWarm=true;
        long started=System.nanoTime();
        try{worker.execute(()->{
            if(closed.get()){callback.complete(outcome(Status.NOT_SENT,started));return;}
            Wire connection;
            try{connection=ensureConnection();}
            catch(Exception|LinkageError ex){drop();callback.complete(outcome(Status.NOT_SENT,started));return;}
            if(closed.get()){drop();callback.complete(outcome(Status.NOT_SENT,started));return;}
            // From here a command may have reached the server. There is NO retry,
            // even for a lost response, EOF or timeout; play_pause in particular
            // is not idempotent and retrying it could undo the user's action.
            Status status;
            try{
                connection.command(command,immutableArgs);
                lastActivityNs=System.nanoTime();status=Status.ACCEPTED;
            }catch(Rejected rejected){
                lastActivityNs=System.nanoTime();status=Status.REJECTED;
            }catch(Exception|LinkageError uncertain){
                drop();status=Status.UNKNOWN;
            }
            callback.complete(outcome(status,started));
        });return true;}catch(RejectedExecutionException ignored){return false;}
    }
    private Outcome outcome(Status status,long started){return new Outcome(status,TimeUnit.NANOSECONDS.toMillis(Math.max(0,System.nanoTime()-started)));}
    private Wire ensureConnection() throws Exception {
        if(closed.get())throw new IOException("Control lane closed");
        Wire current=wire;
        if(current!=null)return current;
        Wire created=factory.open(); // auth only, no mutation
        synchronized(this){
            if(closed.get()){closeWire(created);throw new IOException("Control lane closed");}
            wire=created;lastActivityNs=System.nanoTime();return created;
        }
    }
    private void heartbeat(){
        if(closed.get()||!wantWarm)return;
        try{
            Wire current=wire;
            if(current==null){ensureConnection();return;}
            if(System.nanoTime()-lastActivityNs<idleNs)return;
            current.ping();lastActivityNs=System.nanoTime();
        }catch(Exception|LinkageError failure){drop();}
    }
    private void drop(){Wire previous;synchronized(this){previous=wire;wire=null;}closeWire(previous);}
    private static void closeWire(Wire x){if(x!=null)try{x.close();}catch(Exception|LinkageError ignored){}}
    @Override public void close(){
        if(!closed.compareAndSet(false,true))return;
        wantWarm=false;worker.shutdownNow();drop();
    }
}
