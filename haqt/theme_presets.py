"""Shared HAQt preset catalog and searchable, non-mutating Qt appearance preview."""
from pathlib import Path
import json,re
from PySide6.QtCore import Qt
from PySide6.QtWidgets import (QDialog,QVBoxLayout,QHBoxLayout,QLineEdit,QTreeWidget,QTreeWidgetItem,
 QWidget,QLabel,QPushButton,QDialogButtonBox,QFrame)
try:
 from .theme import normalize_theme,stylesheet,palette_for_theme
except ImportError: # personal native host loads this standalone
 from theme import normalize_theme,stylesheet,palette_for_theme

FALLBACK=[
 {'id':'crimson-glass','name':'Crimson Glass','category':'Signature','dark':True,'background':'#14090d','card':'#261219','control':'#3b1a23','text':'#fff4f6','muted':'#e2aab8','primary':'#c62348','accent':'#f5657b','secondary':'#ffb8c6','border':'#78404b','radius':12,'font_family':'Noto Sans','layout_style':'standard'},
 {'id':'lcars-console','name':'LCARS Console','category':'Signature','dark':True,'background':'#0b0710','card':'#1b1224','control':'#2e223b','text':'#f8eef9','muted':'#b6a6be','primary':'#c6a7f6','accent':'#ffb666','secondary':'#98b0ed','border':'#715a87','radius':18,'font_family':'Noto Sans','layout_style':'segmented'},
]
def load_presets(path=None):
 path=Path(path) if path else Path(__file__).with_name('theme_presets.json')
 try:
  if path.stat().st_size>512*1024:raise ValueError('Catalog too large')
  data=json.loads(path.read_text())
 except (OSError,ValueError,TypeError):data=[]
 if not isinstance(data,list):data=[]
 out={}
 for row in FALLBACK+data[:256]:
  try:
   if not isinstance(row,dict):continue
   ident=row['id'];name=row['name'];category=row['category']
   if not all(isinstance(s,str) and s and len(s)<=100 for s in (ident,name,category)) or not re.fullmatch(r'[a-z0-9][a-z0-9-]*',ident):continue
   if not isinstance(row.get('dark'),bool):continue
   if any(not isinstance(row.get(k),str) or not re.fullmatch(r'#[0-9a-fA-F]{6}',row[k]) for k in ('background','card','control','text','muted','primary','accent','secondary','border')):continue
   theme=normalize_theme(row,mode='dark' if row['dark'] else 'light')
   out[ident]={**row,'theme':theme}
  except (KeyError,ValueError,TypeError):continue
 return out

def builtin_choices():
 return {
  'default-light':{'name':'Default Light','category':'System and imported','theme':normalize_theme()},
  'default-dark':{'name':'Default Dark','category':'System and imported','theme':normalize_theme(mode='dark'),'dark':True},
  'default-warm':{'name':'Default Warm','category':'System and imported','theme':normalize_theme({'background':'#f5e8d5','card':'#fff7e9','control':'#f3dfc2','text':'#35251c','muted':'#6d5245','primary':'#89522f','accent':'#8d5e36','border':'#b39072'})},
 }

class ThemeChooser(QDialog):
 """The selected stable ID is returned only after OK; browsing never changes the host."""
 def __init__(self,presets,current='',special=None,parent=None):
  super().__init__(parent);self.setWindowTitle('HAQt · Appearance');self.resize(660,590);self.setMinimumSize(240,320)
  self.presets=dict(presets);self.current=current;self.special=special or {}
  outer=QVBoxLayout(self)
  self.search=QLineEdit();self.search.setPlaceholderText('Search themes or categories…');self.search.setAccessibleName('Search appearance presets');outer.addWidget(self.search)
  self.list=QTreeWidget();self.list.setHeaderHidden(True);self.list.setAccessibleName('Appearance presets');outer.addWidget(self.list,1)
  self.preview=QFrame();self.preview.setObjectName('panel');self.preview.setFrameShape(QFrame.Shape.StyledPanel);pv=QVBoxLayout(self.preview);pv.setContentsMargins(10,8,10,8)
  self.preview_title=QLabel('Theme preview');self.preview_title.setObjectName('heading');pv.addWidget(self.preview_title)
  self.preview_detail=QLabel('Select a theme to preview it.');self.preview_detail.setWordWrap(True);self.preview_detail.setObjectName('meta');pv.addWidget(self.preview_detail)
  row=QHBoxLayout();active=QPushButton('Selected');active.setProperty('active',True);action=QPushButton('Action');action.setProperty('amber',True);normal=QPushButton('Control');row.addWidget(active);row.addWidget(action);row.addWidget(normal);pv.addLayout(row);outer.addWidget(self.preview)
  self.buttons=QDialogButtonBox(QDialogButtonBox.StandardButton.Ok|QDialogButtonBox.StandardButton.Cancel);self.buttons.button(QDialogButtonBox.StandardButton.Ok).setText('Apply');self.buttons.accepted.connect(self.accept);self.buttons.rejected.connect(self.reject);outer.addWidget(self.buttons)
  self.search.textChanged.connect(self.populate);self.list.currentItemChanged.connect(self.update_preview);self.list.itemDoubleClicked.connect(lambda item,_:self.accept() if item.data(0,Qt.ItemDataRole.UserRole) else None)
  self.populate()
 def selected_id(self):
  item=self.list.currentItem();return item.data(0,Qt.ItemDataRole.UserRole) if item else None
 def populate(self,*_):
  selected=self.selected_id() or self.current;self.list.clear();q=self.search.text().strip().casefold();groups={}
  rows={**self.special,**self.presets};first=None;choice=None
  for ident,row in sorted(rows.items(),key=lambda kv:(kv[1].get('category','Appearance'),kv[1].get('name','').casefold())):
   name=row.get('name',ident);cat=row.get('category','Appearance')
   if q and q not in (name+' '+cat+' '+ident).casefold():continue
   if cat not in groups:
    group=QTreeWidgetItem([cat]);group.setFlags(group.flags()&~Qt.ItemFlag.ItemIsSelectable);self.list.addTopLevelItem(group);groups[cat]=group
   item=QTreeWidgetItem([name]);item.setData(0,Qt.ItemDataRole.UserRole,ident);groups[cat].addChild(item)
   if first is None:first=item
   if ident==selected:choice=item
  self.list.expandAll()
  if choice or first:self.list.setCurrentItem(choice or first)
  else:self.update_preview(None,None)
 def update_preview(self,item,_old=None):
  ident=self.selected_id();row=self.presets.get(ident) or self.special.get(ident) or {};theme=row.get('theme')
  self.preview_title.setText(row.get('name','No matches'))
  self.preview_detail.setText(row.get('category','Adjust your search')+(' · Dark' if row.get('dark') else ' · Light') if theme else row.get('description',''))
  self.preview.setStyleSheet(stylesheet(theme) if theme else '')
  if theme:self.preview.setPalette(palette_for_theme(theme))
  self.buttons.button(QDialogButtonBox.StandardButton.Ok).setEnabled(bool(ident))
 def accept(self):
  if self.selected_id():super().accept()
