package org.haqt.android;

/** A local output is visible only when its SDK-assigned identifier exactly matches
 * an available server player; ordinary visible players keep their normal rules. */
final class LocalDeviceGate {
    static boolean listable(String id, String localId, boolean enabled, boolean available, boolean hidden, boolean privatePlayer) {
        if(id==null||id.isEmpty()||!enabled)return false;
        if(localId!=null&&!localId.isEmpty()&&id.equals(localId))return available;
        return !hidden&&!privatePlayer;
    }
    private LocalDeviceGate(){}
}
