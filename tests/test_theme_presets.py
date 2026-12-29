import unittest,tempfile,json
from pathlib import Path
from PySide6.QtWidgets import QApplication
from haqt.theme_presets import load_presets, ThemeChooser
class TestPresets(unittest.TestCase):
 @classmethod
 def setUpClass(cls):cls.app=QApplication.instance() or QApplication([])
 def test_catalog_fallback_and_reject_bad(self):
  with tempfile.TemporaryDirectory() as d:
   p=Path(d)/'presets.json'
   self.assertIn('crimson-glass',load_presets(p))
   p.write_text(json.dumps([{'id':'oops','name':'Bad','background':'red; url(x)'}]))
   self.assertNotIn('oops',load_presets(p))
 def test_search_and_preview_cancel(self):
  d=ThemeChooser(load_presets(), 'crimson-glass')
  d.search.setText('Crimson')
  self.assertGreater(d.list.topLevelItemCount(),0)
  self.assertEqual(d.selected_id(),'crimson-glass');d.reject()
  self.assertEqual(d.result(),0)
