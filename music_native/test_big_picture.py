import os
os.environ.setdefault("QT_QPA_PLATFORM","offscreen")
import unittest
from PySide6.QtWidgets import QApplication
from PySide6.QtCore import Qt
from PySide6.QtTest import QTest
from .main import Main,PAGES
from .test_ui import FakeApi
from .big_picture import open_big_picture,BigPictureDialog
class BigPicture(unittest.TestCase):
 @classmethod
 def setUpClass(cls):cls.app=QApplication.instance() or QApplication([])
 def setUp(self):
    self.api=FakeApi();self.owner=Main(self.api,auto_connect=False);self.owner.show()
    self.owner.on_ready({"server_version":"test"});self.app.processEvents()
    self.commands=list(self.api.commands)
    self.w=open_big_picture(self.owner,fullscreen=False);self.app.processEvents()
 def tearDown(self):
    from shiboken6 import isValid
    if isValid(self.w):self.w.close()
    self.owner.close();self.app.processEvents()
 def test_open_no_connection_or_playback(self):
    self.assertIs(self.w.owner,self.owner)
    self.assertEqual(self.api.commands,self.commands)
    self.assertIs(open_big_picture(self.owner,fullscreen=False),self.w)
 def test_landscape_and_portrait(self):
    for width,height in [(1280,720),(1707,960),(400,1280),(320,1024)]:
      self.w.resize(width,height);self.app.processEvents()
      self.assertEqual((self.w.width(),self.w.height()),(width,height))
      self.assertTrue(self.w.exit_button.isVisible());self.assertGreaterEqual(self.w.exit_button.height(),44)
      self.assertEqual(self.w.hero_scroll.horizontalScrollBar().maximum(),0)
      self.assertGreater(self.w.art.width(),80)
      if width<600:self.assertEqual(self.w.hero_layout.direction().name,'TopToBottom')
      self.w.set_page('Library');self.app.processEvents()
      self.assertEqual(self.w.library_grid.horizontalScrollBar().maximum(),0)
      self.assertGreater(self.w.library_grid.viewport().height(),100)
      self.w.set_page('Queue');self.app.processEvents()
      self.assertEqual(self.w.queue_view.horizontalScrollBar().maximum(),0)
      self.w.set_page('Now Playing')
 def test_exact_transport_and_paging(self):
    self.w.transport["pause"].click()
    self.assertTrue(any(cmd.startswith("players/cmd/") for cmd,args in self.api.commands))
    self.w.set_page('Library');self.w.library_grid.setCurrentIndex(self.owner.library_model.index(0,0));self.app.processEvents()
    self.assertTrue(self.w.library_actions["playitem"].isEnabled())
    self.w.library_actions["enqueue"].click()
    self.assertIn(("player_queues/play_media",{"queue_id":"bed","media":"library://playlist/0","option":"add"}),self.api.commands)
    self.w.set_page('Queue');self.w.queue_view.setCurrentIndex(self.owner.queue_model.index(0,0));self.app.processEvents()
    self.assertTrue(self.w.queue_actions["queue_play"].isEnabled())
    self.w.queue_actions["queue_play"].click()
    self.assertTrue(any(cmd.endswith("play_index") for cmd,args in self.api.commands))
 def test_search_player_and_exit(self):
    self.w.set_page('Library');self.w.library_kind.setCurrentText("Search")
    self.w.library_search.setText("Mock");self.w.search_now();self.app.processEvents()
    self.assertEqual(self.owner.library_model.rowCount(),1)
    self.w.player.setCurrentIndex(self.w.player.findData("office"));self.app.processEvents();self.assertEqual(self.owner.player_id,"office")
    before=list(self.api.commands)
    QTest.keyClick(self.w.exit_button,Qt.Key.Key_Escape);self.app.processEvents()
    self.assertIsNone(getattr(self.owner,"_haqt_big_picture",None));self.assertTrue(self.owner.isVisible());self.assertEqual(before,self.api.commands)
 def test_sync_and_stale_slider(self):
    self.w.set_page('Now Playing')
    self.w.sync();self.assertEqual(self.w.volume.value(),40)
    self.assertEqual(self.api.commands,self.commands)
    self.w.volume.sliderPressed.emit();self.w.volume.setValue(60)
    self.w.player.setCurrentIndex(self.w.player.findData("office"));self.app.processEvents()
    before=list(self.api.commands);self.w.volume.sliderReleased.emit()
    self.assertEqual(before,self.api.commands)
 def test_focus_navigation(self):
    self.w.set_page('Now Playing');self.w.transport["previous"].setFocus();self.app.processEvents()
    QTest.keyClick(self.w.transport["previous"],Qt.Key.Key_Right);self.app.processEvents()
    self.assertIs(self.app.focusWidget(),self.w.transport["pause"])
