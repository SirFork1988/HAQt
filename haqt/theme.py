"""Bounded, portable visual tokens. No CSS, JavaScript, or external resources."""
import math,re
from PySide6.QtGui import QColor,QPalette
DEFAULT={'background':'#f4f6f8','card':'#ffffff','text':'#17212b','muted':'#53616d','primary':'#146ea8','accent':'#1f7a59','border':'#b9c4cd','control':'#ffffff','font_size':13,'radius':10,'font_family':'','secondary':'#7e9ac0','layout_style':'standard'}
DARK={'background':'#15191f','card':'#232a31','text':'#f0f3f5','muted':'#b8c3ce','primary':'#82c6ff','accent':'#8fe0b5','border':'#56636f','control':'#303a44'}
HA_KEYS={'primary-background-color':'background','card-background-color':'card','ha-card-background':'card','primary-text-color':'text','secondary-text-color':'muted','primary-color':'primary','accent-color':'accent','divider-color':'border','input-fill-color':'control','ha-card-border-radius':'radius','ha-font-family':'font_family','primary-font-family':'font_family','haqt-layout-style':'layout_style','haqt-secondary-color':'secondary'}
def color(value):
 if isinstance(value,str):
  match=re.fullmatch(r'rgb\(\s*(\d{1,3})\s*,\s*(\d{1,3})\s*,\s*(\d{1,3})\s*\)',value.strip(),re.I)
  if match:
   components=tuple(map(int,match.groups()))
   if max(components)<=255:return QColor(*components).name()
 if not isinstance(value,str) or len(value)>40 or not re.fullmatch(r'(?:#[a-fA-F0-9]{3}|#[a-fA-F0-9]{6}|[a-zA-Z]+)',value.strip()):raise ValueError('Only literal CSS color names or #RGB/#RRGGBB colors are supported')
 c=QColor(value.strip())
 if not c.isValid():raise ValueError('Invalid color')
 return c.name()
def normalize_theme(values=None,mode='light',base=None):
 if values is None:values={}
 if not isinstance(values,dict):raise ValueError('Theme must be a JSON object')
 out=dict(DEFAULT)
 if mode=='dark':out.update(DARK)
 if base:out.update(base)
 source=dict(values);modes=values.get('modes',{})
 if isinstance(modes,dict) and isinstance(modes.get(mode),dict):source.update(modes[mode])
 def resolve(value,seen=()):
  if isinstance(value,str):
   match=re.fullmatch(r'var\(--([a-zA-Z0-9_-]+)\)',value.strip())
   if match:
    key=match.group(1)
    if len(seen)>=8 or key in seen:raise ValueError('Circular theme variable')
    if key not in source:return None
    return resolve(source[key],seen+(key,))
  return value
 for key,value in source.items():
  key=HA_KEYS.get(key,key)
  if key not in out:continue
  value=resolve(value)
  if value is None:continue
  if key=='layout_style':
   if value not in ('standard','segmented'):raise ValueError('Invalid layout style')
   out[key]=value;continue
  if key=='font_family':
   if not isinstance(value,str):raise ValueError('Invalid font family')
   family=value.split(',')[0].strip().strip("'\"")
   if not re.fullmatch(r'[A-Za-z0-9 ._-]{0,100}',family):raise ValueError('Invalid font family')
   out[key]=family;continue
  if key in ('radius','font_size'):
   if isinstance(value,str):value=value.removesuffix('px')
   try:n=float(value)
   except (ValueError,TypeError):raise ValueError('Invalid theme size') from None
   if not math.isfinite(n):raise ValueError('Invalid theme size')
   out[key]=round(max(0,min(32,n))) if key=='radius' else round(max(10,min(24,n)))
  else:out[key]=color(value)
 return out
def from_palette(p):
 R=QPalette.ColorRole
 return normalize_theme({'background':p.color(R.Window).name(),'card':p.color(R.Base).name(),'text':p.color(R.WindowText).name(),'muted':p.color(R.PlaceholderText).name(),'primary':p.color(R.Highlight).name(),'accent':p.color(R.Highlight).name(),'border':p.color(R.Mid).name(),'control':p.color(R.Button).name()})
def contrast(c):
 c=QColor(c)
 def lin(v):return v/12.92 if v<=.04045 else ((v+.055)/1.055)**2.4
 lum=sum(w*lin(v) for w,v in zip((.2126,.7152,.0722),(c.redF(),c.greenF(),c.blueF())))
 return '#111111' if lum>.179 else '#ffffff'
def palette_for_theme(t):
 p=QPalette();R=QPalette.ColorRole
 for role,key in ((R.Window,'background'),(R.Base,'card'),(R.AlternateBase,'control'),(R.WindowText,'text'),(R.Text,'text'),(R.Button,'control'),(R.ButtonText,'text'),(R.PlaceholderText,'muted'),(R.Highlight,'primary'),(R.Mid,'border'),(R.ToolTipBase,'card'),(R.ToolTipText,'text'),(R.Link,'accent')):
  p.setColor(role,QColor(t[key]))
 p.setColor(R.HighlightedText,QColor(contrast(t['primary'])))
 return p
