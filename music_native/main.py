#!/usr/bin/env python3
"""Music Assistant desktop controls using Qt Widgets and the server's native API."""
from __future__ import annotations
import sys,time
from collections import OrderedDict
from PySide6.QtCore import Qt,QTimer,QAbstractTableModel,QModelIndex,QUrl,QItemSelectionModel,QRectF,QBuffer,QByteArray,QIODevice,QSize,Signal
from PySide6.QtGui import QIcon,QDesktopServices,QPixmap,QFont,QColor,QPainter,QPen,QImageReader
from PySide6.QtNetwork import QNetworkAccessManager,QNetworkRequest,QLocalServer,QLocalSocket
from PySide6.QtWidgets import (QApplication,QMainWindow,QWidget,QLabel,QPushButton,QLineEdit,QListWidget,QTableView,QHeaderView,
    QAbstractItemView,QHBoxLayout,QVBoxLayout,QGridLayout,QSplitter,QComboBox,QSlider,QDialog,QDialogButtonBox,QFormLayout,
    QCheckBox,QPlainTextEdit,QMessageBox,QFrame,QTabWidget,QSizePolicy,QInputDialog,QListWidgetItem,QScrollArea,QBoxLayout,QStyledItemDelegate,QStyle,QScroller)
from .ma_api import *
from .item_actions import ItemActions
from .artist_browser import ArtistPanel, identity as artist_identity, spotify_identity, listing_query, fallback_query, matching_tracks
from haqt.theme import normalize_theme,stylesheet,from_palette
STYLE=stylesheet(normalize_theme(),media=True)
class Separator(QWidget):
    def __init__(self,footer=False):
        super().__init__();self.setFixedHeight(2)
    def paintEvent(self,_):
        p=QPainter(self);p.fillRect(self.rect(),self.palette().color(self.palette().ColorRole.Mid))
PAGES=["Playlists","Artists","Albums","Tracks","Favorites","Radio","AI Radio","Search","Recently played","Settings"]
QUEUE_PAGE=150
def button(name,callback=None,primary=False):
    b=QPushButton(name)
    if primary:b.setObjectName("primary")
    if callback:b.clicked.connect(callback)
    return b
def label(text="",name=None):
    w=QLabel(text)
    if name:w.setObjectName(name)
    return w
class Rows(QAbstractTableModel):
    def __init__(self,kind="library",parent=None):
        super().__init__(parent);self.rows=[];self.kind=kind;self.artwork=None
    def columnCount(self,parent=QModelIndex()):
        return 4 if self.kind=="library" else 3
    def rowCount(self,parent=QModelIndex()):
        return 0 if parent.isValid() else len(self.rows)
    def headerData(self,sec,ori,role):
        if role!=Qt.ItemDataRole.DisplayRole or ori!=Qt.Orientation.Horizontal:return None
        return (["Name","Artist / source","Type","Time"] if self.kind=="library" else ["Track","Artist","Time"])[sec]
    def reset(self,rows):
        self.beginResetModel(); self.rows=[x for x in rows if isinstance(x,dict)];self.endResetModel()
    def data(self,index,role=Qt.ItemDataRole.DisplayRole):
        if not index.isValid() or not 0<=index.row()<len(self.rows):return None
        x=self.rows[index.row()]
        if self.kind=="queue":
            m=x.get("media_item") or {}
            vals=[("▶ " if x.get("_current") else "")+item_name(x),item_artist(m),time_fmt(x.get("duration"))]
        else:
            t=x.get("media_type") or x.get("_type") or ""
            vals=[("♥  " if x.get("favorite") is True else "")+item_name(x),item_artist(x) or str(x.get("_subtitle") or x.get("provider") or ""),t.title(),time_fmt(x.get("duration"))]
        if role==Qt.ItemDataRole.DecorationRole and index.column()==0 and self.artwork:
            return self.artwork(x)
        if role==Qt.ItemDataRole.DisplayRole:return vals[index.column()]
        if role==Qt.ItemDataRole.ToolTipRole:return vals[index.column()]
        if role==Qt.ItemDataRole.ForegroundRole and x.get("_current"):return QColor("#ffbf81")
        if role==Qt.ItemDataRole.TextAlignmentRole and index.column()==len(vals)-1:return int(Qt.AlignmentFlag.AlignRight|Qt.AlignmentFlag.AlignVCenter)
        return None
    def at(self,row):return self.rows[row] if 0<=row<len(self.rows) else {}
def table(model):
    w=QTableView();w.setModel(model);w.setAlternatingRowColors(True);w.setShowGrid(False);QScroller.grabGesture(w.viewport(),QScroller.ScrollerGestureType.TouchGesture)
    w.setSelectionBehavior(QAbstractItemView.SelectionBehavior.SelectRows);w.setSelectionMode(QAbstractItemView.SelectionMode.SingleSelection)
    w.setEditTriggers(QAbstractItemView.EditTrigger.NoEditTriggers);w.verticalHeader().hide()
    w.verticalHeader().setDefaultSectionSize(29);w.setIconSize(QSize(24,24))
    w.horizontalHeader().setSectionResizeMode(QHeaderView.ResizeMode.Interactive)
    w.horizontalHeader().setSectionResizeMode(0,QHeaderView.ResizeMode.Stretch)
    for c in range(1,model.columnCount()):w.setColumnWidth(c,125 if c==1 else 77)
    return w
class ArtworkLabel(QLabel):
    activated=Signal()
    def __init__(self):
        super().__init__("♪");self.setAlignment(Qt.AlignmentFlag.AlignCenter)
        self.setCursor(Qt.CursorShape.PointingHandCursor);self.setFocusPolicy(Qt.FocusPolicy.StrongFocus)
        self.setAccessibleName("Open Now Playing");self.setToolTip("Open full Now Playing controls")
    def mouseReleaseEvent(self,event):
        if event.button()==Qt.MouseButton.LeftButton and self.rect().contains(event.position().toPoint()):
            self.activated.emit();event.accept();return
        super().mouseReleaseEvent(event)
    def keyPressEvent(self,event):
        if event.key() in (Qt.Key.Key_Return,Qt.Key.Key_Enter,Qt.Key.Key_Space):
            self.activated.emit();event.accept();return
        super().keyPressEvent(event)

