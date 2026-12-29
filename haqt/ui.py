"""Native Qt Widgets renderer. All actions are explicit and mapped by card type."""
import json,math,threading,hashlib,time
from urllib.parse import urljoin
from PySide6.QtCore import Qt,QTimer,Signal,QUrl,QSize,QRect,QTime,QDateTime,QSettings,QEvent
from PySide6.QtGui import QColor,QPainter,QDesktopServices
from PySide6.QtWidgets import (QMainWindow,QWidget,QVBoxLayout,QHBoxLayout,QGridLayout,QLabel,QPushButton,QComboBox,QScrollArea,QFrame,QDialog,QSlider,QRadioButton,QButtonGroup,QLineEdit,QDoubleSpinBox,QTimeEdit,QDateTimeEdit,QTextBrowser,QMessageBox,QSizePolicy,QToolButton,QInputDialog,QFileDialog,QProgressBar,QStylePainter,QStyleOptionButton,QStyle,QGroupBox,QTextEdit,QScroller)
from .model import *
from .inspector import inspect_card_source,draft_adapter,fetch_resource
from .theme import normalize_theme,from_palette,stylesheet,column_count,contrast,palette_for_theme
from .theme_presets import load_presets,ThemeChooser,builtin_choices
from PySide6.QtWidgets import QApplication,QBoxLayout,QMenu
STYLE=stylesheet(normalize_theme())
def label(text='',kind=None):
 w=QLabel(str(text));w.setTextFormat(Qt.TextFormat.PlainText);w.setWordWrap(True)
 if kind:w.setObjectName(kind)
 return w
def col(m=0):
 w=QWidget();l=QVBoxLayout(w);l.setContentsMargins(m,m,m,m);l.setSpacing(7);return w,l
def panel(title=None):
 w=QFrame();w.setObjectName('panel');l=QVBoxLayout(w);l.setContentsMargins(10,10,10,10);l.setSpacing(6)
 if title:l.addWidget(label(title,'heading'))
 return w,l
class Band(QWidget):
 def __init__(self,parent=None):super().__init__(parent);self.setFixedHeight(2);self.setSizePolicy(QSizePolicy.Policy.Expanding,QSizePolicy.Policy.Fixed)
 def paintEvent(self,_):
  p=QPainter(self);p.fillRect(self.rect(),self.palette().color(self.palette().ColorRole.Mid))
class WrapButton(QPushButton):
 def minimumSizeHint(self):return QSize(65,max(48,super().minimumSizeHint().height()))
 def sizeHint(self):
  b=super().sizeHint();return QSize(min(235,b.width()),max(50,b.height()))
 def hasHeightForWidth(self):return True
 def heightForWidth(self,w):return max(self.minimumHeight(),self.fontMetrics().boundingRect(QRect(0,0,max(1,w-22),200),int(Qt.TextFlag.TextWordWrap),self.text()).height()+18)
 def paintEvent(self,e):
  opt=QStyleOptionButton();self.initStyleOption(opt);opt.text='';p=QStylePainter(self);p.drawControl(QStyle.ControlElement.CE_PushButton,opt);theme=getattr(self.window(),'visual_theme',None) or from_palette(self.palette());role='muted' if not self.isEnabled() else 'text';ink=theme[role]
  if self.isEnabled() and (self.property('active') or self.property('blue')):ink=contrast(theme['primary'])
  elif self.isEnabled() and self.property('amber'):ink=contrast(theme['accent'])
  p.setPen(QColor(ink));p.drawText(self.rect().adjusted(10,4,-10,-4),int(Qt.AlignmentFlag.AlignCenter|Qt.TextFlag.TextWordWrap),self.text())
def button(text,fn=None,accent=None):
 w=WrapButton(str(text));w.setMinimumHeight(48);w.setSizePolicy(QSizePolicy.Policy.Expanding,QSizePolicy.Policy.Preferred)
 if accent:w.setProperty(accent,True)
 if fn:w.clicked.connect(lambda _:fn())
 return w
def set_active(w,active):
 if w.property('active')!=active:w.setProperty('active',active);w.style().unpolish(w);w.style().polish(w)