def column_count(width,minimum=220):
 return max(1,(int(width)-32)//max(1,int(minimum)+12))
def compact_music_style(css):
    """Station-local logical scaling, not QApplication or OS/compositor DPI."""
    import re
    def pixels(match):
        number=float(match.group(1));scaled=round(number*.75)
        if number>0:scaled=max(1,scaled)
        elif number<0:scaled=min(-1,scaled)
        return str(scaled)+"px"
    css=re.sub(r"(-?\d+(?:\.\d+)?)px",pixels,css)
    css=re.sub(r"font-size:(\s*)([0-9]+)px",lambda m:"font-size:"+m[1]+str(max(10,int(m[2])))+"px",css)
    return css+"""
QMainWindow[maPortrait="true"] QWidget {font-size:12px;}
QMainWindow[maPortrait="true"] QLabel#brand,
QMainWindow[maPortrait="true"] QLabel#section {font-size:18px;}
QMainWindow[maPortrait="true"] QLabel#track {font-size:14px;}
QMainWindow[maPortrait="true"] QLabel#meta,
QMainWindow[maPortrait="true"] QLabel#caps {font-size:11px;}
QMainWindow[maPortrait="true"] QPushButton,
QMainWindow[maPortrait="true"] QComboBox {min-height:48px;}
"""

def stylesheet(t,media=False):
 b,c,tx,m,p,a,br,ctrl=(t[k] for k in ('background','card','text','muted','primary','accent','border','control'))
 r=t['radius'];fs=t['font_size'];pt=contrast(p);at=contrast(a);bh=24 if media else 36;ih=24 if media else 38;pad=6 if media else 8;font='font-family:'+chr(34)+t['font_family']+chr(34)+';' if t.get('font_family') else ''
 decorative=f'QFrame#panel,QFrame#side{{border-left:5px solid {p};}} QPushButton#primary{{border-top-right-radius:{max(r,22)}px;border-bottom-right-radius:{max(r,22)}px;}}' if t.get('layout_style')=='segmented' else ''
 css=f"""
 {decorative}
 QWidget{{background:{b};color:{tx};font-size:{fs}px;{font}}}
 QMainWindow,QScrollArea{{background:{b};border:0;}}
 QLabel{{background:transparent;}} QLabel#title,QLabel#brand,QLabel#section{{font-size:{fs+11}px;font-weight:700;color:{tx};}}
 QLabel#small,QLabel#meta,QLabel#caps{{color:{m};font-size:{max(10,fs-1)}px;}} QLabel#heading,QLabel#track{{font-size:{fs+3}px;color:{tx};font-weight:700;}} QLabel#state{{color:{tx};font-weight:700;}}
 QPushButton,QToolButton{{background:{ctrl};color:{tx};border:1px solid {br};border-radius:{r}px;padding:{pad}px;font-weight:600;min-height:{bh}px;}}
 QPushButton:hover,QToolButton:hover{{border:2px solid {p};}}
 QPushButton:disabled,QToolButton:disabled{{background:{b};color:{m};border:1px solid {br};}}
 QPushButton[amber="true"],QPushButton#primary{{background:{a};color:{at};border:1px solid {a};}}
 QPushButton[blue="true"],QPushButton[active="true"],QPushButton:checked{{background:{p};color:{pt};border:1px solid {p};}}
 QFrame#panel,QFrame#side,QFrame#bar{{background:{c};border:1px solid {br};border-radius:{r}px;}}
 QComboBox,QLineEdit,QDoubleSpinBox,QTimeEdit,QDateTimeEdit{{background:{ctrl};color:{tx};border:1px solid {br};border-radius:{max(2,r//2)}px;min-height:{ih}px;padding:5px;}}
 QComboBox QAbstractItemView,QListWidget,QTableView,QTextBrowser,QTextEdit{{background:{c};color:{tx};border:1px solid {br};selection-background-color:{p};selection-color:{pt};}}
 QHeaderView::section{{background:{ctrl};color:{tx};border:1px solid {br};padding:5px;}}
 QSlider::groove:horizontal{{height:8px;background:{br};border-radius:4px;}} QSlider::sub-page:horizontal{{background:{p};border-radius:4px;}}
 QSlider::handle:horizontal{{background:{a};border:1px solid {br};height:26px;width:26px;border-radius:13px;margin:-9px 0;}}
 QScrollBar:vertical{{width:12px;background:{b};}} QScrollBar::handle:vertical{{background:{br};border-radius:6px;}} QScrollBar::add-line:vertical,QScrollBar::sub-line:vertical{{height:0;}}
 QMenu{{background:{c};color:{tx};border:1px solid {br};}} QMenu::item:selected{{background:{p};color:{pt};}} QMenu::item:disabled{{color:{m};}}
 QTreeWidget{{background:{c};border:1px solid {br};selection-background-color:{p};selection-color:{pt};}}
 QPushButton[touchNav="true"],QToolButton[touchNav="true"],QComboBox[touchNav="true"]{{min-height:48px;}}
 QRadioButton{{min-height:48px;}} QTabBar::tab{{padding:8px;background:{ctrl};}} QTabBar::tab:selected{{background:{p};color:{pt};}}
 """
 return compact_music_style(css) if media else css
