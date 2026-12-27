import unittest
from haqt.inspector import inspect_card_source,resolve_same_origin,draft_adapter
class Inspector(unittest.TestCase):
 def test_literal_card(self):
  js="""customElements.define('my-card', MyCard); const title = 'Demo'; const s=hass.states['light.desk']; hass.callService('light','turn_on',{entity_id:'light.desk'}); hass.callWS({type:'call_service',domain:'switch',service:'toggle',service_data:{entity_id:'switch.demo'}});"""
  r=inspect_card_source(js,'custom:my-card')
  self.assertIn('my-card',r['definitions']);self.assertEqual(r['entities'],['light.desk','switch.demo'])
  self.assertIn({'domain':'light','service':'turn_on'},r['services'])
  d=draft_adapter(r)
  self.assertFalse(d['approved']);self.assertTrue(all(not a['enabled'] for a in d['actions']))
 def test_dynamic_not_executed_or_inferred(self):
  js="hass.callService(config.domain, config.service, config.service_data); alert('never run')"
  r=inspect_card_source(js,'custom:dynamic')
  self.assertEqual(r['services'],[]);self.assertTrue(r['dynamic_service_calls'])
 def test_endpoint_safety(self):
  self.assertEqual(resolve_same_origin('https://ha.example.invalid:8123','/local/card.js?v=1'),'https://ha.example.invalid:8123/local/card.js?v=1')
  for url in ('https://elsewhere.invalid/x.js','//elsewhere.invalid/x','file:///tmp/x','https://user:secret@ha.example.invalid:8123/local/x.js'):
   with self.assertRaises(ValueError):resolve_same_origin('https://ha.example.invalid:8123',url)
 def test_bounds(self):
  with self.assertRaises(ValueError):inspect_card_source('x'*4_000_001,'custom:big')
if __name__=='__main__':unittest.main()
