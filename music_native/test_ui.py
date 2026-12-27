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
    def test_back_restores_nested_search_state(self):
        w=self.w
        album={"name":"Mock Album","media_type":"album","item_id":"album-1","provider":"library","uri":"library://album/album-1"}
        artist={"name":"Mock Artist","media_type":"artist","item_id":"artist-1","provider":"library","uri":"library://artist/artist-1"}
        original_call=self.api.call
        def fixture_call(cmd,args=None,done=None,failed=None):
            if cmd in ("music/search","music/artists/artist_tracks","music/albums/album_tracks"):
                self.api.commands.append((cmd,args))
                if cmd=="music/search":done({"artists":[artist],"albums":[album]})
                elif cmd=="music/artists/artist_tracks":done([album])
                else:done([])
                return "mock-navigation"
            return original_call(cmd,args,done,failed)
        self.api.call=fixture_call
        w.nav.setCurrentRow(PAGES.index("Search"));w.search.setText("retain this term");w.search_now()
        w.library.selectRow(0);self.assertEqual(w.selected()["item_id"],"artist-1")
        original_rows=list(w.library_model.rows);w.open_item()
        self.assertEqual(w.collection["item_id"],"artist-1")
        self.assertEqual(w.search.text(),"")
        w.search.setText("album filter");w.offset=100;w.load_library();w.library.selectRow(0)
        parent_rows=list(w.library_model.rows);self.assertEqual(w.page_label.text(),"Page 2")
        w.open_item();self.assertEqual(w.collection["item_id"],"album-1")
        before=len(self.api.commands);w.back_page()
        self.assertEqual(w.collection["item_id"],"artist-1");self.assertEqual(w.search.text(),"album filter")
        self.assertEqual(w.offset,100);self.assertEqual(w.page_label.text(),"Page 2")
        self.assertEqual(w.library_model.rows,parent_rows);self.assertEqual(w.selected()["item_id"],"album-1")
        self.assertTrue(w.back.isVisible())
        w.back_page();self.assertIsNone(w.collection);self.assertEqual(w.page,"Search")
        self.assertEqual(w.search.text(),"retain this term");self.assertEqual(w.library_model.rows,original_rows)
        self.assertEqual(w.selected()["item_id"],"artist-1");self.assertFalse(w.back.isVisible())
        self.assertEqual(len(self.api.commands),before)
        self.assertTrue(all(not c.startswith("players/cmd/") and not c.endswith("play_media") for c,_ in self.api.commands))
    def test_back_invalidates_late_child_response(self):
        w=self.w;playlist=w.library_model.rows[0];w.library.selectRow(0)
        original_rows=list(w.library_model.rows);original_call=self.api.call;pending=[]
        def delayed(cmd,args=None,done=None,failed=None):
            if cmd=="music/playlists/playlist_tracks":
                self.api.commands.append((cmd,args));pending.append(done);return "delayed"
            return original_call(cmd,args,done,failed)
        self.api.call=delayed;w.open_item();self.assertEqual(len(pending),1)
        w.back_page();pending[0]([{"name":"Late result","media_type":"track"}])
        self.assertEqual(w.library_model.rows,original_rows)
        self.assertEqual(w.selected()["item_id"],playlist["item_id"])
        self.assertEqual(w.page,"Playlists");self.assertFalse(w.back.isVisible())
    def test_lyrics_button_is_explicit_and_read_only(self):
        from PySide6.QtWidgets import QPlainTextEdit
        w=self.w
        self.assertFalse(w.lyrics.isEnabled())
        track={"name":"Synthetic track","item_id":"sample","provider":"library","media_type":"track"}
        w.current_queue={"active":True,"current_item":{"media_item":track}}
        w.refresh_enable()
        self.assertTrue(w.lyrics.isEnabled())
        original_call=self.api.call
        def fixture_call(cmd,args=None,done=None,failed=None):
            if cmd=="metadata/get_track_lyrics":
                self.api.commands.append((cmd,args))
                done([None,"[00:09.00]Synthetic text"])
                return "mock-read"
            return original_call(cmd,args,done,failed)
        self.api.call=fixture_call
        before=len(self.api.commands);w.lyrics.click();self.app.processEvents()
        self.assertEqual(self.api.commands[before:],[("metadata/get_track_lyrics",{"track":track})])
        dialog=w._lyrics_dialog
        self.assertEqual(dialog.findChild(QPlainTextEdit).toPlainText(),"00:09   Synthetic text")
        dialog.close();self.app.processEvents()
        self.assertIsNone(w._lyrics_dialog)
    def test_large_now_playing_click_and_controls(self):
        from PySide6.QtCore import Qt
        from PySide6.QtTest import QTest
        w=self.w
        track={"name":"Synthetic track","item_id":"sample","provider":"library","media_type":"track","artists":[{"name":"Sample artist"}]}
        w.queues[w.queue_id]={"queue_id":w.queue_id,"state":"paused","active":True,"current_item":{"name":"Synthetic track","duration":180,"media_item":track},"elapsed_time":43,"shuffle_enabled":False,"repeat_mode":"off","crossfade_enabled":False,"autoplay_enabled":False}
        w.render_player();before=len(self.api.commands)
        QTest.mouseClick(w.art,Qt.MouseButton.LeftButton);self.app.processEvents()
        dialog=w._now_playing;self.assertIsNotNone(dialog);self.assertTrue(dialog.isVisible())
        self.assertEqual(len(self.api.commands),before)
        self.assertEqual(dialog.title.text(),"Synthetic track")
        self.assertEqual(dialog.seek.value(),43)
        self.assertTrue(dialog.buttons["shuffle"].isEnabled())
        self.assertTrue(dialog.buttons["lyrics"].isEnabled())
        dialog.buttons["shuffle"].click()
        self.assertIn(("player_queues/shuffle",{"queue_id":"bed","shuffle_enabled":True}),self.api.commands)
        dialog.close();self.app.processEvents();self.assertIsNone(w._now_playing)
        for width,height in ((400,1280),(320,1024)):
            w.resize(width,height);self.app.processEvents()
            QTest.mouseClick(w.art,Qt.MouseButton.LeftButton);self.app.processEvents()
            dialog=w._now_playing;self.assertIsNotNone(dialog)
            self.assertLessEqual(dialog.width(),width)
            self.assertEqual(dialog.scroll.horizontalScrollBar().maximum(),0)
            dialog.close();self.app.processEvents();self.assertIsNone(w._now_playing)
    def test_now_playing_full_bounds_at_target_sizes(self):
        from PySide6.QtCore import QPoint
        w=self.w;w.open_now_playing();dialog=w._now_playing
        # Offscreen Qt has an artificial default screen; simulate the real host
        # and panel sizes independently while keeping the production size cap.
        dialog.setMaximumSize(1800,1400)
        for width,height in ((320,1024),(400,1280),(640,360),(1280,720),(1707,960)):
            dialog.resize(width,height)
            for _ in range(4):self.app.processEvents()
            viewport=dialog.scroll.viewport()
            self.assertEqual(dialog.scroll.verticalScrollBar().maximum(),0,(width,height))
            self.assertEqual(dialog.scroll.horizontalScrollBar().maximum(),0,(width,height))
            for control in (dialog.art,dialog.title,dialog.artist,dialog.output,dialog.seek,dialog.volume,*dialog.buttons.values()):
                pos=control.mapTo(viewport,QPoint(0,0))
                self.assertTrue(control.isVisible(),(width,height,control))
                self.assertGreaterEqual(pos.x(),0);self.assertGreaterEqual(pos.y(),0)
                self.assertLessEqual(pos.x()+control.width(),viewport.width()+1,(width,height,control))
                self.assertLessEqual(pos.y()+control.height(),viewport.height()+1,(width,height,control))
            self.assertEqual(dialog.art.width(),dialog.art.height())
            self.assertLessEqual(dialog.art.width(),min(width,height))
        dialog.close();self.app.processEvents()
    def test_station_density_and_portrait_touch_floor(self):
        w=self.w
        self.assertEqual(w.library.verticalHeader().defaultSectionSize(),29)
        self.assertEqual(w.art.width(),41)
        w.resize(400,1280);self.app.processEvents()
        self.assertEqual(w.library.verticalHeader().defaultSectionSize(),48)
        self.assertEqual(w.art.width(),54)
        self.assertGreaterEqual(w.pause.minimumHeight(),48)
        self.assertGreaterEqual(w.player_combo.minimumHeight(),48)
        w.resize(1280,720);self.app.processEvents()
        self.assertEqual(w.library.verticalHeader().defaultSectionSize(),29)
        self.assertEqual(w.art.width(),41)
if __name__=="__main__":unittest.main()
