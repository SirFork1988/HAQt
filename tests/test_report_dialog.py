import sys,tempfile,unittest,os
from pathlib import Path
from unittest.mock import patch
os.environ.setdefault("QT_QPA_PLATFORM","offscreen")
sys.path.insert(0,str(Path(__file__).resolve().parents[1]))
from PySide6.QtWidgets import QApplication,QWidget,QMessageBox
try:
    from haqt.diagnostics import Diagnostics
    import haqt.report_dialog as report_module
except ImportError:
    from diagnostics import Diagnostics
    import report_dialog as report_module
ReportDialog=report_module.ReportDialog
class DialogTest(unittest.TestCase):
 @classmethod
 def setUpClass(cls):cls.app=QApplication.instance() or QApplication(["haqt-tests"])
 def setUp(self):
    self.tmp=tempfile.TemporaryDirectory();self.d=Diagnostics(log_dir=self.tmp.name)
    self.w=QWidget();self.w.resize(400,1280);self.w.setWindowTitle("Private bedroom light")
    self.r=ReportDialog(self.w,self.d,compatibility={"unsupported":{"custom:secret_card":7}})
 def tearDown(self):
    self.r.close();self.w.close();self.d.close();self.tmp.cleanup()
 def test_layout_success_report(self):
    body=self.r.body.toPlainText();self.assertIn('"width": 400',body)
    self.assertIn('"unsupported": 7',body);self.assertNotIn('secret_card',body)
    self.assertNotIn('Private bedroom',body)
 def test_cancel_no_browser(self):
    self.r.body.setPlainText("Some bug")
    with patch.object(report_module.QMessageBox,'question',return_value=QMessageBox.StandardButton.Cancel),patch.object(report_module.QDesktopServices,'openUrl') as openurl:
      self.r._send();openurl.assert_not_called()
 def test_send_review_and_consent(self):
    self.r.body.setPlainText("Color fails at 400x1280 on https://server-secret.local/ha (light.bedroom)")
    with patch.object(report_module.QMessageBox,'question',return_value=QMessageBox.StandardButton.Yes) as consent,patch.object(report_module.QDesktopServices,'openUrl',return_value=True) as opened:
      self.r._send()
      self.assertEqual(consent.call_count,1);self.assertEqual(opened.call_count,1)
      url=opened.call_args.args[0].toString()
      self.assertNotIn('server-secret',url);self.assertNotIn('light.bedroom',url)
      self.assertIn('github.com/SirFork1988/HAQt/issues/new',url)
      self.assertIn('redacted',self.r.body.toPlainText())
 def test_oversized_report_local_clipboard(self):
    self.r.body.setPlainText('X'*9000)
    with patch.object(report_module.QMessageBox,'question',return_value=QMessageBox.StandardButton.Yes),patch.object(report_module.QDesktopServices,'openUrl',return_value=True) as opened:
      self.r._send()
      url=opened.call_args.args[0].toString();self.assertNotIn('body=',url)
      self.assertEqual(self.app.clipboard().text(),'X'*9000)

 def test_qt_error_handler_omits_private_messages(self):
    from PySide6.QtCore import qWarning
    self.d.install_qt_handler()
    qWarning("OpenGL context invalid on private-device https://secret.invalid/path token=ghp_secret")
    body=self.d.make_report()
    self.assertIn('"cause": "context"',body)
    self.assertIn('"severity": "warning"',body)
    self.assertNotIn("private-device",body)
    self.assertNotIn("secret.invalid",body)
    self.assertNotIn("ghp_secret",body)
