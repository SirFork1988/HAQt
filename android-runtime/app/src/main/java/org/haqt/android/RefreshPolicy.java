package org.haqt.android;

/** UI refresh/cache decisions, independent of Android UI and server payloads. */
final class RefreshPolicy {
    static boolean scrollBusy(boolean touching,long now,long lastMovement){
        return touching || (lastMovement>=0&&now>=lastMovement&&now-lastMovement<300);
    }
    static boolean refreshPlayers(boolean browseOnly,boolean queueView,boolean playerCache,boolean queueCache,long now,long lastRead){
        return (browseOnly&&queueView)||!playerCache||(browseOnly&&!queueCache)||lastRead<0||now<lastRead||now-lastRead>=20000;
    }
    private RefreshPolicy(){}
}
