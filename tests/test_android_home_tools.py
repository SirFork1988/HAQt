import copy,unittest
from haqt_android.exporter import export_dashboard
from haqt_android.builder import validate_manifest
PATHS=['/history','/logbook','/energy','/map','/media-browser','/todo','/config']
DOC={'views':[{'cards':[{'type':'button','name':p[1:],'tap_action':{'action':'navigate','navigation_path':p}} for p in PATHS]}]}
class HomeTools(unittest.TestCase):
 def test_routes(self):
  m,r=export_dashboard(DOC,'Demo','org.example.demo');validate_manifest(m)
  a=[c['tap_action'] for c in m['dashboards'][0]['views'][0]['cards']]
  self.assertEqual([x['kind'] for x in a],['home-tool']*6+['web-page']);self.assertEqual(a[-1],{'kind':'web-page','path':'/config'});self.assertEqual(len(r['review_actions']),2);self.assertFalse(a[4]['enabled']);self.assertFalse(a[5]['enabled'])
  m,r=export_dashboard(DOC,'Demo','org.example.demo',approved=[x['review_id'] for x in r['review_actions']]);validate_manifest(m);a=m['dashboards'][0]['views'][0]['cards'][4]['tap_action'];self.assertTrue(a['enabled']);a['tool']='todo';self.assertRaises(ValueError,validate_manifest,m)
 def test_arbitrary_url_no_escape(self):
  m,r=export_dashboard({'views':[{'cards':[{'type':'button','tap_action':{'action':'navigate','navigation_path':'/config/anything'}},{'type':'button','tap_action':{'action':'navigate','navigation_path':'https://example.com'}}]}]},'Demo','org.example.demo');validate_manifest(m);self.assertFalse(any(c.get('tap_action',{}).get('kind')=='web-page' for c in m['dashboards'][0]['views'][0]['cards']))
