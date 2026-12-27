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
public class ArtistTrackSearchTest {
    private JSONObject artist(String provider,String id) throws Exception {
        return new JSONObject().put("provider",provider).put("item_id",id).put("name","Example Artist")
          .put("provider_mappings",new JSONArray().put(new JSONObject().put("provider_domain","spotify")
             .put("provider_instance","spotify-account").put("item_id","wanted").put("available",true)));
    }
    private JSONObject credit(String id,String provider) throws Exception {
        return new JSONObject().put("name","Example Artist").put("item_id",id).put("provider",provider);
    }
    private JSONObject track(String id,JSONObject... artists) throws Exception {
        JSONArray names=new JSONArray();for(JSONObject artist:artists)names.put(artist);
        return new JSONObject().put("media_type","track").put("provider","spotify").put("item_id",id).put("artists",names);
    }
    @Test public void sourceAndQueryAreBounded() throws Exception {
        JSONObject item=artist("spotify","wanted");
        ArtistTrackSearch.Request request=ArtistTrackSearch.request(item,item,"live",0);
        assertNotNull(request);assertEquals("spotify-account",request.provider);
        assertEquals("artist:\"Example Artist\" live",request.query);
        assertEquals(20,request.args().getInt("limit"));
        assertEquals("spotify-account",request.args().getJSONArray("providers").getString(0));
        assertNull(ArtistTrackSearch.request(item,item,"",24));
        assertNull(ArtistTrackSearch.request(artist("library","7"),artist("library","7"),"",0));
    }
    @Test public void exactIdentityOnlyDeduplicateAndKeepCollaborations() throws Exception {
        JSONObject item=artist("spotify","wanted");
        ArtistTrackSearch.Request request=ArtistTrackSearch.request(item,item,"",0);
        JSONObject wrong=track("wrong",credit("different","spotify"));
        JSONObject first=track("first",credit("different","spotify"),credit("wanted","spotify"));
        JSONObject sameIdWrongProvider=track("wrong-provider",credit("wanted","other"));
        JSONObject mapped=credit("library-id","library").put("provider_mappings",item.getJSONArray("provider_mappings"));
        JSONObject second=track("second",mapped);
        JSONObject result=new JSONObject().put("tracks",new JSONArray().put(wrong).put(first).put(first).put(sameIdWrongProvider).put(second));
        JSONArray rows=ArtistTrackSearch.rows(result,request);
        assertEquals(2,rows.length());assertEquals("first",rows.getJSONObject(0).getString("item_id"));assertEquals("second",rows.getJSONObject(1).getString("item_id"));
    }
    @Test public void savedArtistSpotifySelectionUsesExactMapping() throws Exception {
        JSONObject saved=artist("library","42");
        JSONObject selected=credit("wanted","spotify-account");
        ArtistTrackSearch.Request req=ArtistTrackSearch.request(saved,selected,"",0);
        assertNotNull(req);assertEquals("wanted",req.id);
        assertNull(ArtistTrackSearch.request(saved,credit("different","spotify-account"),"",0));
        assertEquals(0,ArtistTrackSearch.rows(new JSONObject(),req).length());
    }
}
