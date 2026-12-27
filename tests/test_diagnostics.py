import sys,tempfile,unittest,json,os
from pathlib import Path
sys.path.insert(0,str(Path(__file__).resolve().parents[1]))
try:
    from haqt.diagnostics import Diagnostics, compatibility_counts, sanitize_user_text, issue_url, MAX_ISSUE_URL
except ImportError:
    from diagnostics import Diagnostics, compatibility_counts, sanitize_user_text, issue_url, MAX_ISSUE_URL
class TestDiagnostics(unittest.TestCase):
 def setUp(self):
    self.tmp=tempfile.TemporaryDirectory()
    self.d=Diagnostics(log_dir=self.tmp.name,max_bytes=2048,backups=2,verbose=True)
 def tearDown(self):self.d.close();self.tmp.cleanup()
 def test_privacy_and_rotation(self):
    secrets=['https://private-host.example.invalid:8123/path?token=ghp_secret','light.private_lamp','Bedroom device','/home/example-user/private/file.py','eyJabcdefgh.eyJijklmnop.XYZabc123789','privateJSsource']
    for i in range(150):
      self.d.log_event('render',supported=14,unsupported=3,duration_ms=38,server=secrets[0],entity_id=secrets[1],device=secrets[2],path=secrets[3],token=secrets[4],source=secrets[5],message='|'.join(secrets))
    self.d.log_exception(RuntimeError(' '.join(secrets)),where='render')
    files=list(Path(self.tmp.name).glob('diagnostics.log*'))
    self.assertLessEqual(len(files),3)
    for file in files:
      self.assertLessEqual(file.stat().st_size,2048)
      if os.name=='posix':self.assertEqual(file.stat().st_mode & 0o077,0)
    report=self.d.make_report(compatibility={'supported':{'button':14},'unsupported':{'custom:Bedroom device':3}})
    stored='\n'.join(file.read_text() for file in files)+report
    for secret in secrets:self.assertNotIn(secret,stored)
    self.assertIn('RuntimeError',report);self.assertIn('"supported": 14',report)
 def test_compatibility_counts(self):
    counts=compatibility_counts({'supported':{'button':3,'entity':2},'unsupported':{'custom:myprivatecard':4},'bad_secret':'stuff'})
    self.assertEqual(counts['supported'],5);self.assertEqual(counts['unsupported'],4)
    self.assertNotIn('myprivatecard',json.dumps(counts))
 def test_verbose(self):
    self.d.set_verbose(False);self.d.log_event('layout',width=400,height=1280,detail=True)
    self.assertNotIn('"width": 400',self.d.make_report())
    self.d.set_verbose(True);self.d.log_event('layout',width=400,height=1280,detail=True)
    self.assertIn('"width": 400',self.d.make_report())
 def test_review_sanitizes_text(self):
    output=sanitize_user_text('Layout fails at 400x1280. https://myserver.example/path (light.secret_room) /home/user/file.py a@b.com Bearer abcdef123456789 JWT eyJabcdef.eyJabcdef.abcdefgh 192.168.1.123')
    for x in ('myserver','light.secret_room','/home/user','a@b.com','abcdef123456789','eyJabcdef','192.168.1.123'):self.assertNotIn(x,output)
    self.assertIn('400x1280',output)
 def test_issue_length(self):
    u,fallback=issue_url('Layout bug','App panel fails')
    self.assertFalse(fallback);self.assertTrue(u.startswith('https://github.com/SirFork1988/HAQt/issues/new?'));self.assertIn('title=',u)
    u,fallback=issue_url('Layout bug','X'*9000)
    self.assertTrue(fallback);self.assertLess(len(u),MAX_ISSUE_URL);self.assertNotIn('body=',u)
 def test_untrusted_event_types(self):
    class SecretException(Exception):pass
    self.d.log_event('light.secret_room',name='Bedroom',phase='private-host.local',count=4)
    self.d.log_exception(SecretException('private-secret'),where='private-host')
    r=self.d.make_report()
    self.assertNotIn('light.secret_room',r);self.assertNotIn('private-host',r);self.assertNotIn('SecretException',r)
 def test_hook_is_local_and_cleans_up(self):
    import threading
    old=sys.excepthook;old_thread=threading.excepthook
    self.d.install_hooks()
    self.assertIsNot(sys.excepthook,old)
    sys.excepthook(ValueError,ValueError('secret raw details'),None)
    self.assertIn('ValueError',self.d.make_report())
    self.assertNotIn('secret raw details',self.d.make_report())
    self.d.close();self.assertIs(sys.excepthook,old);self.assertIs(threading.excepthook,old_thread)

 def test_disk_reopen_and_tamper_filter(self):
    self.d.log_event("connection",status="failed",http_status=503)
    with self.d.path.open("a") as f:
      f.write(json.dumps({"event":"render","server":"http://secret.invalid","renderer":"custom:private_card","supported":7})+"\n")
    new=Diagnostics(log_dir=self.tmp.name)
    try:
      body=new.make_report()
      self.assertIn("503",body);self.assertIn('"supported": 7',body)
      self.assertNotIn("secret.invalid",body);self.assertNotIn("private_card",body)
    finally:new.close()
