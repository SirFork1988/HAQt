import os
os.environ["QT_QPA_PLATFORM"]="offscreen"
import unittest
from unittest.mock import patch
from PySide6.QtWidgets import QApplication, QMessageBox, QWidget
from .test_ui import FakeApi
from .main import Main

class ActionApi(FakeApi):
    def call(self,cmd,args=None,done=None,failed=None):
        data={
            "providers":[{"domain":"radio_playlist","available":True},{"domain":"ai_radio","available":True},{"domain":"music_quiz","available":True}],
            "music_quiz/available_quiz_types":["guess_the_song"],
            "music_quiz/playback_options":{"venue_available":True,"remote_available":True,"venue_players":[{"player_id":"bed","name":"Demo player"}]},
        }
        if cmd in data:
            self.commands.append((cmd,args))
            if done:done(data[cmd])
            return "mock"
        return super().call(cmd,args,done,failed)

class TestItemActions(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.app=QApplication.instance() or QApplication([])
    def setUp(self):
        self.api=ActionApi();self.host=QWidget();self.w=Main(self.api,auto_connect=False,parent=self.host)
        self.w.on_ready({"server_version":"2.11.2"})
        self.w.library.selectRow(0)
        self.app.processEvents()
    def tearDown(self):
        self.w.close();self.host.close();self.host.deleteLater();self.app.processEvents()
    def test_menu_target_and_endless_mix(self):
        target=dict(self.w.selected())
        menu=self.w.item_actions_menu(target,self.w)
        actions={a.text():a for a in menu.actions()}
        self.assertTrue(actions["Play Test Playlist 000 Endless Mix"].isEnabled())
        self.w.library.selectRow(1)
        with patch.object(QMessageBox,"question",return_value=QMessageBox.StandardButton.Yes):
            actions["Play Test Playlist 000 Endless Mix"].trigger()
        self.assertIn(("player_queues/play_media",{"queue_id":"bed","media":"radio_playlist://playlist/library://playlist/0","option":"replace"}),self.api.commands)
        self.assertEqual(self.w.selected()["item_id"],"1")
    def test_unavailable_plugins_and_external_library(self):
        self.w.action_providers=set()
        x={"media_type":"track","provider":"spotify","uri":"spotify://track/abc","name":"Test track"}
        menu=self.w.item_actions_menu(x,self.w)
        actions={a.text():a for a in menu.actions()}
        self.assertFalse(actions["Play Test track Endless Mix"].isEnabled())
        self.assertFalse(actions["Create AI Radio Station"].isEnabled())
        self.assertFalse(actions["Create Quiz"].isEnabled())
        with patch.object(QMessageBox,"question",return_value=QMessageBox.StandardButton.Yes):
            actions["Add to library"].trigger()
        self.assertIn(("music/library/add_item",{"item":"spotify://track/abc"}),self.api.commands)
    def test_cancel_and_player_change(self):
        target=dict(self.w.selected());menu=self.w.item_actions_menu(target,self.w)
        action=next(a for a in menu.actions() if "Endless Mix" in a.text())
        self.w.player_id="office"
        before=len(self.api.commands)
        with patch.object(QMessageBox,"question",return_value=QMessageBox.StandardButton.Yes):
            action.trigger()
        self.assertEqual(len(self.api.commands),before)
    def test_hamc_menu_control(self):
        from .big_picture import BigPictureDialog
        bp=BigPictureDialog(self.w)
        self.assertTrue(bp.library_actions["moreitem"].isEnabled())
        bp.close()

    def test_station_and_quiz_exact_payload(self):
        from PySide6.QtWidgets import QInputDialog
        menu=self.w.item_actions_menu(dict(self.w.selected()),self.w)
        actions={a.text():a for a in menu.actions()}
        with patch.object(QInputDialog,"getItem",return_value=("Mock DJ [host]",True)),patch.object(QInputDialog,"getText",return_value=("Demo radio",True)),patch.object(QMessageBox,"question",return_value=QMessageBox.StandardButton.Yes):
            actions["Create AI Radio Station"].trigger()
        self.assertIn(("ai_radio/stations/save",{"station":{"name":"Demo radio","source_playlist_id":"0","source_playlist_provider":"library","host_id":"host","default_player_id":"bed","max_duration_minutes":0,"shuffle_source_tracks":True}}),self.api.commands)
        with patch.object(QInputDialog,"getItem",side_effect=[("guess_the_song",True),("Venue: Demo player",True)]),patch.object(QInputDialog,"getInt",return_value=(5,True)),patch.object(QMessageBox,"question",return_value=QMessageBox.StandardButton.Yes),patch.object(QMessageBox,"information"):
            actions["Create Quiz"].trigger()
        self.assertIn(("music_quiz/create",{"quiz_type":"guess_the_song","round_count":5,"source_uris":["library://playlist/0"],"name":"Test Playlist 000 Quiz","playback_mode":"venue","venue_player_id":"bed"}),self.api.commands)
        self.assertFalse(any(cmd=="music_quiz/start" for cmd,args in self.api.commands))

    def test_star_and_disabled_dynamic(self):
        item={"media_type":"playlist","provider":"radio_playlist","uri":"radio_playlist://playlist/library://artist/abc","name":"Demo dynamic","is_dynamic":True}
        menu=self.w.item_actions_menu(item,self.w)
        actions={a.text():a for a in menu.actions()}
        self.assertFalse(actions["Play Demo dynamic Endless Mix"].isEnabled())
        actions["☆ Star and add to library"].trigger()
        self.assertIn(("music/favorites/set_item",{"item":item["uri"],"favorite":True}),self.api.commands)
