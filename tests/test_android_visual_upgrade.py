import unittest
from haqt_android.exporter import export_dashboard, portable_appearance, portable_lighting_adapter
from haqt_android.builder import validate_manifest
from haqt.theme import normalize_theme

DOC={'title':'Example','views':[{'title':'Lights','cards':[{'type':'light','entity':'light.example'}]}]}
class VisualUpgrade(unittest.TestCase):
 def test_theme_geometry(self):
  t=normalize_theme({'haqt-layout-style':'segmented','haqt-secondary-color':'#88aaff','accent-color':'#cc8844'})
  self.assertEqual(t['layout_style'],'segmented'); self.assertEqual(t['secondary'],'#88aaff')
  m,_=export_dashboard(DOC,'Example','org.example.haqt',appearance=t)
  validate_manifest(m)
  self.assertEqual(m['appearance']['layout_style'],'segmented')
  for style in ('<style>','url(https://bad.invalid)','fake'):
   with self.assertRaises(ValueError):portable_appearance({'layout_style':style})
 def test_adapter_explicit_and_bounded(self):
  a={'contract':'haqt-static-v1','script':'script.fixture_override','entities':['light.example']}
  self.assertEqual(portable_lighting_adapter(a),a)
  m,_=export_dashboard(DOC,'Example','org.example.haqt',lighting_adapter=a)
  validate_manifest(m)
  for bad in ({**a,'script':'shell_command.example'},{**a,'entities':['switch.example']},{**a,'entities':['light.example','light.example']},{**a,'extra':'anything'}):
   with self.assertRaises(ValueError):portable_lighting_adapter(bad)
  m['lighting_adapter']['entities']=['light.not_exported']
  with self.assertRaises(ValueError):validate_manifest(m)
 def test_reviewed_room_controls(self):
  a={'contract':'haqt-static-v1','script':'script.fixture_override','entities':['light.example'],
     'room':{'dashboard':'dashboard-0','view':'view-0','apply_script':'script.room_override','return_script':'script.room_resume','state':'switch.room_static','selection':'input_text.room_selection','all_on_script':'script.room_on','all_off_script':'script.room_off'}}
  m,_=export_dashboard(DOC,'Example','org.example.haqt',lighting_adapter=a)
  validate_manifest(m)
  m['lighting_adapter']['room']['view']='not_exported'
  with self.assertRaises(ValueError):validate_manifest(m)
 def test_no_automatic_adapter(self):
  m,_=export_dashboard(DOC,'Example','org.example.haqt')
  self.assertNotIn('lighting_adapter',m)
