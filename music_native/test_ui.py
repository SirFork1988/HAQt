import os
os.environ["QT_QPA_PLATFORM"]="offscreen"
import unittest
from PySide6.QtCore import QObject,Signal
from PySide6.QtWidgets import QApplication,QWidget,QVBoxLayout
from .embedded import create_embedded
from .main import Main,STYLE,PAGES
class FakeApi(QObject):
    ready=Signal(dict);status=Signal(str);auth_needed=Signal(str);event=Signal(dict);error=Signal(str)
    authenticated=True;connected=True
    def __init__(self):super().__init__();self.commands=[]
    def close(self):pass
    def call(self,cmd,args=None,done=None,failed=None):
        self.commands.append((cmd,args))
        media={"name":"Mock Song","item_id":"1","provider":"library","uri":"library://track/1","media_type":"track","duration":235,"artists":[{"name":"Mock Artist"}]}
        data={"players/all":[{"name":"Demo player","player_id":"bed","available":True,"playback_state":"idle","volume_level":40},{"name":"Second player","player_id":"office","available":True,"playback_state":"idle"}],
              "player_queues/all":[{"queue_id":"bed","items":1,"state":"idle"}],"player_queues/items":[{"name":"Mock Song","queue_item_id":"song-1","media_item":media,"duration":235}],
              "music/playlists/library_items":[{"name":f"Test Playlist {n:03}","media_type":"playlist","item_id":str(n),"provider":"library","uri":f"library://playlist/{n}"} for n in range(100)],
              "music/playlists/playlist_tracks":[media],"music/search":{"tracks":[media]},
              "ai_radio/hosts/list":[{"id":"host","name":"Mock DJ"}],"ai_radio/sections/list":[{"id":"news","name":"News"}],"ai_radio/queue_dj/status":{},
              "ai_radio/stations/list":[{"id":"show","name":"Morning Show","host_id":"host"}]}
        if done:done(data.get(cmd,[]))
        return "mock"
class TestUi(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.app=QApplication.instance() or QApplication([])
        cls.app.setStyle("Fusion");cls.app.setStyleSheet(STYLE)
    def setUp(self):
        self.api=FakeApi();self.w=Main(self.api,auto_connect=False);self.w.show();self.app.processEvents()
        self.w.on_ready({"server_version":"2.11.2"});self.app.processEvents()
    def tearDown(self):
        self.w.close();self.w.deleteLater();self.app.processEvents()
    def test_startup_pure_read_and_geometry(self):
        self.assertEqual(self.w.player_id,"bed")
        self.assertEqual(self.w.library_model.rowCount(),100)
        self.assertEqual(self.w.queue_model.rowCount(),1)
        self.assertTrue(all(not (c.startswith("players/cmd/") or c.endswith("play_media")) for c,a in self.api.commands))
        self.assertEqual((self.w.width(),self.w.height()),(1320,810))
        self.assertGreater(self.w.library.viewport().height(),180)
        self.assertGreater(self.w.queue_table.viewport().height(),120)
        # Fake fixture only, no customer information.
        self.assertEqual(self.w.scroll.horizontalScrollBar().maximum(),0)
    def test_playlist_selection_and_command(self):
        self.w.library.selectRow(0);self.assertTrue(self.w.playitem.isEnabled())
        self.w.open_item();self.assertEqual(self.w.library_model.rowCount(),1)
        self.w.library.selectRow(0);self.w.play_item("next")
        self.assertIn(("player_queues/play_media",{"queue_id":"bed","media":"library://track/1","option":"next"}),self.api.commands)
    def test_embedded_portrait(self):
        host=QWidget();layout=QVBoxLayout(host);layout.setContentsMargins(0,0,0,0)
        api=FakeApi();widget=create_embedded(host,api=api,auto_connect=False)
        layout.addWidget(widget);host.show();widget.on_ready({"server_version":"2.11.2"})
        try:
            for width,height in ((1320,810),(400,1280),(320,1024)):
                host.resize(width,height);self.app.processEvents()
                self.assertEqual(widget.width(),width)
                self.assertEqual(widget.scroll.horizontalScrollBar().maximum(),0)
                if width<760:self.assertGreaterEqual(widget.pause.minimumHeight(),48)
            self.assertEqual(widget.library_model.rowCount(),100)
            self.assertTrue(all(not c.startswith("players/cmd/") and not c.endswith("play_media") for c,_ in api.commands))
        finally:
            widget.shutdown();host.close();host.deleteLater();self.app.processEvents()
    def test_search_and_ai_radio(self):
        self.w.nav.setCurrentRow(PAGES.index("Search"));self.w.search.setText("Mock");self.w.search_now()
        self.assertEqual(self.w.library_model.rowCount(),1)
        self.w.nav.setCurrentRow(PAGES.index("AI Radio"));self.assertEqual(self.w.library_model.rowCount(),2)
        self.w.host_combo.setCurrentIndex(1);self.w.apply_dj()
        self.assertIn(("ai_radio/queue_dj/set",{"queue_id":"bed","host_id":"host"}),self.api.commands)
if __name__=="__main__":unittest.main()