class NowPlayingDialog(QDialog):
    """A larger view of the existing player/session; opening performs no playback action."""
    def __init__(self,owner):
        super().__init__(owner)
        self.owner=owner;self.setWindowTitle("Now Playing");self.setAttribute(Qt.WidgetAttribute.WA_DeleteOnClose)
        self.setObjectName("nowPlaying");self.art_url=None;self.drag_players={};self._fit_ready=False;self._layout_mode=None
        self.setStyleSheet("QDialog#nowPlaying QPushButton {padding:3px 7px;min-height:0px;} QDialog#nowPlaying QLabel#section {font-size:21px;} QDialog#nowPlaying QLabel#caps {font-size:12px;}")
        self.setMinimumSize(230,220)
        outer=QVBoxLayout(self);outer.setContentsMargins(10,8,10,8);outer.setSpacing(5)
        top=QHBoxLayout();top.setContentsMargins(0,0,0,0);header=label("NOW PLAYING","caps");top.addWidget(header,1)
        self.close_button=button("Close",self.close);self.close_button.setAccessibleName("Close Now Playing");self.close_button.setFixedHeight(30);top.addWidget(self.close_button);outer.addLayout(top)
        self.scroll=QScrollArea();self.scroll.setWidgetResizable(True);self.scroll.setFrameShape(QFrame.Shape.NoFrame)
        self.scroll.setHorizontalScrollBarPolicy(Qt.ScrollBarPolicy.ScrollBarAlwaysOff);outer.addWidget(self.scroll,1)
        self.body_widget=QWidget();self.scroll.setWidget(self.body_widget)
        self.content_layout=QBoxLayout(QBoxLayout.Direction.TopToBottom,self.body_widget);self.content_layout.setContentsMargins(2,2,2,2);self.content_layout.setSpacing(10)
        self.art=label("♪");self.art.setAlignment(Qt.AlignmentFlag.AlignCenter);self.art.setStyleSheet("font-size:44px;border:1px solid palette(mid);border-radius:10px;")
        self.art.setAccessibleName("Expanded album artwork");self.content_layout.addWidget(self.art,0,Qt.AlignmentFlag.AlignCenter)
        self.controls=QWidget();self.controls.setMinimumWidth(0)
        self.controls_layout=layout=QVBoxLayout(self.controls);layout.setContentsMargins(0,0,0,0);layout.setSpacing(5)
        self.content_layout.addWidget(self.controls,1,Qt.AlignmentFlag.AlignVCenter)
        self.title=label("Nothing playing","section");self.artist=label("Select a player","meta");self.output=label("","meta")
        self.identity_text=["Nothing playing","Select a player",""]
        for w in (self.title,self.artist,self.output):
            w.setAlignment(Qt.AlignmentFlag.AlignLeft|Qt.AlignmentFlag.AlignVCenter);w.setTextFormat(Qt.TextFormat.PlainText)
            w.setMinimumWidth(0);w.setSizePolicy(QSizePolicy.Policy.Ignored,QSizePolicy.Policy.Fixed);layout.addWidget(w)
        seekrow=QHBoxLayout();seekrow.setSpacing(6);self.elapsed=label("0:00","meta");seekrow.addWidget(self.elapsed)
        self.seek=QSlider(Qt.Orientation.Horizontal);self.seek.setAccessibleName("Playback position");seekrow.addWidget(self.seek,1)
        self.total=label("—","meta");seekrow.addWidget(self.total);layout.addLayout(seekrow)
        self.seek.sliderPressed.connect(lambda:self.drag_players.update(seek=owner.player_id));self.seek.sliderMoved.connect(lambda n:self.elapsed.setText(time_fmt(n)))
        self.seek.sliderReleased.connect(lambda:self.apply_slider("seek",self.seek,"seek","position"))
        self.transport=QGridLayout();self.transport.setSpacing(5);self.buttons={}
        for name in ("previous","pause","next","stop"):
            control=button("",lambda _checked=False,n=name:getattr(owner,n).click(),name=="pause")
            control.setMinimumWidth(0);control.setSizePolicy(QSizePolicy.Policy.Ignored,QSizePolicy.Policy.Fixed);self.buttons[name]=control
        layout.addLayout(self.transport)
        self.options_label=label("PLAYBACK OPTIONS","caps");layout.addWidget(self.options_label)
        self.options=QGridLayout();self.options.setSpacing(5)
        for name in ("shuffle","repeat","crossfade","autoplay","mute","lyrics"):
            source=getattr(owner,name);control=button("",lambda _checked=False,n=name:getattr(owner,n).click())
            control.setCheckable(source.isCheckable());control.setMinimumWidth(0);control.setSizePolicy(QSizePolicy.Policy.Ignored,QSizePolicy.Policy.Fixed);self.buttons[name]=control
        layout.addLayout(self.options)
        volrow=QHBoxLayout();volrow.setSpacing(6);volrow.addWidget(label("Volume","caps"))
        self.volume=QSlider(Qt.Orientation.Horizontal);self.volume.setRange(0,100);self.volume.setAccessibleName("Player volume");volrow.addWidget(self.volume,1)
        self.vol_num=label("—","meta");volrow.addWidget(self.vol_num);layout.addLayout(volrow)
        self.volume.sliderPressed.connect(lambda:self.drag_players.update(volume=owner.player_id));self.volume.sliderMoved.connect(lambda n:self.vol_num.setText(str(n)+"%"))
        self.volume.sliderReleased.connect(lambda:self.apply_slider("volume",self.volume,"volume_set","volume_level"))
        screen=owner.screen();bounds=screen.availableGeometry() if screen else None
        max_width=max(230,bounds.width()-14) if bounds else 1100;max_height=max(220,bounds.height()-36) if bounds else 900
        self.setMaximumSize(max_width,max_height)
        # Initial size respects the host AND actual screen work area; no artificial
        # 440px minimum for a short display. User resizing drives all future layout.
        self.resize(min(1100,max(230,owner.width()-16),max_width),min(900,max(220,owner.height()-24),max_height))
        self._fit_ready=True;self.fit_layout()
    def fit_layout(self):
        if not self._fit_ready:return
        width=max(210,self.width()-24);height=max(160,self.height()-52)
        landscape=width>=500 and width>=height*1.15
        # Landscape reserves a usable control column; short windows deliberately
        # trade some square artwork for the ability to keep every control visible.
        cover=min(512,max(96,int(width*.43)),height-6) if landscape else min(512,width-4)
        controls_width=width-cover-10 if landscape else width
        compact=height<370
        button_height=30 if compact else (37 if width<450 else 40)
        columns=3 if controls_width>=340 else 2
        transport_columns=4 if controls_width>=246 else 2
        mode=(landscape,button_height,columns,transport_columns)
        if mode!=self._layout_mode:
            self._layout_mode=mode;self.content_layout.setDirection(QBoxLayout.Direction.LeftToRight if landscape else QBoxLayout.Direction.TopToBottom)
            self.content_layout.setSpacing(10 if landscape else 7);self.controls_layout.setSpacing(3 if compact else 5)
            self.content_layout.setAlignment(Qt.AlignmentFlag.AlignVCenter)
            self.content_layout.setStretch(1,1 if landscape else 0)
            self.options_label.setVisible(not compact)
            for grid,names,count in ((self.transport,("previous","pause","next","stop"),transport_columns),(self.options,("shuffle","repeat","crossfade","autoplay","mute","lyrics"),columns)):
                for name in names:grid.removeWidget(self.buttons[name])
                for i,name in enumerate(names):
                    control=self.buttons[name];control.setFixedHeight(button_height);grid.addWidget(control,i//count,i%count)
                for col in range(4):grid.setColumnStretch(col,1 if col<count else 0)
            self.seek.setFixedHeight(22 if compact else 28);self.volume.setFixedHeight(22 if compact else 28)
            self.controls_layout.invalidate();self.controls_layout.activate()
        if not landscape:
            # Subtract actual control size hint; leave only the remaining space
            # for the cover on compact portrait windows.
            cover=min(cover,max(72,height-self.controls_layout.sizeHint().height()-11))
        else:
            self.controls_layout.invalidate()
        self.art.setFixedSize(int(cover),int(cover))
        self.controls.setMaximumWidth(max(180,int(controls_width)))
        self._identity_width=max(100,int(controls_width)-8)
        self.render_identity();self.refresh_art()
    def render_identity(self):
        for w,value in zip((self.title,self.artist,self.output),self.identity_text):
            w.setText(w.fontMetrics().elidedText(value,Qt.TextElideMode.ElideRight,getattr(self,"_identity_width",200)))
            w.setToolTip(value);w.setAccessibleName(value)
    def resizeEvent(self,event):
        super().resizeEvent(event)
        if getattr(self,"_fit_ready",False):self.fit_layout()
    def apply_slider(self,key,slider,command,param):
        # Never send a drag to a different player if the main selection changed.
        if slider.isEnabled() and self.drag_players.pop(key,None)==self.owner.player_id:self.owner.control(command,**{param:slider.value()})
        self.sync()
    def refresh_art(self):
        owner=self.owner
        pix=owner._art_cache.get(self.art_url) or owner._art_cache.get(owner._image_url)
        if pix is not None:self.art.setPixmap(pix.scaled(self.art.size(),Qt.AspectRatioMode.KeepAspectRatio,Qt.TransformationMode.SmoothTransformation))
        else:self.art.clear();self.art.setText("♪")
    def sync(self):
        owner=self.owner;p=owner.current_player();queue=owner.current_queue
        self.identity_text=[owner.track.text(),owner.artist.text(),str(p.get("name") or "No player selected")+" • "+str(p.get("playback_state") or "idle").title()]
        self.render_identity()
        for name,b in self.buttons.items():
            source=getattr(owner,name);b.setText(source.text());enabled=source.isEnabled()
            if name=="shuffle":enabled=enabled and "shuffle_enabled" in queue and not queue.get("smart_shuffle_active",False)
            elif name=="repeat":enabled=enabled and "repeat_mode" in queue
            elif name=="crossfade":enabled=enabled and "crossfade_enabled" in queue
            elif name=="autoplay":enabled=enabled and "autoplay_enabled" in queue
            b.setEnabled(enabled)
            if b.isCheckable():b.setChecked(source.isChecked())
        self.seek.setEnabled(owner.seek.isEnabled());self.volume.setEnabled(owner.volume.isEnabled())
        if not self.seek.isSliderDown():
            self.seek.setRange(owner.seek.minimum(),owner.seek.maximum());self.seek.setValue(owner.seek.value());self.elapsed.setText(owner.time_current.text())
        self.total.setText(owner.time_total.text())
        if not self.volume.isSliderDown():
            self.volume.setValue(owner.volume.value());self.vol_num.setText(owner.volume_num.text())
        url=owner._image_url
        wanted=url.rsplit("?",1)[0]+"?size=512" if url else None
        if wanted!=self.art_url:self.art_url=wanted;self.refresh_art()
        elif wanted and wanted in owner._art_cache:self.refresh_art()
        if wanted and wanted not in owner._art_cache:owner.request_art(wanted)

class Login(QDialog):
    def __init__(self,message,server,parent=None):
        super().__init__(parent);self.setWindowTitle("Sign in to Music Assistant");self.setMinimumWidth(430)
        form=QVBoxLayout(self);form.addWidget(label("Connect your music library","section"))
        info=label(message,"meta");info.setWordWrap(True);form.addWidget(info)
        form.addWidget(label(server,"caps"))
        self.tabs=QTabWidget(); form.addWidget(self.tabs)
        credentials=QWidget();fields=QFormLayout(credentials)
        self.username=QLineEdit();self.username.setPlaceholderText("Music Assistant username")
        self.password=QLineEdit();self.password.setEchoMode(QLineEdit.EchoMode.Password)
        fields.addRow("Username",self.username);fields.addRow("Password",self.password)
        self.tabs.addTab(credentials,"Username & password")
        tk=QWidget();fields2=QFormLayout(tk);self.token=QLineEdit();self.token.setEchoMode(QLineEdit.EchoMode.Password)
        self.token.setPlaceholderText("Paste your own Music Assistant token")
        fields2.addRow("Session / API token",self.token)
        help=label("Use a token you created in Music Assistant settings, if you normally sign in with Home Assistant.","meta");help.setWordWrap(True);fields2.addRow(help)
        self.tabs.addTab(tk,"Existing token")
        self.remember=QCheckBox("Remember this device in the OS credential store");self.remember.setChecked(True)
        form.addWidget(self.remember);buttons=QDialogButtonBox(QDialogButtonBox.StandardButton.Ok|QDialogButtonBox.StandardButton.Cancel)
        buttons.button(QDialogButtonBox.StandardButton.Ok).setText("Sign in");buttons.accepted.connect(self.accept);buttons.rejected.connect(self.reject);form.addWidget(buttons)
    def clear_secrets(self):
        self.password.clear(); self.token.clear()
class Main(QMainWindow,ItemActions):
    def __init__(self,api=None,auto_connect=True,parent=None,server=None,config_dir=None):
        super().__init__(parent,Qt.WindowType.Widget if parent else Qt.WindowType.Window)
        self.api=api or Api(self,server=server,config_dir=config_dir)
        self.setWindowTitle("Music Assistant — Native")
        self.setWindowIcon(QIcon.fromTheme("music-assistant",QIcon.fromTheme("multimedia-player")))
        self.setMinimumSize(0,0) if parent else self.setMinimumSize(320,500);self.resize(1320,810);self.compact=None
        self.players={};self.queues={};self.player_id="";self.current_queue={};self.hosts={};self.sections={};self.dj_status={};self.action_providers=set()
        self.page="Playlists";self.offset=0;self.collection=None;self.library_generation=0;self.library_history=[]
        self.artist_tab="Albums";self.artist_source="Saved library";self.artist_detail=None;self.artist_cache=OrderedDict()
        self.queue_generation=0;self.queue_offset=0;self.queue_id="";self.loading_players=False
        self.login=None;self._image_url=None;self._image_reply=None;self._now_playing=None
        self.net=QNetworkAccessManager(self)
        self._art_cache=OrderedDict();self._art_pending={};self._art_failed=OrderedDict()
        self.build()
        self.api.ready.connect(self.on_ready);self.api.status.connect(self.status.setText)
        self.api.auth_needed.connect(self.show_login);self.api.event.connect(self.server_event)
        self.api.error.connect(self.note)
        if hasattr(self.api,"setup_needed"):self.api.setup_needed.connect(self.setup_server)
        self.tick=QTimer(self);self.tick.timeout.connect(self.render_progress);self.tick.start(1000)
        self.poll=QTimer(self);self.poll.timeout.connect(self.refresh_players);self.poll.start(12000)
        self.queue_timer=QTimer(self);self.queue_timer.setSingleShot(True);self.queue_timer.timeout.connect(self.load_queue)
        self.search_timer=QTimer(self);self.search_timer.setSingleShot(True);self.search_timer.timeout.connect(self.search_now)
        self.refresh_enable()
        if auto_connect:QTimer.singleShot(120,self.api.connect)
    def build(self):
        root=QWidget();self.root=root;root.setSizePolicy(QSizePolicy.Policy.Ignored,QSizePolicy.Policy.Ignored);self.scroll=QScrollArea();self.scroll.setWidgetResizable(True);self.scroll.setFrameShape(QFrame.Shape.NoFrame);self.scroll.setHorizontalScrollBarPolicy(Qt.ScrollBarPolicy.ScrollBarAlwaysOff);self.scroll.setWidget(root);self.setCentralWidget(self.scroll);QScroller.grabGesture(self.scroll.viewport(),QScroller.ScrollerGestureType.TouchGesture);v=QVBoxLayout(root);self.root_layout=v;v.setContentsMargins(11,10,11,9);v.setSpacing(8)
        top=QHBoxLayout();self.top_row=top;title=label("MUSIC ASSISTANT","brand");top.addWidget(title)
        self.tagline=label("Native music controls","caps");top.addWidget(self.tagline);top.addStretch(1)
        self.status=label("Not connected","meta");top.addWidget(self.status)
        top.addWidget(button("HAMC",self.open_big_picture));self.signin=button("Connect / setup",self.retry_login);top.addWidget(self.signin);v.addLayout(top);v.addWidget(Separator());self.touch_nav=QComboBox();self.touch_nav.addItems(PAGES);self.touch_nav.hide();v.addWidget(self.touch_nav)
        split=QSplitter(Qt.Orientation.Horizontal);v.addWidget(split,1);self.split=split
        side=QFrame();self.side=side;side.setObjectName("side");sv=QVBoxLayout(side);sv.setContentsMargins(7,8,7,7);sv.addWidget(label("LIBRARY","caps"))
        self.nav=QListWidget();
        for i,page in enumerate(PAGES):
            item=QListWidgetItem(f"{i+1:02}  {page}");item.setData(Qt.ItemDataRole.UserRole,page);self.nav.addItem(item)
        self.nav.setMinimumWidth(102);self.nav.setMaximumWidth(150);sv.addWidget(self.nav,1);self.nav.setCurrentRow(0)
        sv.addWidget(label("OUTPUT: server-managed","meta"));split.addWidget(side)
        library=QWidget();self.library_widget=library;lv=QVBoxLayout(library);lv.setContentsMargins(6,0,6,0);lv.setSpacing(6)
        head=QHBoxLayout();self.back=button("← Back",self.back_page);self.back.hide();head.addWidget(self.back)
        self.heading=label("Playlists","section");head.addWidget(self.heading,1)
        self.refresh=button("Refresh",self.load_library);head.addWidget(self.refresh);self.moreitem=button("⋯ More",lambda:self.show_item_actions());self.moreitem.setAccessibleName("More actions for selected media");head.addWidget(self.moreitem);lv.addLayout(head)
        self.subtitle=label("Your server library • playlists are the default landing page","meta");self.subtitle.setWordWrap(True);lv.addWidget(self.subtitle)
        self.artist_panel=ArtistPanel(self);lv.addWidget(self.artist_panel)
        filterrow=QHBoxLayout();self.filterrow=filterrow;self.search=QLineEdit();self.search.setPlaceholderText("Filter this library…");filterrow.addWidget(self.search,1)
        self.category=QComboBox();self.category.addItems(LIBRARIES);self.category.setCurrentText("Tracks");self.category.hide();filterrow.addWidget(self.category)
        self.find=button("Search",self.search_now);filterrow.addWidget(self.find);lv.addLayout(filterrow)
        self.search_controls=QWidget();sr=QHBoxLayout(self.search_controls);sr.setContentsMargins(0,0,0,0);sr.setSpacing(6)
        self.search_source=QComboBox();self.search_source.addItems(SEARCH_SOURCES);self.search_source.setAccessibleName("Search source");self.search_source.setMinimumWidth(0);sr.addWidget(self.search_source,1)
        self.search_type=QComboBox();self.search_type.addItems(SEARCH_TYPES);self.search_type.setAccessibleName("Search media type");self.search_type.setMinimumWidth(0);sr.addWidget(self.search_type,1)
        self.search_source.currentTextChanged.connect(self.search_source_changed);self.search_type.currentTextChanged.connect(self.search_type_changed);self.search_controls.hide();lv.addWidget(self.search_controls)
        self.library_model=Rows();self.library_model.artwork=self.row_art;self.library=table(self.library_model);lv.addWidget(self.library,1);self.library.setContextMenuPolicy(Qt.ContextMenuPolicy.CustomContextMenu);self.library.customContextMenuRequested.connect(self.item_context)
        pages=QHBoxLayout();self.pagesrow=pages;self.prev_page=button("‹ Previous page",lambda:self.change_page(-1));pages.addWidget(self.prev_page)
        self.page_label=label("Page 1","meta");pages.addWidget(self.page_label,1,Qt.AlignmentFlag.AlignCenter)
        self.next_page=button("Next page ›",lambda:self.change_page(1));pages.addWidget(self.next_page);lv.addLayout(pages)
        self.selection_info=label("Select a playlist, album, artist, track or station.","meta");self.selection_info.setWordWrap(True);lv.addWidget(self.selection_info)
        ar=QHBoxLayout();self.actionrow=ar;self.openitem=button("Open",self.open_item);self.playitem=button("Play now",lambda:self.play_item("play"),True)
        self.shuffleitem=button("Shuffle + play",lambda:self.play_item("replace",True));ar.addWidget(self.openitem);ar.addWidget(self.playitem);ar.addWidget(self.shuffleitem);lv.addLayout(ar)
        ar2=QHBoxLayout();self.actionrow2=ar2;self.nextitem=button("Play next",lambda:self.play_item("next"));self.enqueue=button("Add to queue",lambda:self.play_item("add"));self.favorite=button("♡ Favorite",self.toggle_fav)
        ar2.addWidget(self.nextitem);ar2.addWidget(self.enqueue);ar2.addWidget(self.favorite);lv.addLayout(ar2)
        split.addWidget(library)
        right=QFrame();self.right=right;right.setObjectName("side");rv=QVBoxLayout(right);rv.setContentsMargins(8,8,8,8);rv.setSpacing(6)
        rv.addWidget(label("PLAYBACK QUEUE","caps"));self.queue_heading=label("Select a player","section");rv.addWidget(self.queue_heading)
        self.queue_status=label("Waiting for connection","meta");self.queue_status.setWordWrap(True);rv.addWidget(self.queue_status)
        self.queue_model=Rows("queue");self.queue_model.artwork=self.row_art;self.queue_table=table(self.queue_model);self.queue_table.setColumnWidth(1,100);self.queue_table.setColumnWidth(2,57);rv.addWidget(self.queue_table,1)
        qr=QHBoxLayout();self.queue_prev=button("‹",lambda:self.change_queue_page(-1));qr.addWidget(self.queue_prev)
        self.queue_page_label=label("1","meta");qr.addWidget(self.queue_page_label,1,Qt.AlignmentFlag.AlignCenter)
        self.queue_next=button("›",lambda:self.change_queue_page(1));qr.addWidget(self.queue_next);rv.addLayout(qr)
        qr=QHBoxLayout();self.queue_play=button("Play",self.play_queue);self.queue_remove=button("Remove",self.remove_queue);self.queue_clear=button("Clear",self.clear_queue)
        for b in [self.queue_play,self.queue_remove,self.queue_clear]:qr.addWidget(b)
        rv.addLayout(qr)
        rv.addWidget(label("AI DJ HOST","caps"));self.djrow=QHBoxLayout();self.host_combo=QComboBox();self.host_combo.addItem("No DJ",None);self.djrow.addWidget(self.host_combo,1)
        self.dj_apply=button("Apply DJ",self.apply_dj);self.dj_apply.setToolTip("Apply host to selected player");self.djrow.addWidget(self.dj_apply);rv.addLayout(self.djrow)
        self.djrow2=QHBoxLayout();self.dj_status_label=label("AI DJ status unavailable","meta");self.dj_status_label.setWordWrap(True);self.djrow2.addWidget(self.dj_status_label,1)
        self.dj_details=button("Host details",lambda:self.nav.setCurrentRow(PAGES.index("AI Radio")));self.djrow2.addWidget(self.dj_details);rv.addLayout(self.djrow2)
        split.addWidget(right);split.setSizes([163,750,360]);split.setStretchFactor(0,0);split.setStretchFactor(1,1);split.setStretchFactor(2,1);right.setMinimumWidth(245)
        bar=QFrame();self.bar=bar;bar.setObjectName("bar");bv=QVBoxLayout(bar);bv.setContentsMargins(9,7,9,6);bv.setSpacing(5)
        row=QHBoxLayout();self.playerrow=row;self.art=ArtworkLabel();self.art.activated.connect(self.open_now_playing);self.art.setFixedSize(41,41);row.addWidget(self.art)
        text=QVBoxLayout();self.track=label("Nothing playing","track");self.track.setWordWrap(True);self.artist=label("Select a player","meta");self.artist.setWordWrap(True);text.addWidget(self.track);text.addWidget(self.artist);row.addLayout(text,3)
        self.previous=button("⏮",lambda:self.control("previous"));self.pause=button("▶ Play",lambda:self.control("play_pause"),True);self.next=button("⏭",lambda:self.control("next"));self.stop=button("■",lambda:self.control("stop"))
        self.transportrow=QHBoxLayout();
        self.lyrics=button("Lyrics",self.show_lyrics);self.lyrics.setToolTip("Show lyrics for the current track")
        for b in [self.previous,self.pause,self.next,self.stop,self.lyrics]:self.transportrow.addWidget(b)
        row.addLayout(self.transportrow)
        self.outputrow=QHBoxLayout();self.outputrow.addWidget(label("Player","caps"));self.player_combo=QComboBox();self.player_combo.setMinimumWidth(102);self.outputrow.addWidget(self.player_combo,2);row.addLayout(self.outputrow)
        bv.addLayout(row)
        second=QHBoxLayout();self.controlrow=second;self.seekrow=QHBoxLayout();second.addLayout(self.seekrow,3);self.time_current=label("0:00","meta");self.seekrow.addWidget(self.time_current)
        self.seek=QSlider(Qt.Orientation.Horizontal);self.seek.setRange(0,1);self.seekrow.addWidget(self.seek,3)
        self.time_total=label("—","meta");self.seekrow.addWidget(self.time_total)
        self.shuffle=button("Shuffle",self.toggle_shuffle);self.shuffle.setCheckable(True)
        self.repeat=button("Repeat: Off",self.cycle_repeat);self.crossfade=button("Fade",self.toggle_fade);self.crossfade.setCheckable(True)
        self.autoplay=button("Auto",self.toggle_auto);self.autoplay.setCheckable(True)
        self.moderow=QHBoxLayout();
        for b in [self.shuffle,self.repeat,self.crossfade,self.autoplay]: self.moderow.addWidget(b)
        second.addLayout(self.moderow)
        self.volrow=QHBoxLayout();self.volrow.addWidget(label("Volume","caps"));self.mute=button("Mute",self.toggle_mute);self.mute.setCheckable(True);self.volrow.addWidget(self.mute)
        self.volume=QSlider(Qt.Orientation.Horizontal);self.volume.setRange(0,100);self.volume.setMinimumWidth(85);self.volume.setMaximumWidth(125);self.volrow.addWidget(self.volume)
        self.volume_num=label("—","meta");self.volrow.addWidget(self.volume_num);second.addLayout(self.volrow);bv.addLayout(second);v.addWidget(bar);v.addWidget(Separator(True))
        self.nav.currentRowChanged.connect(lambda i:(self.touch_nav.setCurrentIndex(i),self.navigate(PAGES[i])) if 0<=i<len(PAGES) else None)
        self.touch_nav.currentIndexChanged.connect(self.nav.setCurrentRow)
        self.search.returnPressed.connect(self.search_now);self.search.textEdited.connect(self.filter_changed)
        self.category.currentTextChanged.connect(lambda _:self.search_now() if self.page=="Favorites" else None)
        self.library.selectionModel().selectionChanged.connect(self.update_selection)
        self.library.doubleClicked.connect(lambda _:self.open_item() if self.selected().get("media_type") in COLLECTIONS or self.page=="AI Radio" else self.play_item("play"))
        self.queue_table.selectionModel().selectionChanged.connect(self.refresh_enable)
        self.queue_table.doubleClicked.connect(lambda _:self.play_queue())
        self.player_combo.currentIndexChanged.connect(self.player_selected)
        self.seek.sliderReleased.connect(lambda:self.control("seek",position=self.seek.value()))
        self.seek.sliderMoved.connect(lambda v:self.time_current.setText(time_fmt(v)))
        self.volume.sliderReleased.connect(lambda:self.control("volume_set",volume_level=self.volume.value()))
        self.volume.sliderMoved.connect(lambda v:self.volume_num.setText(f"{v}%"))
    def resizeEvent(self,event):
        super().resizeEvent(event)
        if hasattr(self,"split"):
            self.adapt_layout(event.size().width())
            self.root.setMaximumHeight(16777215 if self.compact else max(484,event.size().height()-18))
    def adapt_layout(self,width):
        compact=width<760
        if compact==self.compact:return
        self.compact=compact
        direction=QBoxLayout.Direction.TopToBottom if compact else QBoxLayout.Direction.LeftToRight
        for r in (self.top_row,self.playerrow,self.controlrow,self.actionrow,self.actionrow2,self.filterrow,self.pagesrow,self.moderow,self.djrow,self.djrow2):r.setDirection(direction)
        self.side.setVisible(not compact);self.touch_nav.setVisible(compact);self.tagline.setVisible(not compact)
        self.split.setOrientation(Qt.Orientation.Vertical if compact else Qt.Orientation.Horizontal)
        self.right.setMinimumWidth(0 if compact else 184)
        if compact:
            self.library.setColumnHidden(1,True);self.library.setColumnHidden(2,True);self.queue_table.setColumnHidden(1,True)
        else:
            self.library.setColumnHidden(1,False);self.library.setColumnHidden(2,False);self.queue_table.setColumnHidden(1,False)
        self.library.setMinimumHeight(280 if compact else 0)
        self.queue_table.setMinimumHeight(190 if compact else 0)
        self.split.setMinimumHeight(920 if compact else 0)
        self.root.setMinimumHeight(2130 if compact else 484)
        self.root_layout.removeWidget(self.bar)
        if compact:
            self.root_layout.insertWidget(3,self.bar)
            self.split.setSizes([0,640,480])
        else:
            self.root_layout.insertWidget(self.root_layout.count()-1,self.bar)
            self.split.setSizes([122,750,270])
        self.setProperty("maPortrait",compact)
        # Re-polish descendant selectors on a width-class change; retain the
        # station's current host-supplied theme.
        if self.styleSheet():self.setStyleSheet(self.styleSheet())
        # These are the station's own touch targets; do not scale another station
        # or a separately opened Now Playing dialog.
        for b in self.root.findChildren(QPushButton):b.setMinimumHeight(49 if compact else 18)
        self.art.setFixedSize(54 if compact else 41,54 if compact else 41)
        self.player_combo.setMinimumWidth(135 if compact else 102)
        for table_view in (self.library,self.queue_table):
            table_view.verticalHeader().setDefaultSectionSize(48 if compact else 29)
            table_view.setIconSize(QSize(32,32) if compact else QSize(24,24))
        self.touch_nav.setMinimumHeight(52)
        self.player_combo.setMinimumHeight(49 if compact else 18)
        self.scroll.setVerticalScrollBarPolicy(Qt.ScrollBarPolicy.ScrollBarAsNeeded)
    def note(self,msg):
        self.statusBar().showMessage(str(msg),9000)
    def setup_server(self):
        server,ok=QInputDialog.getText(self,"Music Assistant server","HTTPS server origin",text=getattr(self.api,"server","") or "")
        if not ok:return
        try:
            endpoint=normalize_server(server)
            self.players={};self.queues={};self.player_id="";self.current_queue={};self.queue_id=""
            self.library_model.reset([]);self.queue_model.reset([]);self.refresh_enable()
            self.api.configure_server(endpoint)
        except (ValueError,OSError) as e:self.note(str(e))
    def retry_login(self):
        if self.api.authenticated:
            self.setup_server()
        elif self.api.connected:self.show_login("Sign in to Music Assistant.")
        else:self.setup_server()
    def show_login(self,message):
        if self.login and self.login.isVisible():return
        d=Login(message,getattr(self.api,"server",""),self);self.login=d
        def accepted():
            if d.tabs.currentIndex()==1:
                token=d.token.text().strip();remember=d.remember.isChecked();d.clear_secrets()
                if token:self.api.authenticate(token,remember)
                else:self.show_login("Please enter a Music Assistant session token.")
            else:
                user=d.username.text().strip();password=d.password.text();remember=d.remember.isChecked();d.clear_secrets()
                if user and password:self.api.login(user,password,remember)
                else:self.show_login("Enter both username and password.")
        d.accepted.connect(accepted);d.rejected.connect(lambda:d.clear_secrets());d.finished.connect(lambda _:(setattr(self,"login",None),QTimer.singleShot(0,d.deleteLater)))
        d.open()
    def on_ready(self,info):
        self.signin.setText("Server setup")
        self.status.setText(f"Connected · MA {info.get('server_version','')}")
        self.load_library();self.refresh_players();self.load_hosts();self.load_action_providers();self.refresh_enable()
    def call(self,cmd,args=None,done=None,quiet=False):
        return self.api.call(cmd,args,done, (lambda _:None) if quiet else self.note)
    def mutate(self,cmd,args=None,after=None):
        if not self.api.authenticated:return self.note("Sign in first.")
        def got(_):
            self.note("Command accepted by Music Assistant.")
            if after:after()
            QTimer.singleShot(400,self.refresh_players)
        return self.call(cmd,args,got)
    def refresh_players(self):
        if not self.api.authenticated or self.loading_players:return
        self.loading_players=True
        def pgot(result):
            self.loading_players=False
            self.players={x["player_id"]:x for x in (result or []) if isinstance(x,dict) and x.get("player_id")}
            self.render_players()
        self.api.call("players/all",{},pgot,lambda _:setattr(self,"loading_players",False))
        self.call("player_queues/all",{},self.queues_got,quiet=True)
    def queues_got(self,result):
        self.queues={x["queue_id"]:x for x in (result or []) if isinstance(x,dict) and x.get("queue_id")}
        self.render_player()
    def render_players(self):
        old=self.player_id
        players=[p for p in self.players.values() if not p.get("hide_in_ui") and not p.get("private") and p.get("enabled",True)]
        players.sort(key=lambda x:(not x.get("available"),x.get("name","").lower()))
        stored=self.api.settings.player(self.api.server) if hasattr(self.api,"settings") else ""
        player_ids=[x["player_id"] for x in players]
        desired=old if old in player_ids else stored if stored in player_ids else ""
        if not desired:desired=next((x["player_id"] for x in players if x.get("available")),"")
        self.player_combo.blockSignals(True);self.player_combo.clear()
        for p in players:self.player_combo.addItem(p.get("name","Player")+("" if p.get("available") else " (offline)"),p["player_id"])
        self.player_combo.setCurrentIndex(self.player_combo.findData(desired));self.player_combo.blockSignals(False)
        self.player_id=desired;self.render_player()
    def player_selected(self,*_):
        self.player_id=self.player_combo.currentData() or "";self.queue_offset=0;self.render_player();self.load_queue()
        if self.player_id and hasattr(self.api,"settings"):
            try:self.api.settings.save_player(self.api.server,self.player_id)
            except OSError:self.note("Unable to save player preference.")
    def current_player(self):return self.players.get(self.player_id,{})
    def render_player(self):
        p=self.current_player();q=queue_for(p,self.queues);newqid=q.get("queue_id") or self.player_id
        self.current_queue=q
        if self.queue_id!=newqid:
            self.queue_id=newqid;self.queue_offset=0;self.queue_model.reset([]);self.load_queue()
        self.queue_heading.setText(str(p.get("name") or "No player"))
        self.queue_status.setText(f"{q.get('items',0)} items • {q.get('state',p.get('playback_state','idle')).title()}" if p else "Select an available player")
        media=p.get("current_media") or {}
        current=q.get("current_item") or {}
        item=current.get("media_item") or {}
        use_queue=bool(q.get("active",False) and current)
        self.track.setText((item_name(current) if use_queue else media.get("title")) or "Nothing playing")
        self.artist.setText((item_artist(item) if use_queue else media.get("artist")) or (p.get("name") or "Select player"))
        self.pause.setText("⏸ Pause" if p.get("playback_state")=="playing" else "▶ Play")
        if not self.volume.isSliderDown():
            self.volume.setValue(int(p.get("volume_level") or 0));self.volume_num.setText(f"{p.get('volume_level')}%" if p.get("volume_level") is not None else "—")
        self.mute.setChecked(bool(p.get("volume_muted")))
        self.shuffle.setChecked(bool(q.get("shuffle_enabled")));self.shuffle.setText("Smart shuffle" if q.get("smart_shuffle_active") else "Shuffle")
        self.repeat.setText("Repeat: "+str(q.get("repeat_mode") or "off").capitalize())
        self.crossfade.setChecked(bool(q.get("crossfade_enabled")));self.crossfade.setText("Smart Fade" if q.get("smart_fades_active") else "Fade")
        self.autoplay.setChecked(bool(q.get("autoplay_enabled")))
        self.render_progress();self.render_dj();self.show_art(self.art_url(item if use_queue else media,256) or self.art_url(current,256) or self.art_url(media,256));self.refresh_enable()
        # Repaint current queue affordance without dropping selection.
        idx=q.get("current_index");changed=False
        for j,x in enumerate(self.queue_model.rows):
            cur=idx==self.queue_offset+j
            if x.get("_current")!=cur:x["_current"]=cur;changed=True
        if changed and self.queue_model.rows:self.queue_model.dataChanged.emit(self.queue_model.index(0,0),self.queue_model.index(len(self.queue_model.rows)-1,2))
    def art_url(self,item,size):
        return image_proxy(item,getattr(self.api,"server",None),size)
    def row_art(self,row):
        url=self.art_url(row.get("media_item") or row,80) or self.art_url(row,80)
        if not url:return None
        cached=self._art_cache.get(url)
        if cached is not None:
            self._art_cache.move_to_end(url)
            return QIcon(cached)
        self.request_art(url)
        return None
    def _art_repaint(self):
        for model in (self.library_model,self.queue_model):
            if model.rowCount():model.dataChanged.emit(model.index(0,0),model.index(model.rowCount()-1,0),[Qt.ItemDataRole.DecorationRole])
        pix=self._art_cache.get(self._image_url)
        if pix is not None:self.art.setPixmap(pix.scaled(self.art.size(),Qt.AspectRatioMode.KeepAspectRatio,Qt.TransformationMode.SmoothTransformation))
        if self._now_playing is not None:self._now_playing.refresh_art()
        self.artist_panel.refresh_photos()
    def request_art(self,url):
        if not url or url in self._art_pending:return
        if time.monotonic()-self._art_failed.get(url,-1000)<60:return
        if len(self._art_pending)>=6 and url!=self._image_url and (self._now_playing is None or url!=self._now_playing.art_url):return
        req=QNetworkRequest(QUrl(url))
        req.setAttribute(QNetworkRequest.Attribute.RedirectPolicyAttribute,QNetworkRequest.RedirectPolicy.ManualRedirectPolicy)
        req.setTransferTimeout(5000)
        reply=self.net.get(req);reply.setReadBufferSize(1000001);self._art_pending[url]=reply
        buf=bytearray()
        def read():
            buf.extend(bytes(reply.readAll()))
            if len(buf)>1000000:reply.abort()
        def finish():
            read()
            self._art_pending.pop(url,None)
            valid=reply.error()==reply.NetworkError.NoError and reply.attribute(QNetworkRequest.Attribute.HttpStatusCodeAttribute)==200 and 0<len(buf)<=1000000
            pix=None
            if valid:
                data=QBuffer();data.setData(QByteArray(bytes(buf)));data.open(QIODevice.OpenModeFlag.ReadOnly)
                reader=QImageReader(data);size=reader.size()
                if size.isValid() and 0<size.width()<=512 and 0<size.height()<=512:
                    image=reader.read()
                    if not image.isNull():pix=QPixmap.fromImage(image)
            if pix is not None:
                self._art_cache[url]=pix;self._art_cache.move_to_end(url)
                while len(self._art_cache)>96:self._art_cache.popitem(last=False)
            else:
                self._art_failed[url]=time.monotonic()
                while len(self._art_failed)>96:self._art_failed.popitem(last=False)
            reply.deleteLater()
            self._art_repaint()
        reply.readyRead.connect(read);reply.finished.connect(finish)
    def show_art(self,url):
        if url!=self._image_url:
            self._image_url=url;self.art.clear();self.art.setText("♪")
        pix=self._art_cache.get(url)
        if pix is not None:self.art.setPixmap(pix.scaled(self.art.size(),Qt.AspectRatioMode.KeepAspectRatio,Qt.TransformationMode.SmoothTransformation))
        elif url:self.request_art(url)
    def open_now_playing(self):
        if self._now_playing is not None:
            self._now_playing.show();self._now_playing.raise_();self._now_playing.activateWindow();return
        dialog=NowPlayingDialog(self);self._now_playing=dialog
        dialog.finished.connect(lambda *_:setattr(self,"_now_playing",None) if self._now_playing is dialog else None)
        dialog.show();dialog.sync()
    def sync_now_playing(self):
        if self._now_playing is not None:self._now_playing.sync()
    def show_lyrics(self):
        if not self.api.authenticated:return
        track=lyrics_track(self.current_queue)
        if not track:return
        if getattr(self,"_lyrics_dialog",None) is not None:
            self._lyrics_dialog.close()
        dialog=QDialog(self);self._lyrics_dialog=dialog
        dialog.setWindowTitle("Lyrics");dialog.setAttribute(Qt.WidgetAttribute.WA_DeleteOnClose);dialog.resize(510,560)
        layout=QVBoxLayout(dialog);title=label(item_name(track)[:100],"section");title.setTextFormat(Qt.TextFormat.PlainText);title.setWordWrap(True);layout.addWidget(title)
        info=label("Lyrics","meta");layout.addWidget(info)
        content=QPlainTextEdit();content.setReadOnly(True);content.setPlainText("Loading lyrics from Music Assistant…");layout.addWidget(content,1)
        close=QDialogButtonBox(QDialogButtonBox.StandardButton.Close);close.rejected.connect(dialog.close);layout.addWidget(close)
        dialog.finished.connect(lambda *_:setattr(self,"_lyrics_dialog",None) if getattr(self,"_lyrics_dialog",None) is dialog else None)
        dialog.open()
        def show(result=None):
            if getattr(self,"_lyrics_dialog",None) is not dialog:return
            status,lyrics=lyrics_display(track,result)
            info.setText(status);content.setPlainText(lyrics or "No lyrics are available for this track from Music Assistant.")
        def failed(_):
            if getattr(self,"_lyrics_dialog",None) is dialog:content.setPlainText("Lyrics are unavailable right now. Music Assistant could not return them.")
        if lyrics_display(track)[1]:show();return
        if len(json.dumps(track))>128000:failed(None);return
        # Explicit request only: use the MA metadata API and its configured providers.
        self.api.call("metadata/get_track_lyrics",{"track":track},show,failed)
    def render_progress(self):
        if self.seek.isSliderDown():return
        p=self.current_player();q=self.current_queue;m=p.get("current_media") or {};cur=q.get("current_item") or {}
        use_queue=q.get("active",False) and bool(cur)
        elapsed=q.get("elapsed_time",0) if use_queue else m.get("elapsed_time",p.get("elapsed_time"))
        last=q.get("elapsed_time_last_updated") if use_queue else m.get("elapsed_time_last_updated",p.get("elapsed_time_last_updated"))
        state=q.get("state") if use_queue else p.get("playback_state")
        duration=cur.get("duration") if use_queue else m.get("duration")
        elapsed=elapsed or 0
        if state=="playing" and isinstance(last,(float,int)):elapsed+=max(0,time.time()-last)
        if duration:elapsed=min(elapsed,duration)
        self.seek.setRange(0,max(1,int(duration or 0)));self.seek.setValue(int(elapsed))
        self.time_current.setText(time_fmt(elapsed));self.time_total.setText(time_fmt(duration))
        self.seek.setEnabled(bool(duration and p.get("available") and self.api.authenticated))
        self.sync_now_playing()
    def server_event(self,msg):
        e=msg.get("event");oid=msg.get("object_id");data=msg.get("data")
        if e in ("player_added","player_updated") and isinstance(data,dict):
            pid=data.get("player_id") or oid
            if pid:self.players[pid]=data;self.render_players()
        elif e=="player_removed":
            self.players.pop(oid,None);self.render_players()
        elif e in ("queue_added","queue_updated") and isinstance(data,dict):
            qid=data.get("queue_id") or oid
            if qid:self.queues[qid]=data;self.render_player()
        elif e=="queue_items_updated" and oid==self.queue_id:self.queue_timer.start(250)
        elif e=="queue_time_updated" and oid==self.queue_id and isinstance(data,(int,float)):
            q=self.queues.get(oid)
            if q:q["elapsed_time"]=data;q["elapsed_time_last_updated"]=time.time();self.render_progress()
        elif e=="provider_event" and isinstance(data,dict):
            name=data.get("event") or data.get("event_type") or data.get("type")
            if name in ("queue_dj_updated","hosts_updated","stations_updated","sections_updated") or "ai_radio" in str(oid):
                self.load_hosts()
                if self.page=="AI Radio":self.load_library()
    def control(self,command,**args):
        if not self.current_player().get("available"):return self.note("The selected player is unavailable.")
        self.mutate(*player_call(self.player_id,command,**args))
    def qcontrol(self,command,**args):
        if not self.queue_id or not self.current_player().get("available"):return self.note("No available queue.")
        self.mutate(*queue_call(self.queue_id,command,**args))
    def toggle_shuffle(self):self.qcontrol("shuffle",shuffle_enabled=not bool(self.current_queue.get("shuffle_enabled")))
    def toggle_fade(self):self.qcontrol("crossfade",crossfade_enabled=not bool(self.current_queue.get("crossfade_enabled")))
    def toggle_auto(self):self.qcontrol("autoplay",autoplay_enabled=not bool(self.current_queue.get("autoplay_enabled")))
    def cycle_repeat(self):
        modes=["off","all","one"];old=self.current_queue.get("repeat_mode","off");self.qcontrol("repeat",repeat_mode=modes[(modes.index(old)+1)%3] if old in modes else "off")
    def toggle_mute(self):self.control("volume_mute",muted=not bool(self.current_player().get("volume_muted")))
    def load_queue(self):
        if not self.api.authenticated or not self.queue_id:return
        self.queue_generation+=1;g=self.queue_generation;qid=self.queue_id;offset=self.queue_offset
        def got(result):
            if g!=self.queue_generation or qid!=self.queue_id:return
            r=list(result or []);curr=self.current_queue.get("current_index")
            for i,x in enumerate(r):
                if isinstance(x,dict):x["_current"]=curr==offset+i
            self.queue_model.reset(r);self.queue_page_label.setText(f"{offset//QUEUE_PAGE+1}");self.refresh_enable()
        self.call("player_queues/items",{"queue_id":qid,"limit":QUEUE_PAGE,"offset":offset},got,quiet=True)
    def change_queue_page(self,delta):
        self.queue_offset=max(0,self.queue_offset+delta*QUEUE_PAGE);self.load_queue()
    def selected_queue(self):
        i=self.queue_table.currentIndex()
        return self.queue_model.at(i.row()) if i.isValid() else {}
    def play_queue(self):
        x=self.selected_queue()
        if x.get("queue_item_id"):self.qcontrol("play_index",index=x["queue_item_id"])
    def remove_queue(self):
        x=self.selected_queue()
        if x.get("queue_item_id"):self.qcontrol("delete_item",item_id_or_index=x["queue_item_id"])
    def clear_queue(self):
        if QMessageBox.question(self,"Clear queue?",f"Clear the queue on {self.current_player().get('name','selected player')}?")==QMessageBox.StandardButton.Yes:self.qcontrol("clear")
    def navigate(self,page):
        if not page:return
        self.search_timer.stop();self.library_history.clear()
        self.page=page;self.collection=None;self.artist_detail=None;self.offset=0;self.search.blockSignals(True);self.search.clear();self.search.blockSignals(False)
        self.heading.setText(page);self.back.hide();self.category.setVisible(page=="Favorites");self.search_controls.setVisible(page=="Search")
        self.search.setPlaceholderText("Search artists, albums, tracks, playlists…" if page=="Search" else "Filter this library…")
        self.search.setEnabled(page not in ("Settings","AI Radio","Recently played"));self.find.setEnabled(self.search.isEnabled())
        self.load_library()
    def filter_changed(self,_):
        if self.page!="Search" or self.collection:self.search_timer.start(380)
    def search_source_changed(self,source):
        if source=="Spotify" and self.search_type.currentText() in ("Genres","Radio"):
            self.search_type.setCurrentText("All media")
    def search_type_changed(self,kind):
        if kind in ("Genres","Radio") and self.search_source.currentText()!="Library":self.search_source.setCurrentText("Library")
    def search_now(self):self.offset=0;self.load_library()
    def change_page(self,delta):self.offset=max(0,self.offset+delta*PAGE);self.load_library()
    def load_library(self):
        if not self.api.authenticated:return
        self.library_generation+=1;g=self.library_generation
        self.subtitle.setText("Loading from Music Assistant…")
        self.library_model.reset([]);self.artist_panel.sync()
        def got(result):
            if g!=self.library_generation:return
            r=list(result or []) if isinstance(result,list) else []
            self.library_model.reset(r)
            self.subtitle.setText(f"{len(r)} items  •  "+(self.collection.get("name","Collection") if self.collection else self.page))
            self.page_label.setText(f"Page {self.offset//PAGE+1}");self.update_selection()
        if self.collection and self.collection.get("media_type")=="artist":
            item=self.collection;detail=self.artist_detail or item;tab=self.artist_tab;source=self.artist_source
            offset=self.offset;query=self.search.text().strip()
            cmd,args=listing_query(item,detail,source,tab,offset,PAGE,query)
            def fail(_):
                if g==self.library_generation:self.subtitle.setText("Artist results unavailable. Refresh to retry.");self.update_selection()
            def artist_rows(result):
                if g!=self.library_generation:return
                if not isinstance(result,list):fail(None);return
                if result or tab=="Albums" or offset:
                    got(result)
                    if not result:self.subtitle.setText("No albums on this page." if tab=="Albums" else "No tracks on this page.")
                    return
                fallback=fallback_query(item,detail,source,offset,query)
                if fallback:
                    request,ident=fallback
                    def searched(response):
                        if g!=self.library_generation:return
                        if not isinstance(response,dict):fail(None);return
                        rows=matching_tracks(response,ident);got(rows)
                        label="Spotify matching tracks (not a ranked list)" if tab=="Top tracks" else "Spotify matching tracks"
                        self.subtitle.setText(f"{label} · {len(rows)} exact artist matches · limited search; browse Albums for more." if rows else "No exact artist matches in Spotify's limited search; browse Albums for available releases.")
                    self.api.call("music/search",request,searched,fail)
                else:
                    got([])
                    self.subtitle.setText("No ranked top tracks available from this source." if tab=="Top tracks" else "No saved tracks credited to this artist; browse Albums or Spotify catalog." if source=="Saved library" else "No artist tracks available from this source.")
            self.api.call(cmd,args,artist_rows,fail);return
        if self.collection:
            cmd,args=collection_query(self.collection,self.offset)
            if self.search.text().strip():args["search"]=self.search.text().strip()
            self.call(cmd,args,got);return
        if self.page in LIBRARIES or self.page=="Favorites":
            cat=self.category.currentText() if self.page=="Favorites" else self.page
            cmd,args=library_query(cat,self.search.text().strip(),self.offset,self.page=="Favorites")
            self.call(cmd,args,got);return
        if self.page=="Search":
            term=self.search.text().strip()
            if not term:self.subtitle.setText("Enter an artist, track, album or playlist and press Search.");self.refresh_enable();return
            def results(res):
                combined=[]
                # Deterministic category groups; no provider or metadata is fabricated.
                for k in ("artists","albums","tracks","playlists","genres","radio"):
                    lst=(res or {}).get(k,[]) if isinstance(res,dict) else []
                    if isinstance(lst,list):combined.extend(lst)
                got(combined)
            self.call("music/search",search_query_args(term,self.search_source.currentText(),self.search_type.currentText()),results);return
        if self.page=="Recently played":
            self.call("music/recently_played_items",{"limit":PAGE},got);return
        if self.page=="AI Radio":
            def radio(res):
                items=[]
                for x in res or []:
                    if not isinstance(x,dict):continue
                    item=dict(x);item["_type"]="AI Radio show";item["media_type"]="radio";item["uri"]="ai_radio://radio/"+str(x.get("id"));item["_subtitle"]=self.hosts.get(x.get("host_id"),{}).get("name","AI host")
                    items.append(item)
                for hid,x in self.hosts.items():
                    item=dict(x);item["_type"]="DJ Host";item["_host"]=True;item["_subtitle"]="Select to view persona and sections";items.append(item)
                got(items)
            self.call("ai_radio/stations/list",{},radio);self.load_hosts(False);return
        if self.page=="Settings":
            got([{"name":"Music Assistant settings","_type":"Administration","_link":"/#/settings"},{"name":"AI Radio host/show editor","_type":"Advanced editor","_link":"/#/ai-radio"}])
            self.subtitle.setText("Playback and library control are native. Advanced provider/plugin settings open the existing web interface only on demand.");return
    def _library_snapshot(self):
        index=self.library.currentIndex()
        return {"page":self.page,"collection":self.collection,"offset":self.offset,
                "query":self.search.text(),"category":self.category.currentText(),"source":self.search_source.currentText(),"media_type":self.search_type.currentText(),
                "artist_tab":self.artist_tab,"artist_source":self.artist_source,"artist_detail":self.artist_detail,
                "rows":list(self.library_model.rows),"heading":self.heading.text(),
                "subtitle":self.subtitle.text(),"page_label":self.page_label.text(),
                "row":index.row() if index.isValid() else -1,"column":index.column() if index.isValid() else 0,
                "scroll":self.library.verticalScrollBar().value()}
    def back_page(self):
        if not self.library_history:return
        self.search_timer.stop()
        # Invalidate any in-flight child request so its response cannot replace the parent.
        self.library_generation+=1
        state=self.library_history.pop()
        self.page=state["page"];self.collection=state["collection"];self.offset=state["offset"];self.artist_tab=state.get("artist_tab","Albums");self.artist_source=state.get("artist_source","Saved library");self.artist_detail=state.get("artist_detail")
        self.search.blockSignals(True);self.search.setText(state["query"]);self.search.blockSignals(False)
        self.category.blockSignals(True);self.category.setCurrentText(state["category"]);self.category.blockSignals(False)
        self.category.setVisible(self.page=="Favorites" and not self.collection)
        self.search_controls.setVisible(self.page=="Search" and not self.collection)
        self.search_source.setCurrentText(state.get("source","Library + Spotify"));self.search_type.setCurrentText(state.get("media_type","All media"))
        self.search.setPlaceholderText("Search artists, albums, tracks, playlists…" if self.page=="Search" and not self.collection else "Filter this library…")
        self.heading.setText(state["heading"]);self.subtitle.setText(state["subtitle"]);self.page_label.setText(state["page_label"])
        self.back.setVisible(bool(self.library_history));self.library_model.reset(state["rows"])
        if 0<=state["row"]<self.library_model.rowCount():
            index=self.library_model.index(state["row"],state["column"])
            self.library.selectionModel().setCurrentIndex(index,QItemSelectionModel.SelectionFlag.ClearAndSelect|QItemSelectionModel.SelectionFlag.Rows)
        self.library.verticalScrollBar().setValue(state["scroll"])
        self.artist_panel.sync();self.update_selection()
    def selected(self):
        i=self.library.currentIndex();return self.library_model.at(i.row()) if i.isValid() else {}
    def update_selection(self,*_):
        x=self.selected()
        self.selection_info.setText((item_name(x)+"  •  "+(item_artist(x) or x.get("_subtitle") or x.get("provider") or x.get("_type") or "")) if x else "Select an item.")
        self.favorite.setText("♥ Remove favorite" if x.get("favorite") is True else "♡ Favorite")
        self.refresh_enable()
    def open_item(self):
        x=self.selected()
        if x.get("_link"):
            QDesktopServices.openUrl(QUrl(self.api.server+x["_link"]));return
        if x.get("_host"):
            self.host_details(x);return
        if self.page=="AI Radio":
            h=self.hosts.get(x.get("host_id"),{})
            QMessageBox.information(self,"AI Radio show",f"{item_name(x)}\nHost: {h.get('name','Unknown')}\nMax duration: {x.get('max_duration_minutes') or 'Unlimited'} minutes\nShuffle source: {bool(x.get('shuffle_source_tracks'))}")
            return
        if x.get("media_type") in COLLECTIONS:
            self.search_timer.stop();self.library_history.append(self._library_snapshot())
            self.collection=x;self.offset=0;self.heading.setText(item_name(x));self.back.show();self.category.hide();self.search_controls.hide()
            self.artist_tab="Albums";self.artist_detail=None;self.artist_source="Saved library"
            if x.get("media_type")=="artist":
                self.artist_detail=self.artist_cache.get(artist_identity(x),x)
                if x.get("provider")!="library" or (self.page=="Search" and self.search_source.currentText()!="Library" and spotify_identity(self.artist_detail)):
                    self.artist_source="Spotify catalog"
                self.load_artist_detail(x)
            self.search.blockSignals(True);self.search.clear();self.search.blockSignals(False);self.search.setPlaceholderText("Filter this library…")
            self.load_library()
    def load_artist_detail(self,item):
        key=artist_identity(item)
        if not all(key) or key in self.artist_cache:return
        def got(detail):
            if not isinstance(detail,dict):return
            self.artist_cache[key]=detail;self.artist_cache.move_to_end(key)
            while len(self.artist_cache)>12:self.artist_cache.popitem(last=False)
            if self.collection and artist_identity(self.collection)==key and self.collection.get("media_type")=="artist":
                self.artist_detail=detail;self.artist_panel.sync()
        self.call("music/artists/get",{"item_id":key[1],"provider_instance_id_or_domain":key[0],"allow_update_metadata":False},got,quiet=True)
    def choose_artist_tab(self,tab):
        if not self.collection or self.collection.get("media_type")!="artist" or tab==self.artist_tab:return
        self.search_timer.stop();self.artist_tab=tab;self.offset=0;self.search.blockSignals(True);self.search.clear();self.search.blockSignals(False);self.load_library()
    def choose_artist_source(self,source):
        if not self.collection or self.collection.get("media_type")!="artist" or source==self.artist_source:return
        self.search_timer.stop();self.artist_source=source;self.offset=0;self.search.blockSignals(True);self.search.clear();self.search.blockSignals(False);self.load_library()
    def play_item(self,option,shuffle=None):
        x=self.selected()
        if x.get("media_type")=="genre" or not x.get("uri") or not self.current_player().get("available"):return self.note("Select playable media and an available player.")
        self.mutate(*play_call(self.player_id,x["uri"],option,shuffle),after=lambda:QTimer.singleShot(350,self.load_queue))
    def toggle_fav(self):
        x=self.selected();uri=x.get("uri")
        if uri:self.mutate("music/favorites/set_item",{"item":uri,"favorite":None if x.get("favorite") is True else True},after=self.load_library)
    def load_hosts(self,refresh=True):
        if not self.api.authenticated:return
        def hosts(res):
            self.hosts={x["id"]:x for x in (res or []) if isinstance(x,dict) and x.get("id")}
            self.render_dj()
            if refresh and self.page=="AI Radio":self.load_library()
        self.call("ai_radio/hosts/list",{},hosts,quiet=True)
        self.call("ai_radio/sections/list",{},lambda x:setattr(self,"sections",{y["id"]:y for y in x or [] if isinstance(y,dict) and y.get("id")}),quiet=True)
        self.call("ai_radio/queue_dj/status",{},self.dj_got,quiet=True)
    def dj_got(self,res):
        self.dj_status=res if isinstance(res,dict) else {};self.render_dj()
    def render_dj(self):
        current=self.dj_status.get(self.queue_id,{})
        hostid=current.get("host_id");old=self.host_combo.currentData()
        self.host_combo.blockSignals(True);self.host_combo.clear();self.host_combo.addItem("No DJ",None)
        for hid,h in sorted(self.hosts.items(),key=lambda x:x[1].get("name","").lower()):self.host_combo.addItem(h.get("name","Host"),hid)
        chosen=old if old in self.hosts and self.host_combo.hasFocus() else hostid
        self.host_combo.setCurrentIndex(max(0,self.host_combo.findData(chosen)));self.host_combo.blockSignals(False)
        self.dj_status_label.setText("On air: "+self.hosts.get(hostid,{}).get("name",str(hostid)) if hostid else "No DJ currently assigned")
    def apply_dj(self):
        if not self.current_player().get("available") or not self.queue_id:return self.note("Select an available player.")
        self.mutate("ai_radio/queue_dj/set",{"queue_id":self.queue_id,"host_id":self.host_combo.currentData()},after=lambda:self.load_hosts(False))
    def host_details(self,h):
        ids=h.get("section_ids") or []
        sections=[self.sections.get(i,{}).get("name",str(i)) for i in ids]
        QMessageBox.information(self,item_name(h),f"Host: {item_name(h)}\nVoice engine: {h.get('tts_engine') or 'Default'}\nVoice: {(h.get('options') or {}).get('voice','Default')}\nSegments: {', '.join(sections) or 'None'}\n\n{h.get('instructions','')}")
    def refresh_enable(self,*_):
        authed=self.api.authenticated;avail=bool(authed and self.current_player().get("available"));q=bool(avail and self.queue_id)
        x=self.selected();selq=self.selected_queue();playable=bool(x.get("uri") and x.get("is_playable",True) and x.get("media_type")!="genre")
        for b in (self.previous,self.pause,self.next,self.stop):b.setEnabled(avail)
        self.lyrics.setEnabled(bool(authed and lyrics_track(self.current_queue)))
        self.volume.setEnabled(avail and self.current_player().get("volume_level") is not None)
        self.mute.setEnabled(avail and self.current_player().get("volume_muted") is not None)
        for b in (self.shuffle,self.repeat,self.autoplay):b.setEnabled(q)
        self.crossfade.setEnabled(q and self.current_queue.get("crossfade_available",True))
        self.dj_apply.setEnabled(q and bool(self.hosts));self.host_combo.setEnabled(q and bool(self.hosts))
        for b in (self.playitem,self.shuffleitem,self.nextitem,self.enqueue):b.setEnabled(avail and playable)
        self.favorite.setEnabled(authed and playable and self.page!="AI Radio");self.moreitem.setEnabled(bool(authed and x.get("uri")))
        self.openitem.setEnabled(authed and bool(x) and (x.get("media_type") in COLLECTIONS or self.page in ("AI Radio","Settings")))
        self.queue_play.setEnabled(q and bool(selq));self.queue_remove.setEnabled(q and bool(selq));self.queue_clear.setEnabled(q and bool(self.current_queue.get("items")))
        self.prev_page.setEnabled(authed and self.offset>0);self.next_page.setEnabled(authed and len(self.library_model.rows)>=PAGE and (self.collection or self.page not in ("Search","Recently played","AI Radio","Settings")))
        self.queue_prev.setEnabled(q and self.queue_offset>0);self.queue_next.setEnabled(q and self.queue_offset+QUEUE_PAGE<int(self.current_queue.get("items",0)))
        self.refresh.setEnabled(authed)
        self.artist_panel.sync();self.sync_now_playing()
    def open_big_picture(self):
        from .big_picture import open_big_picture
        return open_big_picture(self)
    def shutdown(self):
        from .big_picture import close_big_picture
        close_big_picture(self)
        if self._now_playing is not None:self._now_playing.close()
        for timer in (self.tick,self.poll,self.queue_timer,self.search_timer):timer.stop()
        if self.login:self.login.reject()
        self.api.close()
    def closeEvent(self,event):
        self.shutdown();super().closeEvent(event)
def launch_window(w,panel=False):
    w.showNormal()
    if panel:
        screen=w.screen()
        available=screen.availableGeometry() if screen else None
        w.resize(400,min(1280,available.height()) if available else 1280)
    else:w.resize(1320,810)
    w.show();w.raise_();w.activateWindow()
def main():
    app=QApplication(sys.argv);app.setApplicationName("Music Assistant Native");app.setDesktopFileName("haqt-music");app.setOrganizationName("Music Assistant Native")
    app.setStyleSheet(stylesheet(from_palette(app.palette()),media=True))
    panel="--panel" in sys.argv
    name="haqt-music-native-"+str(os.getuid())
    conn=QLocalSocket();conn.connectToServer(name)
    if conn.waitForConnected(300):
        conn.write(b"panel" if panel else b"desktop");conn.flush();conn.waitForBytesWritten(300);conn.disconnectFromServer();return
    server=QLocalServer();server.setSocketOptions(QLocalServer.SocketOption.UserAccessOption)
    if not server.listen(name):
        QLocalServer.removeServer(name)
        if not server.listen(name):raise RuntimeError("Cannot listen for native activation")
    w=Main()
    def incoming():
        socket=server.nextPendingConnection()
        def read():
            if socket.bytesAvailable():
                command=bytes(socket.readAll())
                if command in (b"panel",b"desktop"):launch_window(w,command==b"panel")
                socket.disconnectFromServer()
        socket.readyRead.connect(read)
        if socket.bytesAvailable():read()
    server.newConnection.connect(incoming)
    launch_window(w,panel)
    sys.exit(app.exec())
if __name__=="__main__":main()
