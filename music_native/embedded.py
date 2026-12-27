"""Embed Music Assistant in the host's existing Qt Widgets application."""
from PySide6.QtCore import Qt
from PySide6.QtWidgets import QApplication
from .main import Main,STYLE
def create_embedded(parent=None,*,server=None,config_dir=None,api=None,auto_connect=True):
    """Return a QWidget-compatible panel. Server is an HTTPS origin, or None to prompt.
    config_dir is optional; default is the current user's private HAQt music directory.
    Call panel.shutdown() only when the host is exiting, not when switching tabs.
    """
    if QApplication.instance() is None:raise RuntimeError("Host must create QApplication first")
    panel=Main(api=api,auto_connect=auto_connect,parent=parent,server=server,config_dir=config_dir)
    panel.setWindowFlags(Qt.WindowType.Widget)
    panel.setMinimumSize(0,0);panel.setStyleSheet(STYLE)
    QApplication.instance().aboutToQuit.connect(panel.shutdown)
    return panel
