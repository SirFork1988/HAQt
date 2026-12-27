import json,sys,unittest
from PySide6.QtCore import QObject,Signal
from PySide6.QtWidgets import QApplication,QPushButton,QLabel
from PySide6.QtTest import QTest
from haqt.ui import Window,NativeLight
from haqt.model import card_report
class Mock(QObject):
 state_changed=Signal(str);snapshot=Signal();connection=Signal(bool,str);configs_changed=Signal();error=Signal(str)
 def __init__(self):
  super().__init__();self.base='https://example.invalid';self.ready=True;self.calls=[];self.access=None;self.dashboard_index={'lovelace':{'title':'Overview'},'authored':{'title':'Authored'}}
  self.states={'light.demo':{'state':'on','attributes':{'friendly_name':'Demo light','brightness':128,'rgb_color':[255,80,30],'supported_color_modes':['rgb','color_temp'],'min_color_temp_kelvin':2200,'max_color_temp_kelvin':6500}},'switch.example':{'state':'off','attributes':{}},'input_number.level':{'state':'20','attributes':{'min':1,'max':100,'step':1}}}
  self.configs={'lovelace':{'views':[{'title':'Overview','strategy':{'type':'original-states'}}]},'authored':{'views':[{'title':'Demo panel','path':'demo','sections':[{'cards':[{'type':'grid','columns':2,'cards':[{'type':'button','name':'Turn demo on','tap_action':{'action':'perform-action','perform_action':'light.turn_on','target':{'entity_id':'light.demo'}}},{'type':'custom:unmapped-card','name':'Custom control'}]},{'type':'entities','entities':['light.demo','switch.example','input_number.level']}]}]}]}}
  self.config_errors={}
 def begin_login(self):pass
 def call(self,d,s,data,callback=None,return_response=False):
  self.calls.append((d,s,data))
  if callback:callback({},None)
 def request(self,*_a,**_kw):return 1
 def resources(self,cb):cb([{'url':'/local/card.js'}],None)
 def template(self,t,cb):cb('Mock template');return 2
 def unsubscribe(self,i):pass
 def close(self):pass
app=QApplication([])
class UI(unittest.TestCase):
 def setUp(self):
  self.c=Mock();self.w=Window(self.c);self.w.show();QTest.qWait(100)
 def tearDown(self):self.w.close();QTest.qWait(20)
 def test_generated_overview(self):
  labels=[x.text() for x in self.w.body.findChildren(QLabel)]
  self.assertTrue(any('Frontend strategy' in t for t in labels))
  r=card_report(self.c.configs['lovelace']);self.assertEqual(r['frontend_strategies'],{'original-states':1})
  self.assertEqual(self.c.calls,[])
 def test_authored_and_unsupported(self):
  self.w.current_dashboard='authored';self.w.populate_views();self.w.rebuild();QTest.qWait(20)
  b=next(x for x in self.w.body.findChildren(QPushButton) if x.text()=='Turn demo on');b.click()
  self.assertEqual(self.c.calls[-1],('light','turn_on',{'entity_id':'light.demo'}))
  self.assertTrue(any(x.text()=='Inspect custom card' for x in self.w.body.findChildren(QPushButton)))
  self.assertEqual(card_report(self.c.configs['authored'])['unsupported'],{'custom:unmapped-card':1})
 def test_portrait(self):
  self.w.current_dashboard='authored';self.w.populate_views()
  for width,height in [(240,480),(320,1024),(400,1280),(640,360),(1280,720),(2560,1080),(3840,2160)]:
   self.w.resize(width,height);self.w.rebuild();QTest.qWait(120)
   self.assertLessEqual(self.w.body.width(),self.w.scroll.viewport().width()+1)
   self.assertGreaterEqual(min(b.minimumHeight() for b in self.w.body.findChildren(QPushButton)),48)
 def test_theme_preserves_controls(self):
  self.w.current_dashboard='authored';self.w.populate_views();self.w.rebuild()
  self.w.apply_theme({'primary':'#1266aa','background':'#101010','text':'#ffffee'},remember=False)
  self.assertIn('#1266aa',self.w.styleSheet());self.assertEqual(self.c.calls,[])
  self.assertTrue(any(x.text()=='Turn demo on' for x in self.w.body.findChildren(QPushButton)))
 def test_light(self):
  p=NativeLight(self.w,'light.demo');p.color.setChecked(True);p.rgb.setText('#123456');p.b.setValue(35);p.apply()
  self.assertEqual(self.c.calls[-1],('light','turn_on',{'entity_id':'light.demo','brightness_pct':35,'rgb_color':[18,52,86]}))
 def test_no_service_when_disconnected(self):
  self.c.ready=False;self.w.call('light','turn_on',{'entity_id':'light.demo'});self.assertEqual(self.c.calls,[])
if __name__=='__main__':unittest.main()
