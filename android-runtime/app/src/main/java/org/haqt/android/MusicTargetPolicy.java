package org.haqt.android;

/** Pure guard against accidentally sending a stale UI action to a newly selected output. */
final class MusicTargetPolicy {
    static boolean matches(String command,String playerTarget,String queueTarget,String selected,String activeQueue,boolean available){
        if(!available||selected==null||selected.isEmpty()||command==null)return false;
        if(command.startsWith("players/cmd/"))return selected.equals(playerTarget);
        if(command.startsWith("player_queues/"))return queueTarget!=null&&!queueTarget.isEmpty()&&(queueTarget.equals(selected)||queueTarget.equals(activeQueue));
        return false;
    }
    private MusicTargetPolicy(){}
}
