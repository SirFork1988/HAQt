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
app=QApplication.instance() or QApplication([])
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
 def test_title_free_touch_navigation(self):
  self.w.resize(400,1280);QTest.qWait(180)
  self.assertFalse(any(x.text()=='HAQt' for x in self.w.centralWidget().findChildren(QLabel)))
  for widget in (self.w.dash,self.w.view,self.w.tools_button):self.assertGreaterEqual(widget.height(),56)
 def test_theme_preserves_controls(self):
  self.w.current_dashboard='authored';self.w.populate_views();self.w.rebuild()
  self.w.apply_theme({'primary':'#1266aa','background':'#101010','text':'#ffffee'},remember=False)
  self.assertIn('#1266aa',self.w.styleSheet());self.assertEqual(self.c.calls,[])
  self.assertTrue(any(x.text()=='Turn demo on' for x in self.w.body.findChildren(QPushButton)))
 def test_music_inherits_theme(self):
  from unittest.mock import patch
  from PySide6.QtWidgets import QWidget
  self.w.music_server='https://example.invalid'
  with patch('music_native.create_embedded',return_value=QWidget(self.w)):
   self.w.open_music()
  self.w.apply_theme({'primary':'#1266aa','font_size':16,'radius':3},remember=False)
  self.assertIn('#1266aa',self.w.music.styleSheet())
  self.assertIn('font-size:16px',self.w.styleSheet())
  self.assertIn('border-radius:3px',self.w.styleSheet())
  self.assertIn('font-size:12px',self.w.music.styleSheet())
  self.assertIn('border-radius:2px',self.w.music.styleSheet())
  self.assertTrue(self.w.music.isVisible());self.assertEqual(self.c.calls,[])
 def test_real_embedded_music_and_hamc(self):
  from unittest.mock import patch
  from music_native import create_embedded
  from music_native.test_ui import FakeApi
  api=FakeApi()
  # Keep the real widget and import path; only replace the remote API.
  def embedded(*args,**kwargs):
   return create_embedded(*args,**kwargs,api=api,auto_connect=False)
  self.w.music_server='https://example.invalid'
  with patch('music_native.create_embedded',side_effect=embedded):
   self.w.open_music()
   self.assertIsNotNone(self.w.music)
   self.assertIs(self.w.music.api,api)
   dialog=self.w.open_hamc()
   self.assertIsNotNone(dialog)
   self.assertTrue(dialog.isFullScreen())
   self.w.close_hamc()
  self.assertEqual(self.c.calls,[])
  self.assertFalse(any(c.startswith('players/cmd/') or c.endswith('play_media') for c,_ in api.commands))
 def test_failed_card_does_not_break_view(self):
  bad=self.w.card({'type':'gauge','entity':'sensor.example','min':'bad'})
  self.assertTrue(any('could not be displayed' in x.text() for x in bad.findChildren(QLabel)))
  self.assertEqual(self.c.calls,[])
 def test_light(self):
  p=NativeLight(self.w,'light.demo');p.color.setChecked(True);p.rgb.setText('#123456');p.b.setValue(35);p.apply()
  self.assertEqual(self.c.calls[-1],('light','turn_on',{'entity_id':'light.demo','brightness_pct':35,'rgb_color':[18,52,86]}))
 def test_no_service_when_disconnected(self):
  self.c.ready=False;self.w.call('light','turn_on',{'entity_id':'light.demo'});self.assertEqual(self.c.calls,[])
if __name__=='__main__':unittest.main()
