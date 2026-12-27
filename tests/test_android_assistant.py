import copy,json,unittest
from haqt_android.exporter import export_dashboard
from haqt_android.builder import validate_manifest
FORM={'action':'haqt-script-form','service':'script.demo','fields':[{'name':'query','kind':'text','label':'Query','required':True,'default':''},{'name':'preview_only','kind':'boolean','label':'Preview','required':False,'default':True},{'name':'mode','kind':'select','label':'Mode','required':False,'default':'add','choices':['add','next']}]}
DOC={'views':[{'path':'assistant','cards':[{'type':'button','name':'Preview','tap_action':{'action':'perform-action','perform_action':'script.demo','data':{'preview_only':True}}},{'type':'button','name':'Options','tap_action':FORM},{'type':'button','name':'Speak','tap_action':{'action':'assist','pipeline_id':'demo-pipeline','start_listening':True}},{'type':'button','name':'Settings','tap_action':{'action':'navigate','navigation_path':'/config'}},{'type':'assistant-insights','name':'Insights','task_entity':'ai_task.demo','entities':[{'entity':'light.demo','name':'Light'}]}]}]}
class AssistantTests(unittest.TestCase):
 def test_reviewed_controls(self):
  m,r=export_dashboard(DOC,'Demo','org.example.demo');validate_manifest(m);self.assertEqual(len(r['review_actions']),4);self.assertFalse(any(a['enabled'] for a in r['review_actions']))
  m,r=export_dashboard(DOC,'Demo','org.example.demo',approved=[a['review_id'] for a in r['review_actions']]);validate_manifest(m);v=m['dashboards'][0]['views'][0]['cards'];self.assertEqual([x.get('tap_action',{}).get('kind') for x in v[:4]],['script-args','script-form','assist','web-page']);self.assertTrue(v[4]['enabled'])
  for i,key,value in [(0,'data',{'preview_only':False}),(1,'fields',[]),(2,'pipeline','changed')]:
   bad=copy.deepcopy(m);bad['dashboards'][0]['views'][0]['cards'][i]['tap_action'][key]=value;self.assertRaises(ValueError,validate_manifest,bad)
 def test_no_arbitrary_parameters(self):
  for data in ({'entity_id':'light.demo'},{'token':'bad'},{'nested':{'x':1}},{'value':'{{ unsafe }}'}):
   m,r=export_dashboard({'views':[{'cards':[{'type':'button','tap_action':{'action':'perform-action','perform_action':'script.demo','data':data}}]}]},'Demo','org.example.demo');validate_manifest(m);self.assertEqual(r['review_actions'],[])
  bad=copy.deepcopy(FORM);bad['fields'][0]['name']='entity_id';m,r=export_dashboard({'views':[{'cards':[{'type':'button','tap_action':bad}]}]},'Demo','org.example.demo');self.assertEqual(r['review_actions'],[])
