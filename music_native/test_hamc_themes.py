import os
os.environ.setdefault('QT_QPA_PLATFORM','offscreen')
import tempfile,unittest
from pathlib import Path
from PySide6.QtWidgets import QApplication
from PySide6.QtCore import QSettings
from .main import Main
from .test_ui import FakeApi
from .big_picture import open_big_picture,close_big_picture,HAMC_THEMES,theme_stylesheet

class Themes(unittest.TestCase):
 @classmethod
 def setUpClass(cls):cls.app=QApplication.instance() or QApplication([])
 def test_themes(self):
  with tempfile.TemporaryDirectory() as d:
   settings=QSettings(str(Path(d)/'hamc.ini'),QSettings.Format.IniFormat)
   api=FakeApi();owner=Main(api,auto_connect=False);owner.show();owner.on_ready({'server_version':'test'});self.app.processEvents()
   before=owner.styleSheet();applied=self.app.styleSheet();commands=list(api.commands)
   w=open_big_picture(owner,fullscreen=False,settings=settings);self.app.processEvents()
   self.assertEqual(len(HAMC_THEMES),12);self.assertIn('Crimson Glass',HAMC_THEMES)
   self.assertEqual(len(set(theme_stylesheet(k) for k in HAMC_THEMES)),12)
   self.assertTrue(w.theme_combo.isVisible());w.theme_combo.setCurrentText('Crimson Glass');self.app.processEvents()
   self.assertEqual(w.theme_name,'Crimson Glass');self.assertEqual(w.styleSheet(),theme_stylesheet('Crimson Glass'))
   self.assertEqual(owner.styleSheet(),before);self.assertEqual(self.app.styleSheet(),applied);self.assertEqual(api.commands,commands)
   close_big_picture(owner);self.app.processEvents();w=open_big_picture(owner,fullscreen=False,settings=settings);self.assertEqual(w.theme_name,'Crimson Glass')
   w.theme_combo.setCurrentText('Midnight Blue');self.assertEqual(settings.value('theme'),'Midnight Blue')
   close_big_picture(owner);owner.close();self.app.processEvents()
