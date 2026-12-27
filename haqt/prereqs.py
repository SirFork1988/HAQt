"""Read-only prerequisite checks, no downloads, system changes or network."""
import importlib,sys,platform,json
def main():
 modules=['PySide6.QtCore','PySide6.QtWidgets','PySide6.QtNetwork','PySide6.QtWebSockets','requests','keyring']
 bad=[];result={}
 for m in modules:
  try:mod=importlib.import_module(m);result[m]='available'
  except ImportError:result[m]='missing';bad.append(m)
 try:importlib.import_module('PySide6.QtMultimedia');result['QtMultimedia (optional voice)']='available'
 except ImportError:result['QtMultimedia (optional voice)']='missing'
 print(json.dumps({'python':platform.python_version(),'platform':platform.system(),'modules':result,'ready':not bad and sys.version_info>=(3,11)},indent=2))
 return 0 if not bad and sys.version_info>=(3,11) else 1
if __name__=='__main__':raise SystemExit(main())
