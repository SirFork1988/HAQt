import unittest
from haqt.model import normalize_url,service_action,card_report,iter_view_cards,action_kind
class ModelTests(unittest.TestCase):
 def test_url(self):
  self.assertEqual(normalize_url("https://ha.example.invalid:8123/"),"https://ha.example.invalid:8123")
  self.assertEqual(normalize_url("http://localhost:8123"),"http://localhost:8123")
  for bad in ("file:///tmp/test","https://name:pass@example.invalid","https://example.invalid/x?token=x"):
   with self.assertRaises(ValueError):normalize_url(bad)
 def test_service_target(self):
  self.assertEqual(service_action({"action":"perform-action","perform_action":"light.turn_on","target":{"entity_id":"light.demo"},"data":{"brightness_pct":42}}),("light","turn_on",{"brightness_pct":42,"entity_id":"light.demo"}))
  self.assertEqual(service_action({"action":"call-service","service":"switch.turn_off","service_data":{"entity_id":"switch.demo"}}),("switch","turn_off",{"entity_id":"switch.demo"}))
 def test_no_auto_or_unknown(self):
  with self.assertRaises(ValueError):service_action({"action":"navigate","navigation_path":"/config"})
  self.assertEqual(action_kind({"action":"perform-action"}),"service")
 def test_recursive_report(self):
  views={"views":[{"path":"home","sections":[{"cards":[{"type":"grid","cards":[{"type":"button"},{"type":"custom:example"}]}]}]}]}
  a=card_report(views)
  self.assertEqual(a["supported"]["grid"],1);self.assertEqual(a["supported"]["button"],1);self.assertEqual(a["unsupported"],{"custom:example":1})
  self.assertTrue(iter_view_cards(views["views"][0]))
if __name__=="__main__":unittest.main()
