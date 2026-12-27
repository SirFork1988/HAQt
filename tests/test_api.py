import unittest,os
os.environ.setdefault("QT_QPA_PLATFORM","offscreen")
from haqt.api import OAuthRequest,service_message,extract_state,HAClient
from PySide6.QtWidgets import QApplication
app=QApplication.instance() or QApplication([])
class API(unittest.TestCase):
 def test_no_action_disconnected(self):
  with self.assertRaises(ValueError):service_message(False,'light','turn_on',{'entity_id':'light.example'})
 def test_oauth_state_pkce(self):
  o=OAuthRequest('https://example.invalid',8765)
  self.assertIn('code_challenge_method=S256',o.url);self.assertNotIn(o.verifier,o.url)
  self.assertIsNone(o.accept('code=a&state=no'));self.assertEqual(o.accept('code=a&state='+o.state),'a')
 def test_state_event(self):
  self.assertEqual(extract_state({'event':{'data':{'entity_id':'light.example','new_state':{'state':'on'}}}}),('light.example',{'state':'on'}))
 def test_discovery(self):
  c=HAClient('https://example.invalid');calls=[]
  def req(v,callback=None,stream=None):calls.append(v)
  c.request=req
  c.discover_dashboards();self.assertIn({'type':'lovelace/config'},calls);self.assertIn({'type':'lovelace/dashboards/list'},calls)
  c.dashboard_list([{'url_path':'test-dash','title':'Demo'},{'url_path':'../bad'}],None)
  self.assertIn({'type':'lovelace/config','url_path':'test-dash'},calls)
  self.assertNotIn('../bad',c.dashboard_index)
if __name__=='__main__':unittest.main()
