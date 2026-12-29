package org.haqt.android;

import java.lang.ref.WeakReference;

/** Main-thread, process-memory ownership of an explicitly requested Sendspin session.
 * No persistent desired state, no activity ownership, no playback commands. */
final class LocalPlaybackLifetime {
    interface Observer { void changed(Snapshot snapshot); }
    interface Factory { LocalDevice open(MusicApi api, LocalDevice.Listener listener) throws Exception; }
    interface Dispatch { void post(Runnable task); }
    static final class Snapshot {
        final boolean enabled,selectedLocal;
        final String status,protocolId;
        final LocalDevice.AudioState audio;
        Snapshot(boolean enabled,boolean selectedLocal,String status,String protocolId,LocalDevice.AudioState audio) {
            this.enabled=enabled;this.selectedLocal=selectedLocal;this.status=status;this.protocolId=protocolId;this.audio=audio;
        }
    }
    private final Runnable onChange;
    private final Dispatch dispatch;
    private volatile MusicApi sessionApi;
    private MusicApi observerApi;
    private LocalDevice device;
    private volatile boolean requested;
    private volatile boolean selectedLocal;
    private volatile int generation,transportEpoch;
    private String status="This Device disabled";
    private volatile String protocolId="";
    private LocalDevice.AudioState audio=LocalDevice.AudioState.IDLE;
    static final class Target {
        final MusicApi api; final String protocolId; final int epoch;
        Target(MusicApi api,String protocolId,int epoch){this.api=api;this.protocolId=protocolId;this.epoch=epoch;}
    }
    Target transportTarget(){
        MusicApi api=sessionApi;String id=protocolId;int epoch=transportEpoch;
        return requested&&selectedLocal&&api!=null&&!id.isEmpty()?new Target(api,id,epoch):null;
    }
    boolean current(Target t){return t!=null&&requested&&selectedLocal&&t.api==sessionApi&&t.epoch==transportEpoch&&t.protocolId.equals(protocolId);}
    Snapshot sessionSnapshot(){return new Snapshot(requested,selectedLocal,status,protocolId,audio);}

    private WeakReference<Observer> observer=new WeakReference<>(null);

    LocalPlaybackLifetime(Dispatch dispatch,Runnable onChange) {
        this.dispatch=dispatch;this.onChange=onChange;
    }
    private static boolean same(MusicApi a,MusicApi b) {
        return a!=null&&b!=null&&a.origin.equals(b.origin)&&a.localPlayerToken().equals(b.localPlayerToken());
    }
    boolean requested(){return requested;}
    boolean authorized(MusicApi api){return requested&&same(sessionApi,api);}
    boolean request(MusicApi api) {return request(api,false);}
    boolean request(MusicApi api,boolean preferLocal) {
        if(api==null)return false;
        if(requested)return same(sessionApi,api);
        sessionApi=api;requested=true;selectedLocal=preferLocal;protocolId="";audio=LocalDevice.AudioState.IDLE;status="Connecting This Device";generation++;transportEpoch++;
        publish();return true;
    }
    void begin(Factory factory) {
        if(!requested||device!=null)return;
        final int ticket=generation;
        try {
            LocalDevice next=factory.open(sessionApi,new LocalDevice.Listener(){
                @Override public void onStatus(String state,String id){dispatch.post(()->update(ticket,state,id));}
                @Override public void onAudioState(LocalDevice.AudioState state){dispatch.post(()->updateAudio(ticket,state));}
            });
            if(ticket!=generation||!requested){if(next!=null)next.close();return;}
            if(next==null)throw new IllegalStateException("No playback backend");
            device=next;
        } catch(Exception | LinkageError error) {
            if(ticket==generation)stop(LocalDeviceDiagnostics.failure("startup",error));
        }
    }
    private void update(int ticket,String state,String id) {
        if(ticket!=generation||!requested)return;
        if(state!=null&&state.startsWith("This Device could not start")){
            stop(state);return;
        }
        status=state==null?"This Device connecting":state;
        String next=id==null?"":id;
        if(!protocolId.equals(next)){transportEpoch++;protocolId=next;}
        publish();
    }
    private void updateAudio(int ticket,LocalDevice.AudioState state){
        if(ticket!=generation||!requested||state==null||state==audio)return;
        audio=state;publish();
    }
    void setSelected(MusicApi api,boolean selected) {
        if(requested&&same(sessionApi,api)&&selectedLocal!=selected){selectedLocal=selected;transportEpoch++;publish();}
    }
    Snapshot forApi(MusicApi api) {
        if(!requested||same(api,sessionApi))return new Snapshot(requested,selectedLocal,status,protocolId,audio);
        return new Snapshot(false,false,"This Device disabled","",LocalDevice.AudioState.IDLE);
    }
    void attach(MusicApi api,Observer target) {
        observerApi=api;observer=new WeakReference<>(target);
        notifyObserver(target,api); // Observe only; attaching can never start a device.
    }
    void detach(Observer target) {
        if(observer.get()==target){observer.clear();observerApi=null;}
    }
    void stop(String reason) {
        LocalDevice old=device;device=null;requested=false;selectedLocal=false;protocolId="";
        status=reason;sessionApi=null;audio=LocalDevice.AudioState.IDLE;generation++;transportEpoch++;
        if(old!=null)try{old.close();}catch(Exception | LinkageError error){LocalDeviceDiagnostics.failure("cleanup",error);}
        publish();
    }
    private void notifyObserver(Observer target,MusicApi api){
        try{target.changed(forApi(api));}
        catch(Exception | LinkageError error){LocalDeviceDiagnostics.failure("observer",error);}
    }
    private void publish() {
        Observer target=observer.get();
        if(target!=null)notifyObserver(target,observerApi);
        else observerApi=null;
        onChange.run();
    }
}
