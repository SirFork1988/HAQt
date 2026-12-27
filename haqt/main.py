"""Launch HAQt. No configured server is implied or discovered without user choice."""
import argparse,sys
from PySide6.QtCore import QSettings,Qt
from PySide6.QtWidgets import QApplication,QDialog,QVBoxLayout,QLabel,QLineEdit,QCheckBox,QDialogButtonBox,QMessageBox
from .api import HAClient
from .model import normalize_url
from .ui import Window,STYLE
from .theme import from_palette,stylesheet
class Setup(QDialog):
 def __init__(self,ha='',ma=''):
  super().__init__();self.setWindowTitle('HAQt setup');self.setStyleSheet(stylesheet(from_palette(QApplication.palette())));self.resize(540,300)
  l=QVBoxLayout(self);l.addWidget(QLabel('Home Assistant server origin'))
  self.ha=QLineEdit(ha);self.ha.setPlaceholderText('https://home-assistant.example:8123');l.addWidget(self.ha)
  self.optional=QCheckBox('Enable the optional Music Assistant station');self.optional.setChecked(bool(ma));l.addWidget(self.optional)
  self.ma=QLineEdit(ma);self.ma.setPlaceholderText('https://music-assistant.example:8095');self.ma.setEnabled(bool(ma));self.optional.toggled.connect(self.ma.setEnabled);l.addWidget(self.ma)
  note=QLabel('Your server addresses remain local. HAQt opens the normal Home Assistant sign-in once, and stores the resulting session in the OS secure wallet when available. No server configuration is changed.');note.setWordWrap(True);l.addWidget(note)
  bb=QDialogButtonBox(QDialogButtonBox.StandardButton.Ok|QDialogButtonBox.StandardButton.Cancel);bb.accepted.connect(self.validate);bb.rejected.connect(self.reject);l.addWidget(bb)
 def validate(self):
  try:
   self.ha_url=normalize_url(self.ha.text());self.ma_url=normalize_url(self.ma.text()) if self.optional.isChecked() else ''
   if self.ma_url and not self.ma_url.startswith('https://'):raise ValueError('Music Assistant requires HTTPS for credential protection')
  except ValueError as e:QMessageBox.warning(self,'Check server',str(e));return
  if self.ha_url.startswith('http://'):
   if QMessageBox.warning(self,'Unencrypted server','HTTP is not encrypted. Only use it on a trusted local network. Continue?',QMessageBox.StandardButton.Yes|QMessageBox.StandardButton.No)!=QMessageBox.StandardButton.Yes:return
  self.accept()
def present_desktop(window,size=None,primary=None):
 """Maximize normal landscape launches; keep explicit sizes and portrait displays windowed."""
 if size:
  window.showNormal()
  try:
   width,height=map(int,size.lower().split('x'));window.resize(width,height)
  except (ValueError,TypeError):pass
  return
 screen=primary or window.screen()
 if screen and screen.availableGeometry().width()>=screen.availableGeometry().height():
  # The requested desktop is its conventional primary display, never an
  # unrelated secondary monitor restored from an old saved geometry.
  if primary is not None and hasattr(window,'setScreen'):window.setScreen(primary)
  window.showMaximized()
 else:window.showNormal()

def main():
 ap=argparse.ArgumentParser(description='HAQt native desktop')
 ap.add_argument("--verbose-diagnostics",action="store_true");ap.add_argument("--bug-report",action="store_true");ap.add_argument('--ha-url');ap.add_argument('--ma-url');ap.add_argument('--configure',action='store_true');ap.add_argument('--size',default=None);ap.add_argument('--check',action='store_true')
 args=ap.parse_args()
 if args.check:
  from .prereqs import main as check
  return check()
 app=QApplication(sys.argv[:1]);app.setApplicationName('HAQt');app.setOrganizationName('HAQt');app.setDesktopFileName('haqt')
 settings=QSettings('HAQt','Desktop')
 from .diagnostics import install
 diag=install(verbose=args.verbose_diagnostics or settings.value('diagnostics_verbose',False,type=bool));diag.capture_startup(app)
 app.aboutToQuit.connect(diag.close)
 if args.bug_report:
  from .report_dialog import report_dialog
  report_dialog(None,diag,verbose_changed=lambda v:settings.setValue('diagnostics_verbose',v));diag.close();return 0
 ha=args.ha_url or settings.value('home_assistant_origin','');ma=args.ma_url if args.ma_url is not None else settings.value('music_assistant_origin','')
 if args.configure or not ha:
  w=Setup(ha,ma)
  if w.exec()!=QDialog.DialogCode.Accepted:return 0
  ha,ma=w.ha_url,w.ma_url;settings.setValue('home_assistant_origin',ha);settings.setValue('music_assistant_origin',ma)
 else:
  try:
   ha=normalize_url(ha);ma=normalize_url(ma) if ma else ''
   if ma and not ma.startswith('https://'):raise ValueError('Music Assistant requires HTTPS')
  except ValueError as exc:QMessageBox.warning(None,'Invalid server',str(exc));return 2
 client=HAClient(ha);window=Window(client,music_server=ma or None,diagnostics=diag)
 if not args.size:
  g=settings.value('geometry')
  if g:window.restoreGeometry(g)
 present_desktop(window,args.size,app.primaryScreen());diag.capture_startup(app,window);client.start();app.aboutToQuit.connect(lambda:settings.setValue('geometry',window.saveGeometry()))
 return app.exec()
if __name__=='__main__':raise SystemExit(main())
