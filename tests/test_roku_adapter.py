import copy,unittest
from haqt_android.exporter import export_dashboard
from haqt_android.builder import validate_manifest
DOC={"title":"Demo","views":[{"path":"tv","title":"TV","cards":[{"type":"media-control","entity":"media_player.demo_tv"}]},{"path":"home","title":"Home","cards":[{"type":"light","entity":"light.demo"}]}]}
class RokuAdapterTest(unittest.TestCase):
 def base(self):
  m,_=export_dashboard(DOC,"Test","org.example.roku")
  m['roku_adapter']={'contract':'haqt-roku-v1','dashboard':m['dashboards'][0]['id'],'view':'tv','remote':'remote.demo_tv','media_player':'media_player.demo_tv'}
  return m
 def test_reviewed_manifest(self):
  m=self.base()
  self.assertEqual(validate_manifest(m),m)
 def test_export_with_adapter(self):
  m=self.base()
  result,_=export_dashboard(DOC,"Test","org.example.roku",roku_adapter=m['roku_adapter'])
  self.assertEqual(result['roku_adapter'],m['roku_adapter'])
  validate_manifest(result)
 def test_invalid_fields_and_targets_rejected(self):
  original=self.base()
  invalid=[{'contract':'unknown'}, {'remote':'script.run'}, {'media_player':'media_player.other'}, {'view':'home'}, {'view':'unknown'}, {'dashboard':'absent'}, {'arbitrary_service':'shell_command.exec'}, {'endpoint':'https://example.invalid'}, {'remote':['remote.demo_tv','remote.other']}, {'remote':'remote.*'}, {'media_player':'remote.demo'}]
  for patch in invalid:
   m=copy.deepcopy(original);m['roku_adapter'].update(patch)
   with self.subTest(patch=patch),self.assertRaises(ValueError):validate_manifest(m)
 def test_legacy_manifest_unchanged(self):
  m,_=export_dashboard(DOC,"Test","org.example.roku")
  self.assertNotIn('roku_adapter',m)
  validate_manifest(m)
if __name__=='__main__':unittest.main()