def a(st):return st.get('attributes') or {}
def state(st):return str(st.get('state','unknown'))
def available(st):return state(st) not in ('unknown','unavailable')
class NativeLight(QDialog):
 def __init__(self,parent,e):
  super().__init__(parent);self.owner=parent;self.e=e;self.setWindowTitle(parent.friendly(e));self.setModal(True);self.resize(min(460,max(220,parent.width()-20)),min(720,max(280,parent.height()-30)))
  outer=QVBoxLayout(self);sc=QScrollArea();sc.setWidgetResizable(True);w,l=col(12);sc.setWidget(w);outer.addWidget(sc)
  attrs=a(parent.st(e));supported=attrs.get('supported_color_modes',[]) or []
  l.addWidget(label(parent.friendly(e).upper(),'heading'));l.addWidget(Band())
  self.rgb=QLineEdit('#FFFFFF');rgb=attrs.get('rgb_color')
  if isinstance(rgb,list) and len(rgb)==3:self.rgb.setText(QColor(*rgb).name())
  self.temp=QRadioButton('White temperature');self.color=QRadioButton('RGB color');self.normal=QRadioButton('Brightness / power only');mode=attrs.get('color_mode')
  group=QButtonGroup(self);[group.addButton(x) for x in (self.normal,self.color,self.temp)]
  self.color.setEnabled(any(x in supported for x in ('rgb','rgbw','rgbww','hs','xy')));self.temp.setEnabled('color_temp' in supported)
  l.addWidget(self.normal);l.addWidget(self.color);l.addWidget(self.rgb)
  hue=QSlider(Qt.Orientation.Horizontal);hue.setRange(0,359);hue.setValue(max(0,QColor(self.rgb.text()).hue()));hue.setMinimumHeight(48);hue.setStyleSheet('QSlider::groove:horizontal,QSlider::sub-page:horizontal{background:qlineargradient(x1:0,y1:0,x2:1,y2:0,stop:0 red,stop:.167 yellow,stop:.333 lime,stop:.5 cyan,stop:.667 blue,stop:.833 magenta,stop:1 red);height:14px;border-radius:7px;}')
  hue.valueChanged.connect(lambda h:self.rgb.setText(QColor.fromHsv(h,255,255).name()));l.addWidget(hue)
  l.addWidget(self.temp);self.k=QDoubleSpinBox();lo=int(attrs.get('min_color_temp_kelvin',2000));hi=int(attrs.get('max_color_temp_kelvin',9000));self.k.setDecimals(0);self.k.setRange(lo,hi);self.k.setSingleStep(100);self.k.setValue(int(attrs.get('color_temp_kelvin') or (lo+hi)//2));self.k.setSuffix(' K');l.addWidget(self.k)
  self.normal.setChecked(True)
  if mode=='color_temp' and self.temp.isEnabled():self.temp.setChecked(True)
  elif mode in ('rgb','rgbw','rgbww','hs','xy') and self.color.isEnabled():self.color.setChecked(True)
  l.addWidget(label('Brightness','small'));self.b=QSlider(Qt.Orientation.Horizontal);self.b.setMinimumHeight(48);self.b.setRange(1,100)
  self.b.setValue(max(1,round((attrs.get('brightness') or 255)*100/255)));l.addWidget(self.b)
  self.blabel=label(f'{self.b.value()}%','state');l.addWidget(self.blabel);self.b.valueChanged.connect(lambda v:self.blabel.setText(f'{v}%'))
  self.fx=QComboBox();self.fx.addItem('No effect change',None)
  for item in attrs.get('effect_list',[]) or []:self.fx.addItem(str(item),item)
  if self.fx.count()>1:l.addWidget(label('Effect','small'));l.addWidget(self.fx)
  self.msg=label('','small');l.addWidget(self.msg)
  l.addWidget(button('Apply',self.apply,'amber'));l.addWidget(button('Turn off',lambda:self.run('turn_off',{'entity_id':e})));l.addWidget(button('Close',self.reject))
 def apply(self):
  data={'entity_id':self.e}
  if any(x!='onoff' for x in a(self.owner.st(self.e)).get('supported_color_modes',[])):data['brightness_pct']=self.b.value()
  if self.color.isChecked():
   c=QColor(self.rgb.text())
   if not c.isValid():self.msg.setText('Invalid RGB color');return
   data['rgb_color']=[c.red(),c.green(),c.blue()]
  elif self.temp.isChecked():data['color_temp_kelvin']=int(self.k.value())
  if self.fx.currentData() is not None:data['effect']=self.fx.currentData()
  self.run('turn_on',data)
 def run(self,service,data):
  def done(_,error):
   if error:self.msg.setText(error)
   else:self.accept()
  self.owner.call('light',service,data,done)
class InspectorDialog(QDialog):
 result=Signal(object)
 def __init__(self,host,card_type=None):
  super().__init__(host);self.host=host;self.card_type=card_type or 'custom:unknown';self.report=None;self.setWindowTitle('HAQt Custom Card Inspector');self.resize(620,650)
  l=QVBoxLayout(self);l.addWidget(label('STATIC CUSTOM CARD INSPECTOR','heading'))
  l.addWidget(label('Read only, same-origin JavaScript. This never executes card code or automatically enables inferred actions. Select the resource associated with the custom card.','small'))
  self.kind=QLineEdit(self.card_type);l.addWidget(self.kind);self.url=QComboBox();self.url.setEditable(True);l.addWidget(self.url)
  self.out=QTextEdit();self.out.setReadOnly(True);l.addWidget(self.out,1)
  self.inspect_btn=button('Inspect selected resource',self.inspect,'amber');l.addWidget(self.inspect_btn)
  self.use=button('Use detected entities as a read-only native adapter',self.apply_readonly,'blue');self.use.setEnabled(False);l.addWidget(self.use)
  self.review=button('Review a detected command as a native button',self.review_action,'blue');self.review.setEnabled(False);l.addWidget(self.review)
  self.save=button('Export unapproved adapter draft',self.export);self.save.setEnabled(False);l.addWidget(self.save)
  l.addWidget(button('Close',self.reject))
  self.result.connect(self.finished_result);host.client.resources(self.resources)
 def resources(self,result,error):
  if isinstance(result,list):
   for item in result:
    if isinstance(item,dict) and isinstance(item.get('url'),str):self.url.addItem(item['url'])
   tag=self.card_type.removeprefix('custom:')
   q=next((i for i in range(self.url.count()) if tag.lower() in self.url.itemText(i).lower()),None)
   if q is not None:self.url.setCurrentIndex(q)
  if error:self.out.setPlainText('Resource registry not available. Enter a same-origin JavaScript resource URL manually.')
 def inspect(self):
  resource=self.url.currentText();kind=self.kind.text();base=self.host.client.base;token=self.host.client.access
  self.inspect_btn.setEnabled(False);self.out.setPlainText('Reading resource…')
  def job():
   try:self.result.emit(inspect_card_source(fetch_resource(base,resource,token),kind))
   except Exception as e:self.result.emit({'error':str(e)[:250]})
  threading.Thread(target=job,daemon=True).start()
 def finished_result(self,result):
  self.inspect_btn.setEnabled(True)
  if 'error' in result:self.out.setPlainText(result['error']);return
  self.report=result;self.out.setPlainText(json.dumps(result,indent=2));self.save.setEnabled(True);self.use.setEnabled(bool(result['entities']));self.review.setEnabled(bool(result['services']))
 def apply_readonly(self):
  if not self.report:return
  result=QMessageBox.question(self,'Review native adapter','Use only the displayed entity IDs as read-only controls for this custom card type? Inferred commands remain disabled.')
  if result==QMessageBox.StandardButton.Yes:
   adapter=self.host.adapters.setdefault(self.report['card_type'],{'entities':[],'actions':[]})
   adapter['entities']=self.report['entities'];adapter['source_sha256']=self.report['source_sha256'];self.host.save_adapters()
   self.host.rebuild();self.accept()
 def review_action(self):
  if not self.report:return
  choices=[x['domain']+'.'+x['service'] for x in self.report['services']]
  chosen,ok=QInputDialog.getItem(self,'Choose literal service','Detected service:',choices,0,False)
  if not ok:return
  entity,ok=QInputDialog.getText(self,'Review target','Exact target entity ID (required):',text=(self.report['entities'] or [''])[0])
  if not ok or not accessible_entity(entity):return
  raw,ok=QInputDialog.getMultiLineText(self,'Review data','Additional service data (JSON object; explicitly review it):','{}')
  if not ok:return
  try:
   data=json.loads(raw)
   if not isinstance(data,dict) or any(k in data for k in ('entity_id','area_id','device_id','floor_id','label_id')):raise ValueError('Target must be supplied separately')
  except (ValueError,TypeError):QMessageBox.warning(self,'Review required','Enter a JSON object without embedded target parameters.');return
  domain,service=chosen.split('.',1);payload=dict(data,entity_id=entity)
  summary=f'''{domain}.{service} → {entity}
{json.dumps(data,indent=2)}
This creates a reviewed button only. It does not run the command. Each later use asks for confirmation.'''
  if QMessageBox.question(self,'Review adapter action',summary)!=QMessageBox.StandardButton.Yes:return
  adapter=self.host.adapters.setdefault(self.report['card_type'],{'entities':[],'actions':[]});adapter['source_sha256']=self.report['source_sha256'];adapter.setdefault('actions',[]).append({'domain':domain,'service':service,'data':payload})
  self.host.save_adapters();self.host.rebuild();self.accept()
 def export(self):
  if not self.report:return
  file,_=QFileDialog.getSaveFileName(self,'Export unapproved adapter','haqt-adapter-draft.json','JSON (*.json)')
  if file:
   from pathlib import Path
   Path(file).write_text(json.dumps(draft_adapter(self.report),indent=2))
class Window(QMainWindow):
 def __init__(self,client,music_server=None,diagnostics=None):
  super().__init__();self.diag=diagnostics;self.client=client;self.music_server=music_server;self.music=None;self.settings=QSettings('HAQt','Adapters');self.adapter_key=hashlib.sha256(client.base.encode()).hexdigest();self.adapters={}
  try:self.adapters=json.loads(str(self.settings.value(self.adapter_key,'{}')))
  except (ValueError,TypeError):pass
  self.current_dashboard=None;self.current_view=0;self.bindings={};self.mutating=[];self.templates=[];self.pending=set();self.narrow=False;self.rendering=False
  self.setWindowTitle('HAQt · Native dashboard');self.resize(1120,720);self.setMinimumSize(220,300)
  self.appearance_settings=QSettings('HAQt','Appearance');self.system_theme=from_palette(QApplication.palette());self.visual_theme=self.system_theme;self.server_themes={};self.server_defaults={};self.theme_requested=False;self.layout_columns=1;self.follow_server_theme=str(self.appearance_settings.value('source','home-assistant'))=='home-assistant';self.presets=load_presets();self.preset_id=str(self.appearance_settings.value('preset_id',''));self.preset_id='lcars-console' if self.preset_id=='lcars' else self.preset_id
  try:
   saved=json.loads(str(self.appearance_settings.value('palette','{}')))
   self.visual_theme=normalize_theme(saved,base=self.system_theme)
  except (TypeError,ValueError):pass
  if str(self.appearance_settings.value('source','home-assistant'))=='preset' and self.preset_id in self.presets:self.visual_theme=self.presets[self.preset_id]['theme']
  if str(self.appearance_settings.value('source','home-assistant'))=='built-in' and self.preset_id in builtin_choices():self.visual_theme=builtin_choices()[self.preset_id]['theme']
  self.setPalette(palette_for_theme(self.visual_theme));self.setStyleSheet(stylesheet(self.visual_theme))
  root,layout=col(8);self.setCentralWidget(root);self.root_layout=layout
  top=QHBoxLayout();self.top_row=top;self.status=label('Connecting…','small');top.addWidget(self.status,1)
  self.login=button('Sign in',client.begin_login,'amber');self.login.setProperty('touchNav',True);top.addWidget(self.login);layout.addLayout(top);layout.addWidget(Band())
  nav=QHBoxLayout();self.nav_row=nav;self.dash=QComboBox();self.view=QComboBox();self.dash.setSizeAdjustPolicy(QComboBox.SizeAdjustPolicy.AdjustToMinimumContentsLengthWithIcon);self.dash.setMinimumContentsLength(5);self.view.setMinimumContentsLength(4)
  for combo in (self.dash,self.view):combo.setProperty('touchNav',True);combo.setMinimumHeight(56)
  nav.addWidget(self.dash,1);nav.addWidget(self.view,1);layout.addLayout(nav);self.dash.activated.connect(self.pick_dashboard);self.view.activated.connect(self.pick_view)
  actions=QHBoxLayout();self.actions_row=actions
  self.tools_button=QToolButton();self.tools_button.setText('Tools & appearance');self.tools_button.setProperty('touchNav',True);self.tools_button.setMinimumHeight(56);self.tools_button.setSizePolicy(QSizePolicy.Policy.Expanding,QSizePolicy.Policy.Preferred);self.tools_button.setPopupMode(QToolButton.ToolButtonPopupMode.InstantPopup)
  menu=QMenu(self.tools_button);menu.addAction('Appearance',self.appearance);menu.addAction('Diagnostics / Send Bug Report',self.bug_report);menu.addAction('Export Android dashboard',self.export_android);menu.addAction('Compatibility',self.compat);menu.addAction('Inspect custom',lambda:InspectorDialog(self).exec());menu.addAction('Open original web view',self.open_view)
  from .home_tools import TOOLS
  home_menu=menu.addMenu('Home Tools')
  for key,title in TOOLS.items():home_menu.addAction(title,lambda _checked=False,k=key:self.open_home_tool(k))
  self.tools_button.setMenu(menu);self.tools_menu=menu;actions.addWidget(self.tools_button,1)
  if music_server:
   for w in (button('Music Assistant',self.open_music,'amber'),button('HAMC',self.open_hamc,'amber')):
    w.setProperty('touchNav',True);w.setMinimumHeight(56);actions.addWidget(w,1)
  layout.addLayout(actions);self.notice=label('','small');self.notice.hide();layout.addWidget(self.notice)
  self.scroll=QScrollArea();self.scroll.setWidgetResizable(True);self.scroll.viewport().installEventFilter(self);self.scroll.setHorizontalScrollBarPolicy(Qt.ScrollBarPolicy.ScrollBarAlwaysOff);QScroller.grabGesture(self.scroll.viewport(),QScroller.ScrollerGestureType.TouchGesture);layout.addWidget(self.scroll,1);layout.addWidget(Band())
  self.update_timer=QTimer(self);self.update_timer.setSingleShot(True);self.update_timer.timeout.connect(self.flush);self.reflow_timer=QTimer(self);self.reflow_timer.setSingleShot(True);self.reflow_timer.timeout.connect(self.reflow)
  client.connection.connect(self.on_connection);client.snapshot.connect(self.refresh);client.configs_changed.connect(self.configs_changed);client.state_changed.connect(self.state_change);client.error.connect(self.note)
  self.configs_changed();self.reflow()
 def save_adapters(self):self.settings.setValue(self.adapter_key,json.dumps(self.adapters))
 def st(self,e):return self.client.states.get(e,{})
 def friendly(self,e):return str(a(self.st(e)).get('friendly_name') or e.split('.')[-1].replace('_',' ').title())
 def note(self,x):self.notice.setText(str(x));self.notice.setVisible(bool(x))
 def on_connection(self,on,message):
  self.status.setText(message);self.login.setVisible(not on);self.refresh()
  if self.diag:self.diag.log_event('connection',connected=bool(on),status='connected' if on else 'disconnected')
  if on:
   self.rebuild()
   if not self.theme_requested and hasattr(self.client,'authenticated'):
    self.theme_requested=True;self.client.request({'type':'frontend/get_themes'},self.load_themes)
 def configs_changed(self):
  self.dash.blockSignals(True);self.dash.clear()
  idx=getattr(self.client,'dashboard_index',{}) or {}
  for path,row in idx.items():self.dash.addItem(str(row.get('title') or path),path)
  if self.dash.count()==0:self.dash.addItem('Overview','lovelace')
  i=self.dash.findData(self.current_dashboard)
  self.dash.setCurrentIndex(max(0,i));self.dash.blockSignals(False)
  if self.current_dashboard is None:self.current_dashboard=self.dash.currentData()
  self.populate_views();self.rebuild();self.follow_theme()
 def populate_views(self):
  self.view.blockSignals(True);self.view.clear();cfg=self.client.configs.get(self.current_dashboard,{})
  for i,v in enumerate(cfg.get('views',[])):self.view.addItem(str(v.get('title') or v.get('path') or f'View {i+1}'),i)
  if self.view.count()==0:self.view.addItem('Overview',0)
  self.current_view=min(self.current_view,self.view.count()-1);self.view.setCurrentIndex(self.current_view);self.view.blockSignals(False)
 def pick_dashboard(self,_=None):
  self.current_dashboard=self.dash.currentData();self.current_view=0;self.populate_views();self.rebuild();self.follow_theme()
 def pick_view(self,i):self.current_view=i;self.rebuild();self.follow_theme()
 def current(self):
  views=self.client.configs.get(self.current_dashboard,{}).get('views',[])
  return views[self.current_view] if 0<=self.current_view<len(views) else {}
 def open_home_tool(self,tool,entity=''):
  from .home_tools import show_home_tool
  return show_home_tool(self,self.client,tool,entity)
 def open_view(self,path=None):
  if not path:
   view=self.current();path='/'+str(self.current_dashboard or 'lovelace')+'/'+str(view.get('path',self.current_view))
  from .home_tools import home_tool_route
  route=home_tool_route(path,self.client.base)
  if route:return self.open_home_tool(*route)
  url=urljoin(self.client.base+'/',path)
  if url.startswith(('https://','http://')):QDesktopServices.openUrl(QUrl(url))
 def load_themes(self,result,error):
  if not error and isinstance(result,dict) and isinstance(result.get('themes'),dict):
   self.server_themes=result['themes'];self.server_defaults={k:result.get(k) for k in ('default_theme','default_dark_theme')};self.follow_theme()
 def follow_theme(self):
  if not self.follow_server_theme:return
  mode='dark' if QColor(self.system_theme['background']).lightness()<128 else 'light'
  requested=self.current().get('theme') or (self.server_defaults.get('default_dark_theme') if mode=='dark' else None) or self.server_defaults.get('default_theme')
  raw=self.server_themes.get(requested,{})
  if not isinstance(raw,dict):return
  try:new=normalize_theme(raw,mode=mode,base=self.system_theme)
  except (ValueError,TypeError):return
  if new!=self.visual_theme:self.apply_theme(new,remember=False)

 def apply_theme(self,theme,remember=True):
  self.visual_theme=normalize_theme(theme,base=self.system_theme);self.setPalette(palette_for_theme(self.visual_theme));self.setStyleSheet(stylesheet(self.visual_theme))
  if self.music:self.music.setPalette(palette_for_theme(self.visual_theme));self.music.setStyleSheet(stylesheet(self.visual_theme,media=True))
  if remember:
   self.follow_server_theme=False;self.preset_id='';self.appearance_settings.remove('preset_id');self.appearance_settings.setValue('source','custom');self.appearance_settings.setValue('palette',json.dumps(self.visual_theme));self.appearance_settings.setValue('custom_palette',json.dumps(self.visual_theme))
  self.reflow()
 def choose_preset(self,ident):
  if ident not in self.presets:return False
  if str(self.appearance_settings.value('source',''))=='custom':self.appearance_settings.setValue('custom_palette',json.dumps(self.visual_theme))
  self.follow_server_theme=False;self.preset_id=ident;self.apply_theme(self.presets[ident]['theme'],remember=False)
  self.appearance_settings.setValue('source','preset');self.appearance_settings.setValue('preset_id',ident);self.appearance_settings.setValue('palette',json.dumps(self.visual_theme));self.appearance_settings.sync();return True
 def appearance(self):
  source=str(self.appearance_settings.value('source','home-assistant'))
  specials={'follow-ha':{'name':'Follow Home Assistant theme','category':'System and imported','theme':self.visual_theme},'system':{'name':'System appearance','category':'System and imported','theme':self.system_theme},**builtin_choices(),'import':{'name':'Import a theme JSON…','category':'System and imported','description':'Load a local HAQt or Home Assistant palette.'}}
  try:
   saved=json.loads(str(self.appearance_settings.value('custom_palette',self.appearance_settings.value('palette','{}') if source=='custom' else '{}')))
   if saved:specials['saved-custom']={'name':'Saved custom / imported appearance','category':'System and imported','theme':normalize_theme(saved,base=self.system_theme)}
  except (TypeError,ValueError):pass
  for k,v in self.server_themes.items():
   try:specials['ha:'+str(k)]={'name':'Home Assistant: '+str(k),'category':'Home Assistant','theme':normalize_theme(v,mode='dark' if QColor(self.system_theme['background']).lightness()<128 else 'light',base=self.system_theme)}
   except (TypeError,ValueError):pass
  dialog=ThemeChooser(self.presets,self.preset_id if source in ('preset','built-in') else {'home-assistant':'follow-ha','system':'system','custom':'saved-custom'}.get(source,''),specials,self)
  if not dialog.exec():return
  choice=dialog.selected_id()
  if source=='custom':self.appearance_settings.setValue('custom_palette',json.dumps(self.visual_theme))
  try:
   if self.choose_preset(choice):return
   if choice=='follow-ha':
    self.follow_server_theme=True;self.preset_id='';self.appearance_settings.setValue('source','home-assistant');self.appearance_settings.remove('palette');self.appearance_settings.remove('preset_id');self.follow_theme()
   elif choice=='system':
    self.follow_server_theme=False;self.preset_id='';self.appearance_settings.setValue('source','system');self.appearance_settings.remove('palette');self.appearance_settings.remove('preset_id');self.apply_theme(self.system_theme,remember=False)
   elif choice=='import':
    file,_=QFileDialog.getOpenFileName(self,'Select a palette / Home Assistant theme JSON','','JSON (*.json)')
    if not file:return
    from pathlib import Path
    p=Path(file)
    if p.stat().st_size>65536:raise ValueError('Theme exceeds 64 KiB')
    self.apply_theme(normalize_theme(json.loads(p.read_text()),mode='dark' if QColor(self.system_theme['background']).lightness()<128 else 'light',base=self.system_theme))
   elif choice in builtin_choices():
    self.follow_server_theme=False;self.preset_id=choice;self.apply_theme(builtin_choices()[choice]['theme'],remember=False);self.appearance_settings.setValue('source','built-in');self.appearance_settings.setValue('preset_id',choice);self.appearance_settings.setValue('palette',json.dumps(self.visual_theme));self.appearance_settings.sync()
   elif choice in specials:self.apply_theme(specials[choice]['theme'])
  except (OSError,ValueError,TypeError) as exc:QMessageBox.warning(self,'Theme not applied',str(exc)[:200])
 def bug_report(self):
  from .diagnostics import install
  from .report_dialog import report_dialog
  if self.diag is None:self.diag=install()
  report_dialog(self,self.diag,compatibility=aggregate_reports(self.client.configs),renderer={'renderer':'native-qt','columns':self.layout_columns},verbose_changed=lambda v:QSettings('HAQt','Desktop').setValue('diagnostics_verbose',v))
 def export_android(self):
  if not self.client.configs:QMessageBox.information(self,'Android export','Connect to Home Assistant and load at least one authored dashboard.');return
  from haqt_android.exporter import export_dashboard
  from haqt_android.builder import private_output,validate_manifest
  name,ok=QInputDialog.getText(self,'Android export','App display name:',text='HAQt')
  if not ok:return
  package,ok=QInputDialog.getText(self,'Android export','Unique Android application ID:',text='org.example.haqt')
  if not ok:return
  docs={'dashboards':[dict(cfg,id=key,title=self.client.dashboard_index.get(key,{}).get('title',key)) for key,cfg in self.client.configs.items()]}
  try:
   manifest,report=export_dashboard(docs,name,package,bool(self.music_server),appearance=self.visual_theme)
   validate_manifest(manifest)
   brief='Compatible cards: '+str(sum(report['exported_cards'].values()))+'\nOmitted or unreviewed items: '+str(sum(report['omitted'].values()))+'\n'+json.dumps(report['omitted'],indent=2)+'\nExplicit service actions are disabled until separately reviewed. The export contains personal dashboard layout and entity IDs; keep it private. Continue?'
   if QMessageBox.question(self,'Review Android export',brief)!=QMessageBox.StandardButton.Yes:return
   f,_=QFileDialog.getSaveFileName(self,'Save private Android dashboard manifest','haqt-dashboard.json','JSON (*.json)')
   if not f:return
   private_output(f,(json.dumps(manifest,indent=2)+'\n').encode())
   QMessageBox.information(self,'Export saved','Manifest saved privately. Use the HAQt Android builder and your own local signing key to create the APK. No credentials were exported.')
  except Exception as exc:
   if self.diag:self.diag.log_exception(exc,'ui')
   QMessageBox.warning(self,'Android export failed','Could not export supported dashboard cards. Open Compatibility and review the dashboard.')
 def reflow(self):
  narrow=self.width()<600
  columns=column_count(self.width(),max(220,self.visual_theme['font_size']*16))
  self.top_row.setDirection(QBoxLayout.Direction.TopToBottom if self.width()<300 else QBoxLayout.Direction.LeftToRight)
  self.nav_row.setDirection(QBoxLayout.Direction.TopToBottom if self.width()<310 else QBoxLayout.Direction.LeftToRight)
  self.actions_row.setDirection(QBoxLayout.Direction.TopToBottom if self.width()<360 else QBoxLayout.Direction.LeftToRight)
  if narrow!=self.narrow or columns!=self.layout_columns:
   self.narrow=narrow;self.layout_columns=columns
   if not (self.music and self.music.isVisible()):self.rebuild()
 def eventFilter(self,obj,event):
  if hasattr(self,'scroll') and obj is self.scroll.viewport() and event.type()==QEvent.Type.Resize:
   if hasattr(self,'body'):
    self.body.setMaximumWidth(max(1,event.size().width()))
  return super().eventFilter(obj,event)
 def resizeEvent(self,e):
  super().resizeEvent(e)
  if hasattr(self,'reflow_timer'):self.reflow_timer.start(120)
 def bind(self,e,fn):
  self.bindings.setdefault(e,[]).append(fn);fn()
 def state_change(self,e):
  if e in self.bindings:self.pending.add(e)
  if self.pending and not self.update_timer.isActive():self.update_timer.start(150)
 def flush(self):
  seen=set()
  for e in self.pending:
   for f in self.bindings.get(e,[]):
    if f not in seen:
     try:f()
     except RuntimeError:pass
     seen.add(f)
  self.pending.clear()
 def refresh(self):
  for f in set(fn for fs in self.bindings.values() for fn in fs):
   try:f()
   except RuntimeError:pass
  for w in self.mutating:
   try:w.setEnabled(self.client.ready)
   except RuntimeError:pass
 def mut(self,w):self.mutating.append(w);w.setEnabled(self.client.ready);return w
 def call(self,d,s,data=None,callback=None):
  if not self.client.ready:
   if callback:callback(None,'Not connected')
   self.note('Disconnected — no action sent.');return
  def done(res,err):
   if err:self.note('Action failed: '+err)
   else:self.note('')
   if callback:callback(res,err)
  self.client.call(d,s,data or {},callback=done)
 def rebuild(self):
  if self.rendering:return
  self.rendering=True;started=time.monotonic();failed=False
  try:
   for i in self.templates:self.client.unsubscribe(i)
   self.templates=[];self.bindings={};self.mutating=[];self.pending.clear()
   if self.music:self.music.hide()
   self.scroll.show();old=self.scroll.takeWidget()
   if old:old.deleteLater()
   body,l=col();self.body=body;body.setMaximumWidth(max(1,self.scroll.viewport().width()));self.scroll.setWidget(body);view=self.current()
   self.narrow=self.width()<600
   l.addWidget(label(view.get('title') or 'Overview','title'));l.addWidget(Band())
   if not view or not iter_view_cards(view):
    l.addWidget(label('This dashboard is generated or unavailable from the API. Use the original web view, or select another dashboard.','small'))
    if view.get('strategy'):l.addWidget(label('Frontend strategy: '+str(view['strategy'].get('type','unknown')),'small'))
    l.addWidget(button('Open original generated dashboard ↗',self.open_view,'amber'))
    if self.client.ready:
     # The discovery fallback never copies a personal inventory to disk.
     groups={}
     for e,st in self.client.states.items():
      d=e.split('.')[0]
      if d in ('light','switch','input_boolean','sensor','media_player','climate'):groups.setdefault(d,[]).append(e)
     for domain,entities in groups.items():
      p,pl=panel(domain.replace('_',' ').title())
      for e in entities[:50]:pl.addWidget(self.entity({'entity':e}))
      l.addWidget(p)
   else:
    cards=iter_view_cards(view)
    if view.get('type')=='panel' or self.layout_columns==1 or len(cards)==1:
     for card in cards:l.addWidget(self.card(card,max(180,self.scroll.viewport().width()-16)))
    else:
     grid=QGridLayout();cols=min(len(cards),self.layout_columns)
     for i,card in enumerate(cards):grid.addWidget(self.card(card,max(160,(self.scroll.viewport().width()-20)//cols)),i//cols,i%cols,Qt.AlignmentFlag.AlignTop);grid.setColumnStretch(i%cols,1)
     l.addLayout(grid)
   l.addStretch(1);self.refresh()
  except Exception as exc:
   failed=True
   if self.diag:self.diag.log_exception(exc,'render')
   self.note('Could not render this view. Use original web view or Diagnostics / Send Bug Report.')
  finally:
   self.rendering=False
   if self.diag:
    self.diag.log_event('render',success=not failed,duration_ms=(time.monotonic()-started)*1000,columns=self.layout_columns,compatibility=aggregate_reports(self.client.configs),detail=not failed)
    if self.diag.verbose:self.diag.capture_layout(self,compatibility=aggregate_reports(self.client.configs),renderer={'renderer':'native-qt','columns':self.layout_columns})
 def ensure_music(self):
  if self.music is None:
   try:
    from music_native import create_embedded
    self.music=create_embedded(parent=self.centralWidget(),server=self.music_server);self.music.setPalette(palette_for_theme(self.visual_theme));self.music.setStyleSheet(stylesheet(self.visual_theme,media=True));self.root_layout.insertWidget(self.root_layout.indexOf(self.scroll)+1,self.music,1)
    self.music.hide()
   except Exception:self.note('Optional Music Assistant package could not be loaded');return None
  return self.music
 def open_hamc(self):
  panel=self.ensure_music()
  if panel is not None:
   from music_native.big_picture import open_big_picture
   return open_big_picture(panel,parent=self)
 def close_hamc(self):
  if self.music is not None:
   from music_native.big_picture import close_big_picture
   close_big_picture(self.music)
 def open_music(self):
  if self.ensure_music() is None:return
  self.scroll.hide();self.music.show()
  self.notice.setText('Use the dashboard and view selectors to return to Home Assistant.');self.notice.show()
 def compat(self):
  report=aggregate_reports(self.client.configs);report['unavailable_configs']=getattr(self.client,'config_errors',{});msg=QDialog(self);msg.setWindowTitle('HAQt dashboard compatibility');msg.resize(580,580);l=QVBoxLayout(msg);l.addWidget(label('Supported native mappings and explicitly unsupported cards / features. Alternate actions are listed separately; use the original UI when necessary.','small'));w=QTextEdit();w.setReadOnly(True);w.setPlainText(json.dumps(report,indent=2));l.addWidget(w);l.addWidget(button('Close',msg.accept));msg.exec()
 def fallback(self,c):
  t=str(c.get('type','unknown'));w,l=panel(c.get('name') or c.get('title') or t);l.addWidget(label('This card is not yet fully mapped to native Qt.','small'))
  if t.startswith('custom:'):
   if t in self.adapters:
    for e in self.adapters[t].get('entities',[]):l.addWidget(self.entity({'entity':e,'type':'simple-entity'}))
    for action in self.adapters[t].get('actions',[]):
     def reviewed(action=action):
      if QMessageBox.question(self,'Confirm reviewed custom action',action['domain']+'.'+action['service']+chr(10)+json.dumps(action['data']))==QMessageBox.StandardButton.Yes:self.call(action['domain'],action['service'],action['data'])
     l.addWidget(self.mut(button('Reviewed: '+action['domain']+'.'+action['service'],reviewed,'amber')))
   l.addWidget(button('Inspect custom card',lambda:InspectorDialog(self,t).exec(),'blue'))
  l.addWidget(button('Open original view ↗',self.open_view));return w
 def card(self,c,width_hint=None):
  try:return self._card_impl(c,width_hint)
  except Exception as exc:
   if self.diag:self.diag.log_exception(exc,'render')
   w,l=panel('Native card not rendered');l.addWidget(label('This card could not be displayed. Other controls remain available.','small'));l.addWidget(button('Open original view',self.open_view));return w
 def _card_impl(self,c,width_hint=None):
  width_hint=max(150,width_hint or self.scroll.viewport().width()-16)
  if not isinstance(c,dict):return label('Unsupported card','small')
  t=c.get('type');title=c.get('title') or c.get('name')
  if t in ('grid','vertical-stack','horizontal-stack','glance'):
   w,l=col()
   if title:l.addWidget(label(title,'heading'))
   children=c.get('cards',[]) if t!='glance' else [{'type':'entity','entity':x if isinstance(x,str) else x.get('entity',''),'name':x.get('name') if isinstance(x,dict) else None} for x in c.get('entities',[])]
   cols=1 if t=='vertical-stack' else max(1,int(c.get('columns') or (len(children) if t=='horizontal-stack' else 3)))
   cols=min(cols,max(1,column_count(width_hint,max(200,self.visual_theme['font_size']*14))))
   g=QGridLayout()
   for i,ch in enumerate(children):g.addWidget(self.card(ch,max(150,(width_hint-12)//cols)),i//cols,i%cols);g.setColumnStretch(i%cols,1)
   l.addLayout(g);return w
  if t=='heading':return label(c.get('heading',title or ''),'heading')
  if t=='empty':return QWidget()
  if t=='entities':
   w,l=panel(title)
   for row in c.get('entities',[]):l.addWidget(self.entity(row))
   return w
  if t in ('entity','tile','sensor','light','thermostat'):
   w,l=panel(title or self.friendly(c.get('entity','')))
   l.addWidget(self.entity(c))
   for f in c.get('features',[]) or []:
    if f.get('type') not in FEATURE_TYPES:l.addWidget(label('Unsupported feature: '+str(f.get('type')),'small'))
   return w
  if t=='button':
   e=c.get('entity','');w=button(title or self.friendly(e),lambda:self.tap(c),'blue')
   if c.get('show_state') and e:self.bind(e,lambda:w.setText((title or self.friendly(e))+'\n'+state(self.st(e))))
   if c.get('hold_action') or c.get('double_tap_action'):
    p,l=panel();l.addWidget(w);l.addWidget(button('Additional web actions ↗',self.open_view));return p
   return w
  if t=='gauge':
   e=c.get('entity','');w,l=panel(title or self.friendly(e));bar=QProgressBar();bar.setRange(int(c.get('min',0)),int(c.get('max',100)));l.addWidget(bar);txt=label('—','state');l.addWidget(txt)
   def update():
    try:bar.setValue(round(float(state(self.st(e)))));txt.setText(state(self.st(e))+' '+str(a(self.st(e)).get('unit_of_measurement','')))
    except (TypeError,ValueError):txt.setText(state(self.st(e)))
   self.bind(e,update);return w
  if t=='media-control':return self.media(c.get('entity',''))
  if t=='markdown':
   w,l=panel(title);txt=QTextBrowser();txt.setReadOnly(True);txt.setOpenExternalLinks(False);l.addWidget(txt)
   def apply(v):
    try:txt.setMarkdown(str(v)[:50000]);txt.document().setTextWidth(max(240,txt.viewport().width()));txt.setMinimumHeight(min(900,max(45,int(txt.document().size().height()+16))))
    except RuntimeError:pass
   content=c.get('content','')
   if '{{' in content or '{%' in content:
    apply('Waiting for template…')
    if self.client.ready:self.templates.append(self.client.template(content,apply))
   else:apply(content)
   return w
  if t=='conditional':
   w,l=col();l.addWidget(self.card(c.get('card',{}),width_hint))
   def update():w.setVisible(all(condition_true(co,self.client.states) for co in c.get('conditions',[])))
   for co in c.get('conditions',[]):
    if co.get('entity'):self.bind(co['entity'],update)
   update();return w
  return self.fallback(c)
 def tap(self,c):
  a=c.get('tap_action') or {};kind=action_kind(a);e=c.get('entity','')
  if kind=='none':return
  if kind=='service':
   if a.get('confirmation'):
    msg=a['confirmation'].get('text','Continue?') if isinstance(a['confirmation'],dict) else 'Continue?'
    if QMessageBox.question(self,'Confirm action',msg)!=QMessageBox.StandardButton.Yes:return
   try:self.call(*service_action(a))
   except ValueError as ex:self.note(str(ex))
  elif kind=='toggle' or kind=='default':
   if accessible_entity(e):self.toggle(e)
  elif kind=='details':
   if e.startswith('light.'):NativeLight(self,e).exec()
   else:self.open_view()
  elif kind=='navigate':
   path=a.get('navigation_path','');parts=path.strip('/').split('/')
   if parts[0] in self.client.configs:
    self.current_dashboard=parts[0];self.current_view=next((i for i,v in enumerate(self.client.configs[parts[0]].get('views',[])) if len(parts)>1 and v.get('path')==parts[1]),0);self.configs_changed()
   else:self.open_view(path)
  elif kind=='url':
   url=a.get('url_path','')
   from .home_tools import home_tool_route
   route=home_tool_route(url,self.client.base)
   if route:self.open_home_tool(*route)
   elif url.startswith(('http://','https://')):QDesktopServices.openUrl(QUrl(url))
  elif kind=='assist':
   if a.get('start_listening'):
    from .voice import VoiceDialog
    VoiceDialog(self,self.client,a.get('pipeline_id')).exec()
   else:
    q,ok=QInputDialog.getText(self,'Assist','Instruction:')
    if ok and q.strip():
     def event(m):
      x=m.get('event',{})
      if x.get('type')=='intent-end':self.note(str(x.get('data',{}).get('intent_output',{}).get('response',{}).get('speech',{}).get('plain',{}).get('speech','Response received')))
      elif x.get('type')=='error':self.note(str(x.get('data',{}).get('message','Assist error')))
     req={'type':'assist_pipeline/run','start_stage':'intent','end_stage':'intent','input':{'text':q.strip()}}
     if a.get('pipeline_id'):req['pipeline']=a['pipeline_id']
     self.client.request(req,lambda _,err:self.note(err) if err else None,stream=event)
  else:self.open_view()
 def toggle(self,e):
  if not available(self.st(e)):return
  d=e.split('.')[0]
  if d in ('light','switch','input_boolean','fan'):self.call(d,'toggle',{'entity_id':e})
  elif d in ('button','input_button'):self.call(d,'press',{'entity_id':e})
  elif d in ('scene','script'):self.call(d,'turn_on',{'entity_id':e})
  else:self.open_view()
 def entity(self,row):
  if isinstance(row,str):row={'entity':row}
  e=row.get('entity','')
  if not accessible_entity(e):return label('Unsupported entity row','small')
  d=e.split('.')[0];w,l=col();l.addWidget(label(row.get('name') or self.friendly(e),'small'))
  if row.get('type')=='simple-entity' or d in ('sensor','binary_sensor','device_tracker','person','weather'):
   txt=label('—','state');l.addWidget(txt);self.bind(e,lambda:txt.setText(state(self.st(e))+' '+str(a(self.st(e)).get('unit_of_measurement',''))));return w
  if d in ('light','switch','input_boolean','fan','button','input_button','scene','script'):
   b=button(state(self.st(e)).upper(),lambda:self.toggle(e));l.addWidget(b)
   def update():b.setText(('RUN' if d in ('scene','script','button','input_button') else state(self.st(e)).upper()));b.setEnabled(self.client.ready and available(self.st(e)));set_active(b,state(self.st(e))=='on')
   self.bind(e,update)
   if d=='light':l.addWidget(button('Color / brightness',lambda:NativeLight(self,e).exec(),'blue'))
   return w
  if d in ('select','input_select'):
   c=QComboBox();c.setEditable(True);c.setMinimumContentsLength(4);c.setSizeAdjustPolicy(QComboBox.SizeAdjustPolicy.AdjustToMinimumContentsLengthWithIcon);c.setInsertPolicy(QComboBox.InsertPolicy.NoInsert);c.completer().setFilterMode(Qt.MatchFlag.MatchContains);l.addWidget(c);opts=[]
   def update():
    n=a(self.st(e)).get('options',[]) or [];c.blockSignals(True)
    if n!=opts:opts[:]=n;c.clear();c.addItems([str(x) for x in n])
    if not c.lineEdit().hasFocus():c.setCurrentText(state(self.st(e)))
    c.blockSignals(False);c.setEnabled(self.client.ready and available(self.st(e)))
   def change():
    if c.currentText() in opts:self.call(d,'select_option',{'entity_id':e,'option':c.currentText()})
   c.activated.connect(lambda _:change());c.lineEdit().returnPressed.connect(change);self.bind(e,update);return w
  if d in ('number','input_number','climate'):
   spin=QDoubleSpinBox();l.addWidget(spin)
   def update():
    attrs=a(self.st(e));step=float(attrs.get('step',attrs.get('target_temp_step',1)) or 1);spin.blockSignals(True)
    spin.setDecimals(0 if step>=1 else min(4,max(1,round(-math.log10(step))+1)))
    spin.setRange(float(attrs.get('min',attrs.get('min_temp',0))),float(attrs.get('max',attrs.get('max_temp',100))));spin.setSingleStep(step)
    try:
     if not spin.hasFocus():spin.setValue(float(attrs.get('temperature') if d=='climate' else state(self.st(e))))
    except (TypeError,ValueError):pass
    spin.blockSignals(False);spin.setEnabled(self.client.ready and available(self.st(e)))
   spin.editingFinished.connect(lambda:self.call(d,'set_temperature' if d=='climate' else 'set_value',{'entity_id':e,('temperature' if d=='climate' else 'value'):spin.value()}));self.bind(e,update)
   if d=='climate':
    m=QComboBox();opts=[];l.addWidget(m)
    def change_modes():
     v=a(self.st(e)).get('hvac_modes',[]);m.blockSignals(True)
     if v!=opts:opts[:]=v;m.clear();m.addItems(v)
     m.setCurrentText(state(self.st(e)));m.blockSignals(False);m.setEnabled(self.client.ready and available(self.st(e)))
    m.activated.connect(lambda _:self.call('climate','set_hvac_mode',{'entity_id':e,'hvac_mode':m.currentText()}));self.bind(e,change_modes)
   return w
  if d in ('input_text','text'):
   x=QLineEdit();l.addWidget(x)
   def update():
    if not x.hasFocus():x.setText(state(self.st(e)))
    x.setEnabled(self.client.ready and available(self.st(e)))
   x.returnPressed.connect(lambda:self.call(d,'set_value',{'entity_id':e,'value':x.text()}));self.bind(e,update);return w
  if d=='input_datetime':
   attrs=a(self.st(e))
   if attrs.get('has_date') and not attrs.get('has_time'):
    return self.fallback({'type':'date','name':self.friendly(e)})
   if attrs.get('has_date'):
    x=QDateTimeEdit();x.setCalendarPopup(True);x.setDisplayFormat('yyyy-MM-dd HH:mm:ss');fmt='yyyy-MM-dd HH:mm:ss';key='datetime';parse=QDateTime.fromString;get=x.dateTime
   else:x=QTimeEdit();x.setDisplayFormat('HH:mm:ss');fmt='HH:mm:ss';key='time';parse=QTime.fromString;get=x.time
   l.addWidget(x)
   def update():
    v=parse(state(self.st(e)),fmt)
    if v.isValid() and not x.hasFocus():
     x.blockSignals(True);x.setDateTime(v) if key=='datetime' else x.setTime(v);x.blockSignals(False)
    x.setEnabled(self.client.ready and available(self.st(e)))
   x.editingFinished.connect(lambda:self.call(d,'set_datetime',{'entity_id':e,key:get().toString(fmt)}));self.bind(e,update);return w
  if d=='cover':
   for name,svc in [('Open','open_cover'),('Stop','stop_cover'),('Close','close_cover')]:l.addWidget(self.mut(button(name,lambda svc=svc:self.call(d,svc,{'entity_id':e}))))
   return w
  if d=='media_player':return self.media(e)
  txt=label('—','state');l.addWidget(txt);self.bind(e,lambda:txt.setText(state(self.st(e))));l.addWidget(button('More controls in original view ↗',self.open_view));return w
 def media(self,e):
  w,l=panel(self.friendly(e));txt=label('—','state');l.addWidget(txt);g=QGridLayout()
  for i,(name,svc) in enumerate([('Prev','media_previous_track'),('Play / pause','media_play_pause'),('Next','media_next_track'),('Stop','media_stop')]):
   g.addWidget(self.mut(button(name,lambda s=svc:self.call('media_player',s,{'entity_id':e}))),i//2,i%2)
  l.addLayout(g);volume=QSlider(Qt.Orientation.Horizontal);volume.setRange(0,100);volume.setMinimumHeight(48);l.addWidget(label('Volume','small'));l.addWidget(volume);volume.sliderReleased.connect(lambda:self.call('media_player','volume_set',{'entity_id':e,'volume_level':volume.value()/100}))
  def update():
   st=self.st(e);attrs=a(st);txt.setText(state(st)+' · '+str(attrs.get('media_title','')))
   if not volume.isSliderDown():volume.setValue(round((attrs.get('volume_level') or 0)*100))
   volume.setEnabled(self.client.ready and available(st) and 'volume_level' in attrs)
  self.bind(e,update);return w
 def closeEvent(self,event):
  if self.diag:self.diag.log_event('shutdown',success=True)
  if self.music and hasattr(self.music,'shutdown'):self.music.shutdown()
  self.client.close();super().closeEvent(event)
