import copy,json,unittest
from haqt_android.exporter import export_dashboard,digest
from haqt_android.builder import validate_manifest
DOC={'dashboards':[{'id':'deck','title':'Controls','views':[{'path':'library','title':'Library','cards':[{'type':'custom:crelm-lcars-deck','title':'Library','groups':[{'id':'quick','label':'Quick picks','sections':[{'type':'button','name':'Pick 1','tap_action':{'action':'perform-action','perform_action':'script.example_scene'}},{'type':'button','name':'Next section','tap_action':{'action':'navigate','navigation_path':'/deck/library#status'}}]},{'id':'status','label':'Status','sections':[{'type':'entities','entities':[{'type':'simple-entity','entity':'light.example','name':'Fixture'}]},{'type':'custom:unknown','entity':'sensor.demo','source':'https://example.invalid/private','cards':[{'type':'button','entity':'light.example','tap_action':{'action':'perform-action','perform_action':'light.turn_on','target':{'entity_id':'light.example'}}}]}]}]}]}]}]}
class AdapterTests(unittest.TestCase):
 def test_deck_navigation_and_script_review(self):
  m,r=export_dashboard(DOC,'Demo','org.example.demo');validate_manifest(m)
  deck=m['dashboards'][0]['views'][0]['cards'][0];groups=deck['cards'];self.assertEqual(groups[0]['section_id'],'quick');self.assertEqual(groups[1]['section_id'],'status')
  pick,nav=groups[0]['cards'];self.assertEqual(pick['tap_action']['kind'],'script');self.assertFalse(pick['tap_action']['enabled']);self.assertEqual(nav['tap_action']['section'],'status');self.assertEqual(len(r['review_actions']),1)
  self.assertEqual(groups[1]['cards'][0]['entities'][0]['tap_action'],{'kind':'none'});self.assertEqual(groups[1]['cards'][1]['type'],'vertical-stack');self.assertNotIn('https://example.invalid',json.dumps(m))
  self.assertNotIn('light.turn_on',json.dumps(m))
  m,_=export_dashboard(DOC,'Demo','org.example.demo',approved=[pick['tap_action']['review_id']]);validate_manifest(m);self.assertTrue(m['dashboards'][0]['views'][0]['cards'][0]['cards'][0]['cards'][0]['tap_action']['enabled'])
  pick=m['dashboards'][0]['views'][0]['cards'][0]['cards'][0]['cards'][0];pick['tap_action']['service']='script.replaced';self.assertRaises(ValueError,validate_manifest,m)
 def test_no_dynamic_scripts_or_navigation(self):
  doc={'views':[{'cards':[{'type':'button','name':'Forbidden','tap_action':{'action':'perform-action','perform_action':'script.example','data':{'command':'shell'}}},{'type':'button','name':'Link','tap_action':{'action':'navigate','navigation_path':'https://example.invalid'}}]}]}
  m,r=export_dashboard(doc,'Demo','org.example.demo');validate_manifest(m);self.assertEqual(r['review_actions'],[]);self.assertTrue(all(c['type']=='notice' for c in m['dashboards'][0]['views'][0]['cards']))
 def test_status_and_rejected_fields(self):
  status={'type':'status','name':'Fixture','entities':[{'entity':'light.example','name':'Power'},{'entity':'light.example','name':'Effect','attribute':['effect']},{'entity':'sensor.renderer','name':'Current scene','attribute':['scene_labels','0'],'freshness':{'attribute':['timestamp'],'seconds':35},'membership':{'attribute':['fixtures'],'index':0}}]}
  m,r=export_dashboard({'views':[{'cards':[status]}]},'Demo','org.example.demo');validate_manifest(m);self.assertEqual(m['dashboards'][0]['views'][0]['cards'][0],status)
  bad=copy.deepcopy(m);bad['dashboards'][0]['views'][0]['cards'][0]['entities'][0]['attribute']=['secret'];self.assertRaises(ValueError,validate_manifest,bad)
