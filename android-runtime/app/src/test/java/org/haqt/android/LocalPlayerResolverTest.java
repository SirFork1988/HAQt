package org.haqt.android;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=35,manifest=Config.NONE)
public class LocalPlayerResolverTest {
    private JSONObject row(String canonical,String protocol,boolean playerAvailable,boolean protocolAvailable) throws Exception{
        return new JSONObject().put("player_id",canonical).put("enabled",true).put("available",playerAvailable)
            .put("private",true).put("hide_in_ui",true).put("protocols",new JSONArray().put(
                new JSONObject().put("domain","sendspin").put("protocol_id",protocol).put("available",protocolAvailable)));
    }
    @Test public void exactProtocolMapsCanonicalOnlyWhenBothAvailable() throws Exception{
        JSONArray rows=new JSONArray().put(row("canonical","sdk",true,true)).put(row("other","unrelated",true,true));
        LocalPlayerResolver.Resolution r=LocalPlayerResolver.resolve(rows,"sdk");
        assertEquals("canonical",r.canonicalId);assertTrue(r.ready);
        assertTrue(LocalPlayerResolver.matches(rows.getJSONObject(0),"sdk"));
        assertFalse(LocalPlayerResolver.matches(rows.getJSONObject(1),"sdk"));
    }
    @Test public void disconnectedProtocolOrPlayerNeverReady() throws Exception{
        assertFalse(LocalPlayerResolver.resolve(new JSONArray().put(row("canonical","sdk",true,false)),"sdk").ready);
        assertFalse(LocalPlayerResolver.resolve(new JSONArray().put(row("canonical","sdk",false,true)),"sdk").ready);
        assertFalse(LocalPlayerResolver.resolve(new JSONArray().put(row("canonical","sdk",false,false)),"sdk").ready);
    }
    @Test public void duplicateIdentityIsAmbiguous() throws Exception{
        JSONArray rows=new JSONArray().put(row("one","sdk",true,true)).put(row("two","sdk",true,true));
        LocalPlayerResolver.Resolution r=LocalPlayerResolver.resolve(rows,"sdk");
        assertEquals("",r.canonicalId);assertFalse(r.ready);
        assertTrue(LocalPlayerResolver.matches(rows.getJSONObject(0),"sdk"));
        assertTrue(LocalPlayerResolver.matches(rows.getJSONObject(1),"sdk"));
    }
    @Test public void stalePublicAliasCannotBlockUniquelyAvailablePrivateIdentity() throws Exception{
        JSONObject stale=row("legacy-public-record","sdk",false,false).put("private",false).put("hide_in_ui",false);
        JSONObject active=row("sdk","sdk",true,true).put("private",true).put("hide_in_ui",true);
        for(JSONArray rows:new JSONArray[]{new JSONArray().put(stale).put(active),new JSONArray().put(active).put(stale)}){
            LocalPlayerResolver.Resolution result=LocalPlayerResolver.resolve(rows,"sdk");
            assertEquals("sdk",result.canonicalId);assertTrue(result.ready);
            // Both are exact aliases; the caller suppresses the unverified alias.
            assertTrue(LocalPlayerResolver.matches(stale,"sdk"));assertTrue(LocalPlayerResolver.matches(active,"sdk"));
        }
        stale.put("available",true); // protocol still unavailable: must not compete.
        assertTrue(LocalPlayerResolver.resolve(new JSONArray().put(stale).put(active),"sdk").ready);
    }
    @Test public void twoDistinctAvailableAliasesStayAmbiguous() throws Exception{
        JSONObject one=row("other-canonical","sdk",true,true),two=row("sdk","sdk",true,true);
        LocalPlayerResolver.Resolution r=LocalPlayerResolver.resolve(new JSONArray().put(one).put(two),"sdk");
        assertEquals("",r.canonicalId);assertFalse(r.ready);
    }
    @Test public void allStaleAliasesAreNeverSelectable() throws Exception{
        JSONObject one=row("old","sdk",false,false),two=row("sdk","sdk",false,false);
        assertFalse(LocalPlayerResolver.resolve(new JSONArray().put(one).put(two),"sdk").ready);
    }
    @Test public void mismatchedIdentityNeverAliasesRemoteSpeaker() throws Exception{
        JSONArray rows=new JSONArray().put(row("Bedroom","other",true,true));
        LocalPlayerResolver.Resolution r=LocalPlayerResolver.resolve(rows,"sdk");
        assertEquals("",r.canonicalId);assertFalse(r.ready);
        assertFalse(LocalPlayerResolver.matches(rows.getJSONObject(0),"sdk"));
    }
    @Test public void oldCanonicalFormatTreatedOnlyIfNoConflictingProtocol() throws Exception{
        JSONObject old=new JSONObject().put("player_id","sdk").put("available",true);
        assertTrue(LocalPlayerResolver.resolve(new JSONArray().put(old),"sdk").ready);
        assertFalse(LocalPlayerResolver.resolve(new JSONArray().put(row("sdk","other",true,true)),"sdk").ready);
    }
}
