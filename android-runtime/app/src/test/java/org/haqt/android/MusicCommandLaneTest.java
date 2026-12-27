package org.haqt.android;

import org.junit.Test;
import java.io.IOException;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import static org.junit.Assert.*;

public class MusicCommandLaneTest {
    private static class FakeWire implements MusicCommandLane.Wire{
        final AtomicInteger attempts=new AtomicInteger();
        volatile String lastTarget="";
        volatile boolean fail,reject,closed,failPing;
        final AtomicInteger pings=new AtomicInteger();
        public void command(String name,String immutableArgs)throws Exception{
            attempts.incrementAndGet();lastTarget=immutableArgs;
            if(fail)throw new IOException("simulated uncertain write/response");
            if(reject)throw new MusicCommandLane.Rejected();
        }
        public void ping()throws IOException{pings.incrementAndGet();if(failPing)throw new IOException("synthetic ping failure");}
        public void close(){closed=true;}
    }
    private MusicCommandLane.Outcome call(MusicCommandLane lane,String payload)throws Exception{
        BlockingQueue<MusicCommandLane.Outcome> result=new ArrayBlockingQueue<>(2);
        assertTrue(lane.execute("players/cmd/play_pause",payload,result::add));
        MusicCommandLane.Outcome outcome=result.poll(2,TimeUnit.SECONDS);
        assertNotNull(outcome);return outcome;
    }
    @Test public void warmConnectionReusedIndependentOfBlockedBrowse()throws Exception{
        AtomicInteger opens=new AtomicInteger();FakeWire wire=new FakeWire();
        ExecutorService browse=Executors.newSingleThreadExecutor();CountDownLatch blocked=new CountDownLatch(1);
        browse.execute(()->{try{blocked.await();}catch(InterruptedException ignored){}});
        try(MusicCommandLane lane=new MusicCommandLane(()->{opens.incrementAndGet();return wire;})){
            lane.warm();
            assertEquals(MusicCommandLane.Status.ACCEPTED,call(lane,"target-one").status);
            assertEquals(MusicCommandLane.Status.ACCEPTED,call(lane,"target-two").status);
            assertEquals(1,opens.get());assertEquals(2,wire.attempts.get());assertEquals("target-two",wire.lastTarget);
        }finally{blocked.countDown();browse.shutdownNow();}
    }
    @Test public void uncertainMutationNeverReplayedButNextExplicitClickReconnects()throws Exception{
        AtomicInteger opens=new AtomicInteger();FakeWire first=new FakeWire(),second=new FakeWire();first.fail=true;
        try(MusicCommandLane lane=new MusicCommandLane(()->opens.incrementAndGet()==1?first:second)){
            assertEquals(MusicCommandLane.Status.UNKNOWN,call(lane,"original-player").status);
            assertEquals(1,first.attempts.get());assertEquals(1,opens.get());assertEquals(0,second.attempts.get());assertTrue(first.closed);
            assertEquals(MusicCommandLane.Status.ACCEPTED,call(lane,"explicit-new-player").status);
            assertEquals(2,opens.get());assertEquals(1,second.attempts.get());assertEquals("explicit-new-player",second.lastTarget);
        }
    }
    @Test public void definiteRejectionNotRetried()throws Exception{
        AtomicInteger opens=new AtomicInteger();FakeWire wire=new FakeWire();wire.reject=true;
        try(MusicCommandLane lane=new MusicCommandLane(()->{opens.incrementAndGet();return wire;})){
            assertEquals(MusicCommandLane.Status.REJECTED,call(lane,"target").status);assertEquals(1,wire.attempts.get());
            wire.reject=false;
            assertEquals(MusicCommandLane.Status.ACCEPTED,call(lane,"target").status);assertEquals(1,opens.get());
        }
    }
    @Test public void failedAuthenticationMeansNoMutationAndNoAutomaticRetry()throws Exception{
        AtomicInteger opens=new AtomicInteger();
        try(MusicCommandLane lane=new MusicCommandLane(()->{opens.incrementAndGet();throw new IOException("no auth");})){
            assertEquals(MusicCommandLane.Status.NOT_SENT,call(lane,"target").status);
            assertEquals(1,opens.get());
        }
    }
    @Test public void closedLaneCannotAcceptFurtherMutation(){
        MusicCommandLane lane=new MusicCommandLane(()->new FakeWire());lane.close();
        assertFalse(lane.execute("players/cmd/play_pause","target",x->{fail("closed lane callback");}));
    }
    @Test public void failedHeartbeatReopensOnlyTransportNotMutation()throws Exception{
        AtomicInteger opens=new AtomicInteger();FakeWire first=new FakeWire(),second=new FakeWire();first.failPing=true;
        try(MusicCommandLane lane=new MusicCommandLane(()->opens.incrementAndGet()==1?first:second,35,0)){
            lane.warm();
            long stop=System.nanoTime()+TimeUnit.SECONDS.toNanos(2);
            while(opens.get()<2&&System.nanoTime()<stop)Thread.sleep(10);
            assertEquals(2,opens.get());assertTrue(first.closed);assertTrue(first.pings.get()>0);
            assertEquals(0,first.attempts.get());assertEquals(0,second.attempts.get());
            assertEquals(MusicCommandLane.Status.ACCEPTED,call(lane,"explicit-click").status);
            assertEquals(1,second.attempts.get());
        }
    }
    @Test public void targetGuardRejectsStalePlayerAndQueue(){
        assertTrue(MusicTargetPolicy.matches("players/cmd/play_pause","A","","A","Q",true));
        assertFalse(MusicTargetPolicy.matches("players/cmd/play_pause","A","","B","Q",true));
        assertFalse(MusicTargetPolicy.matches("players/cmd/play_pause","A","","A","Q",false));
        assertTrue(MusicTargetPolicy.matches("player_queues/repeat","","Q","A","Q",true));
        assertFalse(MusicTargetPolicy.matches("player_queues/repeat","","Q","B","R",true));
        assertTrue(MusicTargetPolicy.matches("player_queues/play_media","","A","A","Q",true));
        assertFalse(MusicTargetPolicy.matches("players/all","A","","A","Q",true));
    }
}
