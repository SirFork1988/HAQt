import unittest
from PySide6.QtWidgets import QApplication
from PySide6.QtTest import QTest
from unittest.mock import patch
from haqt.home_tools import home_tool_route, energy_sources
from haqt.ui import Window
from tests.ui_check import Mock

class Fixture(Mock):
 def __init__(self):
  super().__init__();self.requests=[];self.mutations=[]
  self.states.update({
   "sensor.demo_energy":{"state":"12","attributes":{"friendly_name":"Demo energy","unit_of_measurement":"kWh"}},
   "media_player.demo":{"state":"idle","attributes":{"friendly_name":"Demo player","supported_features":131072|512}},
   "todo.demo":{"state":"1","attributes":{"friendly_name":"Demo list","supported_features":7}},
   "zone.demo":{"state":"0","attributes":{"friendly_name":"Demo zone","latitude":1.1,"longitude":2.2,"radius":100}},
   "device_tracker.demo":{"state":"home","attributes":{"friendly_name":"Demo tracker","latitude":1.2,"longitude":2.3}}})
 def request(self,msg,callback=None,stream=None):
  self.requests.append(msg);kind=msg.get("type")
  values={
   "history/history_during_period":{ "sensor.demo_energy":[{"s":"1","lu":1730000000},{"s":"2","lu":1730001000}]},
   "logbook/get_events":[{"when":1730001000,"name":"Demo","state":"on"}],
   "energy/get_prefs":{"energy_sources":[{"type":"grid","flow_from":[{"stat_energy_from":"sensor.demo_energy"}]}]},
   "recorder/get_statistics_metadata":[{"statistic_id":"sensor.demo_energy","unit_of_measurement":"kWh"}],
   "recorder/statistics_during_period":{"sensor.demo_energy":[{"change":1.5},{"change":2.5}]},
   "media_source/browse_media":{"title":"Media","children":[{"title":"Demo folder","media_content_id":"media-source://demo/folder","media_content_type":"directory","can_expand":True,"can_play":False}]},
   "media_player/browse_media":{"title":"Player","children":[{"title":"Sample","media_content_id":"media-source://demo/sample","media_content_type":"music","can_expand":False,"can_play":True}]}}
  if callback:callback(values.get(kind,{}),None)
  return len(self.requests)
 def call(self,d,s,data,callback=None,return_response=False):
  if (d,s)==("todo","get_items"):
   self.requests.append({"type":"call_service","domain":d,"service":s,"data":data,"return_response":return_response})
   if callback:callback({"response":{"todo.demo":{"items":[{"summary":"Sample task","uid":"sample-uid","status":"needs_action"}]}}},None)
  else:
   self.mutations.append((d,s,data))
   if callback:callback({},None)

app=QApplication.instance() or QApplication([])
class HomeTools(unittest.TestCase):
 def setUp(self):
  self.api=Fixture();self.w=Window(self.api);self.w.resize(320,1024);self.w.show();QTest.qWait(20)
 def tearDown(self):
  child=getattr(self.w,"_home_tools_dialog",None)
  if child is not None:child.close()
  self.w.close();QTest.qWait(20)
 def route(self,path):return self.w.open_view(path)
 def test_navigate_every_tool_without_browser(self):
  with patch("haqt.ui.QDesktopServices.openUrl") as external:
   d=self.route("/history/sensor.demo_energy");self.assertEqual(d.tool,"history");self.assertEqual(d.table.rowCount(),2)
   QTest.qWait(20);self.assertTrue(d.plot.points);self.assertEqual(self.api.requests[-1]["entity_ids"],["sensor.demo_energy"])
   d=self.route("/logbook/sensor.demo_energy");self.assertEqual(d.table.rowCount(),1)
   d=self.route("/energy");self.assertEqual(d.table.item(0,2).text(),"4")
   self.assertEqual(self.api.requests[-1]["statistic_ids"],["sensor.demo_energy"])
   d=self.route("/map");self.assertEqual(d.table.rowCount(),2);self.assertEqual(len(d.plot.points),2)
   d=self.route("/media-browser");self.assertEqual(d.table.rowCount(),1);d.table.selectRow(0);d.open_media()
   self.assertEqual(self.api.requests[-1]["media_content_id"],"media-source://demo/folder");d.back_media()
   d=self.route("/media-browser/media_player.demo");self.assertEqual(d.table.rowCount(),1)
   d.table.selectRow(0);self.assertEqual(self.api.mutations,[])
   d.confirm=lambda *a:False;d.play_media();self.assertEqual(self.api.mutations,[])
   d.confirm=lambda *a:True;d.play_media();self.assertEqual(self.api.mutations[-1],("media_player","play_media",{"entity_id":"media_player.demo","media_content_id":"media-source://demo/sample","media_content_type":"music"}))
   d=self.route("/todo/todo.demo");self.assertEqual(d.table.rowCount(),1);d.table.selectRow(0)
   self.assertTrue(self.api.requests[-1]["return_response"])
   d.confirm=lambda *a:True;d.todo_action("update_item")
   self.assertEqual(self.api.mutations[-1],("todo","update_item",{"entity_id":"todo.demo","item":"sample-uid","status":"completed"}))
   QTest.qWait(20);self.assertLessEqual(d.width(),320);self.assertFalse(external.called)
 def test_route_and_confirmation_bounds(self):
  self.assertIsNone(home_tool_route("https://outside.invalid/history","https://example.invalid"))
  self.assertIsNone(home_tool_route("/config","https://example.invalid"))
  self.assertEqual(home_tool_route("/media-browser/media_player.demo","https://example.invalid"),("media-browser","media_player.demo"))
  self.assertEqual(len(energy_sources({"energy_sources":[{"stat_consumption":f"sensor.e{i}"} for i in range(80)]})),16)
  d=self.route("/todo/todo.demo");d.table.selectRow(0);d.confirm=lambda *a:False;d.todo_action("remove_item");self.assertEqual(self.api.mutations,[])
  self.api.ready=False;d.todo_action("update_item");self.assertEqual(self.api.mutations,[])
