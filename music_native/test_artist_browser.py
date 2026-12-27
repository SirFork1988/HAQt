import os
os.environ.setdefault("QT_QPA_PLATFORM","offscreen")
import unittest
from PySide6.QtWidgets import QApplication
from .main import Main,PAGES
from .test_ui import FakeApi
from .artist_browser import *
from .big_picture import open_big_picture
MAPPING={"provider_domain":"spotify","provider_instance":"spotify-account","item_id":"wanted","available":True}
ARTIST={"name":"Demo artist","provider":"spotify-account","item_id":"wanted","media_type":"artist","uri":"spotify://artist/wanted","provider_mappings":[MAPPING]}
ALBUM={"name":"Demo album","provider":"spotify-account","item_id":"album","media_type":"album","uri":"spotify://album/album"}
DETAIL=dict(ARTIST,metadata={"description":"Synthetic biography","genres":["progressive rock"],"images":[{"proxy_id":"1"*64},{"proxy_id":"2"*64},{"proxy_id":"1"*64},{"path":"https://example.invalid/unsafe"}]})
def track(id_,credit):
    return {"name":"Demo track","provider":"spotify-account","item_id":id_,"media_type":"track","uri":"spotify://track/"+id_,"artists":[{"name":"Demo artist","provider":"spotify-account","item_id":credit}]}
class ArtistApi(FakeApi):
    def call(self,cmd,args=None,done=None,failed=None):
        data={"music/artists/get":DETAIL,"music/artists/artist_albums":[ALBUM],"music/artists/artist_tracks":[],"music/artists/top_tracks":[]}
        if cmd=="music/search":
            data[cmd]={"tracks":[track("matching","wanted"),track("wrong","other"),track("matching","wanted")]} if args.get("media_types")==["track"] else {"artists":[ARTIST]}
        if cmd in data:
            self.commands.append((cmd,args));done(data[cmd]);return "artist"
        return super().call(cmd,args,done,failed)
class ArtistBrowser(unittest.TestCase):
    @classmethod
    def setUpClass(cls):cls.app=QApplication.instance() or QApplication([])
    def test_identity_and_gallery(self):
        self.assertEqual(len(photo_items(DETAIL,ARTIST)),2)
        self.assertEqual(choose_identity(ARTIST,DETAIL,"Spotify catalog"),("spotify-account","wanted"))
        self.assertIsNone(fallback_query(ARTIST,DETAIL,"Spotify catalog",100,""))
        query,ident=fallback_query(ARTIST,DETAIL,"Spotify catalog",0,"live")
        self.assertEqual(query["limit"],20);self.assertEqual(query["search_query"],'artist:"Demo artist" live')
        self.assertEqual(len(matching_tracks({"tracks":[track("matching","wanted"),track("wrong","other"),track("matching","wanted")]},ident)),1)
        saved=dict(ARTIST,provider="library",item_id="42")
        self.assertIsNone(fallback_query(saved,saved,"Saved library",0,""))
        self.assertEqual(choose_identity(saved,saved,"Spotify catalog"),("spotify-account","wanted"))
    def test_hamc_artist_navigation(self):
        api=ArtistApi();w=Main(api,auto_connect=False);w.show()
        hamc=None
        try:
            w.on_ready({"server_version":"2.11.2"});w.nav.setCurrentRow(PAGES.index("Search"));w.search.setText("Demo artist");w.search_now()
            rows=list(w.library_model.rows);w.library.selectRow(0);w.open_item();self.app.processEvents()
            self.assertEqual(w.artist_tab,"Albums");self.assertEqual(w.library_model.rows,[ALBUM]);self.assertEqual(w.artist_detail,DETAIL)
            hamc=open_big_picture(w,fullscreen=False);hamc.set_page("Search");self.app.processEvents()
            self.assertTrue(hamc.artist_panel.isVisible());self.assertEqual(hamc.artist_panel.description.text(),"Synthetic biography")
            hamc.artist_panel.tab_buttons["Tracks"].click();self.app.processEvents()
            self.assertEqual(len(w.library_model.rows),1);self.assertIn("limited search",w.subtitle.text())
            hamc.artist_panel.tab_buttons["Top tracks"].click();self.app.processEvents()
            self.assertIn("not a ranked list",w.subtitle.text())
            w.back_page();self.assertEqual(w.library_model.rows,rows);self.assertEqual(w.search.text(),"Demo artist")
            self.assertFalse(any(c.startswith("players/cmd/") or c.endswith("play_media") for c,a in api.commands))
        finally:
            if hamc:hamc.close()
            w.close();self.app.processEvents()
