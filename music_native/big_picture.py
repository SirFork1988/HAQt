"""One-session, native Qt Big Picture Music Assistant presentation.

The dialog owns no MA connection, tokens or playback state. Shared models
and the existing Main panel perform every explicitly requested operation.
"""
from __future__ import annotations
from PySide6.QtCore import (Qt, QSize, QTimer, QEvent, QPoint, QRect, Signal,
                            QItemSelectionModel, QSignalBlocker, QSettings)
from PySide6.QtGui import QColor, QPainter, QFont, QPen, QFontMetrics, QIcon, QKeySequence, QShortcut
from PySide6.QtWidgets import (QApplication, QDialog, QWidget, QLabel, QPushButton, QLineEdit,
    QComboBox, QSlider, QStackedWidget, QVBoxLayout, QHBoxLayout, QBoxLayout, QGridLayout,
    QListView, QStyledItemDelegate, QStyle, QAbstractItemView, QFrame, QScrollArea,
    QSizePolicy, QScroller, QMessageBox)
from .ma_api import item_name,item_artist,SEARCH_SOURCES,SEARCH_TYPES
from .artist_browser import ArtistPanel
from .main import PAGES

BIG_STYLE = """
QDialog#haqtBigPicture, QWidget#bpRoot { background:#101a2c; color:#e7f0ff; }
QWidget { color:#e7f0ff; font-size:15px; background:transparent; }
QLabel { color:#f3f7ff; background:transparent; }
QLabel#bpBrand { font-size:23px; font-weight:800; color:#f4faff; }
QLabel#bpEyebrow { color:#8ac5fd; font-size:13px; font-weight:700; letter-spacing:2px; }
QLabel#bpTitle { color:white; font-size:35px; font-weight:800; }
QLabel#bpSubtitle { color:#a5bed8; font-size:18px; }
QLabel#bpHeading { color:#f2f7ff; font-size:25px; font-weight:700; }
QLabel#bpMuted { color:#a5b8d4; font-size:13px; }
QFrame#bpPanel { background:#182943; border:1px solid #294160; border-radius:14px; }
QLabel#bpArtwork { background:#1a3452; border:2px solid #365777; border-radius:16px; color:#7fc9ff; font-size:66px; }
QPushButton { background:#203a57; border:2px solid #375977; border-radius:9px; color:#f5faff; padding:4px 8px; min-height:38px; font-size:15px; font-weight:600; }
QPushButton:hover { background:#2d5779; border-color:#70c4ff; }
QPushButton:focus { background:#245b89; border:3px solid #8ed9ff; }
QPushButton:pressed { background:#17476f; }
QPushButton:checked { background:#1f78bf; border-color:#70c8ff; }
QPushButton#bpPrimary { background:#1f78c3; border-color:#66bdf5; color:white; }
QPushButton#bpPrimary:focus { background:#248bdc; border:3px solid #c2edff; }
QPushButton#bpExit { background:#263954; border-color:#536a87; }
QPushButton:disabled { background:#152237; border-color:#25344b; color:#788aa0; }
QComboBox, QLineEdit { background:#1a304a; color:#eff8ff; border:2px solid #385777; border-radius:8px; padding:5px; min-width:0px; min-height:36px; }
QComboBox:focus, QLineEdit:focus { border:3px solid #86d3ff; }
QComboBox QAbstractItemView { background:#203853; color:white; selection-background-color:#257abf; }
QComboBox:disabled, QLineEdit:disabled { color:#8294ad; }
QListView { background:#14243a; border:2px solid #294763; border-radius:12px; selection-background-color:#235983; outline:0; padding:0px; }
QListView:focus { border:2px solid #64bef5; }
QSlider::groove:horizontal { height:10px; background:#324d68; border-radius:5px; }
QSlider::sub-page:horizontal { background:#40a9ef; border-radius:5px; }
QSlider::handle:horizontal { background:#ccecff; border:2px solid #5ac5ff; border-radius:12px; width:24px; margin:-7px 0; }
QSlider:focus::handle:horizontal { background:white; border:3px solid #35a7ff; }
QSlider::handle:horizontal:disabled { background:#50647b; border-color:#50647b; }
QScrollArea { border:none; background:transparent; }
QScrollBar:vertical { background:#14243a; width:12px; border-radius:5px; }
QScrollBar::handle:vertical { background:#416582; min-height:24px; border-radius:5px; }
QScrollBar::add-line:vertical, QScrollBar::sub-line:vertical { height:0px; }
"""

# Presets change only HAMC, including the custom-painted card delegate.
# Values: hue, surface saturation, highlight saturation, darkness adjustment.
HAMC_THEMES={
    "Midnight Blue":(210,.55,.85,0),
    "Crimson Glass":(352,.48,.93,-.045),
    "Obsidian":(215,.06,.16,-.06),
    "Aurora":(165,.46,.81,-.015),
    "Amethyst":(276,.43,.84,-.015),
    "Golden Dusk":(42,.42,.87,-.022),
    "Forest":(105,.38,.76,-.027),
    "Deep Ocean":(190,.60,.89,-.028),
    "Slate":(217,.22,.52,.022),
    "Neon Violet":(310,.52,.96,-.035),
    "Copper":(22,.50,.88,-.02),
    "Rosewood":(329,.38,.69,-.015),
}
# Highlight fills remain dark enough to retain readable white text.
_HIGHLIGHT_FILLS={"#245b89","#1f78bf","#1f78c3","#248bdc","#257abf","#235983","#2b628f","#234564"}
def _contrast_white(c):
    def linear(x):return x/12.92 if x<=.04045 else ((x+.055)/1.055)**2.4
    return 1.05/(.05+.2126*linear(c.redF())+.7152*linear(c.greenF())+.0722*linear(c.blueF()))
def theme_color(name,color):
    name=name if name in HAMC_THEMES else "Midnight Blue"
    h,surface,accent,offset=HAMC_THEMES[name]
    c=QColor(color)
    if name=="Midnight Blue" and color not in _HIGHLIGHT_FILLS:return c.name()
    _,sat,light,_=c.getHslF()
    if name!="Midnight Blue":
        # Keep light foregrounds pastel and saturated accents vivid, low-light
        # panels near black. No compositing/transparency dependency.
        amount=surface if light<.39 else accent if light<.77 else min(accent,.42)
        if sat<.08 and light>.85:amount=0
        if light<.46:light=max(.035,min(.95,light+offset))
        c=QColor.fromHslF(h/360,amount,light)
    if color in _HIGHLIGHT_FILLS:
        hue,saturation,light,_=c.getHslF()
        while _contrast_white(c)<4.5 and light>.13:
            light-=.015;c=QColor.fromHslF(max(0,hue),saturation,light)
    return c.name()
def theme_stylesheet(name):
    import re
    return re.sub(r"#[0-9a-fA-F]{6}",lambda m:theme_color(name,m.group(0)),BIG_STYLE)

def _label(text="",name=None):
    w=QLabel(str(text));w.setTextFormat(Qt.TextFormat.PlainText)
    if name:w.setObjectName(name)
    w.setMinimumWidth(0);return w

def _button(text,slot=None,*,primary=False,checkable=False):
    b=QPushButton(text);b.setMinimumWidth(0);b.setMinimumHeight(48)
    b.setSizePolicy(QSizePolicy.Policy.Expanding,QSizePolicy.Policy.Fixed)
    b.setFocusPolicy(Qt.FocusPolicy.StrongFocus);b.setAutoDefault(False);b.setDefault(False)
    b.setCheckable(checkable)
    if primary:b.setObjectName("bpPrimary")
    if slot:b.clicked.connect(lambda *_:slot())
    return b

def _horizontal(margin=0,spacing=8):
    x=QHBoxLayout();x.setContentsMargins(margin,margin,margin,margin);x.setSpacing(spacing);return x

def _vertical(widget,margin=0,spacing=8):
    x=QVBoxLayout(widget);x.setContentsMargins(margin,margin,margin,margin);x.setSpacing(spacing);return x

def _panel():
    f=QFrame();f.setObjectName("bpPanel");f.setMinimumWidth(0);return f

def _elide(painter,text,rect,px,color,weight=QFont.Weight.Normal):
    font=QFont(painter.font());font.setPixelSize(px);font.setWeight(weight)
    painter.setFont(font);painter.setPen(QColor(color))
    s=QFontMetrics(font).elidedText(str(text),Qt.TextElideMode.ElideRight,max(0,rect.width()))
    painter.drawText(rect,Qt.AlignmentFlag.AlignLeft|Qt.AlignmentFlag.AlignVCenter,s)

class CardDelegate(QStyledItemDelegate):
    """Model-backed artwork cards, with a compact queue row layout."""
    def __init__(self,view,queue=False):
        super().__init__(view);self.view=view;self.queue=queue
    def sizeHint(self,option,index):
        return QSize(max(100,self.view.viewport().width()-4),65) if self.queue else self.view.gridSize()
    def paint(self,painter,option,index):
        painter.save()
        try:
            painter.setRenderHint(QPainter.RenderHint.Antialiasing)
            tone=lambda color:theme_color(getattr(self.view.window(),"theme_name","Midnight Blue"),color)
            r=option.rect.adjusted(4,4,-4,-4)
            chosen=bool(option.state & QStyle.StateFlag.State_Selected)
            focused=chosen and self.view.hasFocus()
            painter.setBrush(QColor(tone("#2b628f" if focused else "#234564" if chosen else "#1a314a")))
            painter.setPen(QPen(QColor(tone("#99dcff" if focused else "#4584b2" if chosen else "#284764")),2))
            painter.drawRoundedRect(r,11,11)
            model=index.model();row=model.at(index.row())
            item=row.get("media_item") or row
            name=model.data(index,Qt.ItemDataRole.DisplayRole) or item_name(row)
            byline=item_artist(item) or str(row.get("_subtitle") or row.get("media_type") or row.get("provider") or "")
            if not self.queue:
                provider=str(item.get("provider") or "");badge="LIBRARY" if provider=="library" else "SPOTIFY" if provider.lower().startswith("spotify") else provider.upper()[:13]
                kind=str(item.get("media_type") or "").upper();byline=" · ".join(x for x in (kind,badge,item_artist(item)) if x) or byline
            if self.queue:
                art=QRect(r.x()+8,r.y()+6,max(36,r.height()-12),max(36,r.height()-12))
                label_x=art.right()+10; title=QRect(label_x,r.y()+5,max(1,r.right()-label_x-7),25)
                subtitle=QRect(label_x,r.y()+29,max(1,r.right()-label_x-7),21)
            else:
                side=max(32,min(r.width()-16,r.height()-58))
                art=QRect(r.center().x()-side//2,r.y()+8,side,side)
                title=QRect(r.x()+9,art.bottom()+4,r.width()-18,22)
                subtitle=QRect(r.x()+9,art.bottom()+26,r.width()-18,18)
            icon=model.data(index,Qt.ItemDataRole.DecorationRole)
            painter.setPen(Qt.PenStyle.NoPen);painter.setBrush(QColor(tone("#28496b")))
            painter.drawRoundedRect(art,8,8)
            if isinstance(icon,QIcon) and not icon.isNull():
                pix=icon.pixmap(art.size());dx=art.x()+(art.width()-pix.width())//2;dy=art.y()+(art.height()-pix.height())//2
                painter.drawPixmap(dx,dy,pix)
            else:
                f=QFont(painter.font());f.setPixelSize(26 if self.queue else 42);painter.setFont(f);painter.setPen(QColor(tone("#76b7e5")))
                painter.drawText(art,Qt.AlignmentFlag.AlignCenter,"♪")
            _elide(painter,name,title,17 if self.queue else 15,"#ffffff",QFont.Weight.DemiBold)
            _elide(painter,byline,subtitle,13,tone("#b9cce2"))
        finally:painter.restore()

class GuardedSlider(QSlider):
    """Capture identity at interaction start; programmatic sync never commits."""
    def __init__(self,owner,key,command,param,label):
        super().__init__(Qt.Orientation.Horizontal)
        self.owner=owner;self.key=key;self.command=command;self.param=param;self.label=label;self.identity=None
        self.setAccessibleName("Playback position" if key=="seek" else "Player volume")
        self.setMinimumHeight(35);self.setFocusPolicy(Qt.FocusPolicy.StrongFocus)
        self.delay=QTimer(self);self.delay.setSingleShot(True);self.delay.setInterval(220);self.delay.timeout.connect(self.commit)
        self.sliderPressed.connect(self.begin);self.sliderMoved.connect(self.preview);self.sliderReleased.connect(self.commit)
        self.actionTriggered.connect(self.action)
    def context(self):
        # Seek must not leak into a new track or a replacement queue.
        p=self.owner.current_player();q=self.owner.current_queue
        cur=q.get("current_item") or {};m=p.get("current_media") or {}
        track=(cur.get("queue_item_id") or (cur.get("media_item") or {}).get("uri") or m.get("uri") or m.get("title"))
        return (self.owner.player_id,self.owner.queue_id,track) if self.key=="seek" else (self.owner.player_id,)
    def begin(self):
        self.delay.stop();self.identity=self.context()
    def preview(self,v):
        if self.key=="volume":self.label.setText(f"{v}%")
        else:
            from .ma_api import time_fmt
            self.label.setText(time_fmt(v))
    def action(self,_):
        # Slider page/key jumps are user actions, unlike setValue().
        if self.isSliderDown():return
        if self.identity is None:self.identity=self.context()
        self.preview(self.sliderPosition());self.delay.start()
    def commit(self):
        self.delay.stop();identity=self.identity;self.identity=None
        source=getattr(self.owner,self.key)
        if identity is not None and identity==self.context() and source.isEnabled() and self.isEnabled():
            self.owner.control(self.command,**{self.param:self.value()})
    def update_from(self,source,text):
        if self.identity is not None and self.identity!=self.context():
            self.delay.stop();self.identity=None  # stale release cannot target new player/track
        if self.isSliderDown() or self.delay.isActive() or self.identity is not None:return
        with QSignalBlocker(self):
            self.setEnabled(source.isEnabled());self.setRange(source.minimum(),source.maximum());self.setValue(source.value())
        self.label.setText(text)

class BigPictureDialog(QDialog):
    """Fullscreen, keyboard/touch-friendly native media center."""
    def __init__(self,owner,parent=None,settings=None):
        super().__init__(parent or owner.window())
        self.theme_settings=settings if settings is not None else QSettings("HAQt","HAMC")
        self.theme_name=str(self.theme_settings.value("theme","Midnight Blue"))
        if self.theme_name not in HAMC_THEMES:self.theme_name="Midnight Blue"
        self.owner=owner;self._ready=False;self._closing=False;self._page="Now Playing";self._fit=None
        self.setObjectName("haqtBigPicture");self.setWindowTitle("HAMC — Home Assistant Media Center")
        self.setAttribute(Qt.WidgetAttribute.WA_DeleteOnClose)
        self.setWindowFlags(Qt.WindowType.Dialog|Qt.WindowType.WindowCloseButtonHint|Qt.WindowType.WindowTitleHint)
        self.setStyleSheet(theme_stylesheet(self.theme_name));self.setMinimumSize(240,360);self.resize(1280,720)
        root=QWidget();root.setObjectName("bpRoot")
        outer=QVBoxLayout(self);outer.setContentsMargins(0,0,0,0);outer.addWidget(root)
        self.layout_root=_vertical(root,18,9)
        self.build_header();self.build_pages();self.build_footer()
        self.timer=QTimer(self);self.timer.setInterval(240);self.timer.timeout.connect(self.sync)
        self.escape=QShortcut(QKeySequence(Qt.Key.Key_Escape),self);self.escape.setContext(Qt.ShortcutContext.WidgetWithChildrenShortcut);self.escape.activated.connect(self.close)
        self._ready=True;self.set_page("Now Playing");self.fit_layout();self.sync()
        for w in self.findChildren(QWidget):
            if isinstance(w,(QPushButton,QComboBox,QLineEdit,QSlider,QListView)):w.installEventFilter(self)
        self.library_grid.viewport().installEventFilter(self)
        self.exit_button.setFocus()

    def build_header(self):
        row=_horizontal();self.brand=_label("HAMC  ·  Home Assistant Media Center","bpBrand")
        self.brand.setSizePolicy(QSizePolicy.Policy.Ignored,QSizePolicy.Policy.Fixed);row.addWidget(self.brand,1)
        self.connection=_label("Music Assistant","bpMuted");row.addWidget(self.connection)
        self.exit_button=_button("Exit  ·  Esc",self.close);self.exit_button.setObjectName("bpExit");self.exit_button.setMaximumWidth(156);row.addWidget(self.exit_button)
        self.layout_root.addLayout(row)
        self.header_nav=QBoxLayout(QBoxLayout.Direction.LeftToRight);self.header_nav.setSpacing(9)
        bar=QWidget();bar.setMinimumWidth(0);nav=_horizontal();bar.setLayout(nav);self.nav_buttons={}
        for p in ("Now Playing","Library","Search","Queue"):
            b=_button(p,lambda p=p:self.set_page(p),checkable=True);self.nav_buttons[p]=b;nav.addWidget(b,1)
        self.header_nav.addWidget(bar,4)
        self.player=QComboBox();self.player.setAccessibleName("Select Music Assistant player")
        self.player.setMinimumHeight(48);self.player.setMinimumWidth(0);self.player.setSizePolicy(QSizePolicy.Policy.Ignored,QSizePolicy.Policy.Fixed)
        self.player.currentIndexChanged.connect(self.select_player)
        selectors=QWidget();sl=_horizontal(0,6);selectors.setLayout(sl);selectors.setMinimumWidth(0);sl.addWidget(self.player,1)
        self.theme_combo=QComboBox();self.theme_combo.addItems(HAMC_THEMES);self.theme_combo.setAccessibleName("HAMC color theme");self.theme_combo.setToolTip("HAMC color theme; choose Midnight Blue to reset");self.theme_combo.setMinimumHeight(48);self.theme_combo.setMinimumWidth(0);self.theme_combo.setSizePolicy(QSizePolicy.Policy.Ignored,QSizePolicy.Policy.Fixed);self.theme_combo.setCurrentText(self.theme_name);self.theme_combo.currentTextChanged.connect(self.apply_theme);sl.addWidget(self.theme_combo,1);self.header_nav.addWidget(selectors,3)
        self.layout_root.addLayout(self.header_nav)

    def apply_theme(self,name):
        if name not in HAMC_THEMES:return
        self.theme_name=name;self.theme_settings.setValue("theme",name);self.theme_settings.sync();self.setStyleSheet(theme_stylesheet(name))
        for view in (self.library_grid,self.queue_view):view.viewport().update()
    def build_pages(self):
        self.stack=QStackedWidget();self.stack.setMinimumSize(0,0);self.stack.setSizePolicy(QSizePolicy.Policy.Ignored,QSizePolicy.Policy.Expanding)
        self.layout_root.addWidget(self.stack,1)
        self.build_hero();self.build_library();self.build_queue()

    def build_hero(self):
        self.hero_scroll=QScrollArea();self.hero_scroll.setWidgetResizable(True);self.hero_scroll.setFrameShape(QFrame.Shape.NoFrame)
        self.hero_scroll.setHorizontalScrollBarPolicy(Qt.ScrollBarPolicy.ScrollBarAlwaysOff)
        QScroller.grabGesture(self.hero_scroll.viewport(),QScroller.ScrollerGestureType.TouchGesture)
        body=QWidget();body.setMinimumWidth(0);body.setSizePolicy(QSizePolicy.Policy.Ignored,QSizePolicy.Policy.Preferred);self.hero_scroll.setWidget(body);self.stack.addWidget(self.hero_scroll)
        main=_vertical(body,2,9)
        badge=_label("YOUR MUSIC, FRONT AND CENTER","bpEyebrow");main.addWidget(badge)
        hero=_panel();self.hero_layout=QBoxLayout(QBoxLayout.Direction.LeftToRight,hero)
        self.hero_layout.setContentsMargins(16,14,16,14);self.hero_layout.setSpacing(18)
        self.art=_label("♪","bpArtwork");self.art.setAlignment(Qt.AlignmentFlag.AlignCenter)
        self.art.setAccessibleName("Current album artwork");self.art.setFixedSize(320,320);self.hero_layout.addWidget(self.art,0,Qt.AlignmentFlag.AlignCenter)
        controls=QWidget();controls.setMinimumWidth(0);self.hero_controls=_vertical(controls,0,7)
        self.hero_layout.addWidget(controls,1)
        self.state=_label("NO PLAYER SELECTED","bpEyebrow");self.hero_controls.addWidget(self.state)
        self.title=_label("Nothing playing","bpTitle");self.title.setWordWrap(True);self.title.setSizePolicy(QSizePolicy.Policy.Ignored,QSizePolicy.Policy.Preferred);self.hero_controls.addWidget(self.title)
        self.artist=_label("Choose your player","bpSubtitle");self.artist.setWordWrap(True);self.artist.setSizePolicy(QSizePolicy.Policy.Ignored,QSizePolicy.Policy.Preferred);self.hero_controls.addWidget(self.artist)
        self.output=_label("Music Assistant","bpMuted");self.output.setWordWrap(True);self.hero_controls.addWidget(self.output)
        sr=_horizontal();self.elapsed=_label("0:00","bpMuted");self.total=_label("—","bpMuted")
        self.seek=GuardedSlider(self.owner,"seek","seek","position",self.elapsed)
        sr.addWidget(self.elapsed);sr.addWidget(self.seek,1);sr.addWidget(self.total);self.hero_controls.addLayout(sr)
        self.transport={};self.transport_layout=QGridLayout();self.transport_layout.setSpacing(7)
        for key,text in (("previous","⏮  Previous"),("pause","▶ Play"),("next","Next  ⏭"),("stop","■ Stop")):
            b=_button(text,lambda key=key:self.proxy(key),primary=key=="pause")
            self.transport[key]=b
        self.hero_controls.addLayout(self.transport_layout)
        self.options={};self.options_layout=QGridLayout();self.options_layout.setSpacing(7)
        for key,text in (("shuffle","Shuffle"),("repeat","Repeat: Off"),("mute","Mute"),("crossfade","Fade"),("autoplay","Auto"),("lyrics","Lyrics")):
            source=getattr(self.owner,key)
            b=_button(text,lambda key=key:self.proxy(key),checkable=source.isCheckable())
            self.options[key]=b
        self.hero_controls.addLayout(self.options_layout)
        vr=_horizontal();vr.addWidget(_label("Volume","bpMuted"));self.vol_num=_label("—","bpMuted")
        self.volume=GuardedSlider(self.owner,"volume","volume_set","volume_level",self.vol_num)
        vr.addWidget(self.volume,1);vr.addWidget(self.vol_num);self.hero_controls.addLayout(vr)
        self.hero_controls.addStretch(1)
        main.addWidget(hero)
        main.addWidget(_label("QUICK ACCESS","bpEyebrow"))
        self.quick_layout=QGridLayout();self.quick_layout.setSpacing(7);self.quick_buttons=[]
        for p in ("Playlists","Artists","Albums","Favorites","Search"):
            b=_button(p,lambda p=p:self.browse(p));self.quick_buttons.append(b)
        main.addLayout(self.quick_layout);main.addStretch(1)

    def build_library(self):
        w=QWidget();w.setMinimumSize(0,0);lv=_vertical(w,0,7);self.stack.addWidget(w)
        lr=_horizontal();self.library_heading=_label("Library","bpHeading");self.library_heading.setSizePolicy(QSizePolicy.Policy.Ignored,QSizePolicy.Policy.Fixed);lr.addWidget(self.library_heading,1)
        self.library_artist_filter=_button("Filter",lambda:self.toggle_artist_filter());self.library_artist_filter.setCheckable(True);self.library_artist_filter.hide();lr.addWidget(self.library_artist_filter)
        self._artist_filter_key=None;self.library_artist_filter_open=False
        self.library_back=_button("Back",lambda:self.proxy("back"));self.library_back.setMaximumWidth(100);lr.addWidget(self.library_back);lv.addLayout(lr)
        self.library_filters=QBoxLayout(QBoxLayout.Direction.LeftToRight);self.library_filters.setSpacing(6)
        self.library_kind=QComboBox();self.library_kind.addItems(PAGES);self.library_kind.setAccessibleName("Library section");self.library_kind.setMinimumHeight(46);self.library_kind.setMinimumWidth(0);self.library_kind.setSizePolicy(QSizePolicy.Policy.Ignored,QSizePolicy.Policy.Fixed)
        self.library_kind.currentTextChanged.connect(self.choose_library);self.library_filters.addWidget(self.library_kind,2)
        self.library_category=QComboBox()
        for i in range(self.owner.category.count()):self.library_category.addItem(self.owner.category.itemText(i))
        self.library_category.setMinimumHeight(46);self.library_category.setMinimumWidth(0);self.library_category.currentTextChanged.connect(self.choose_category);self.library_filters.addWidget(self.library_category,1)
        searchbar=QWidget();self.library_searchbar=searchbar;sr=_horizontal();searchbar.setLayout(sr);searchbar.setMinimumWidth(0)
        self.library_search=QLineEdit();self.library_search.setMinimumWidth(0);self.library_search.setAccessibleName("Search or filter music");self.library_search.setMinimumHeight(46);self.library_search.returnPressed.connect(self.search_now);self.library_search.textEdited.connect(self.owner.search.setText);sr.addWidget(self.library_search,1)
        self.search_button=_button("Search",self.search_now);self.search_button.setMaximumWidth(110);sr.addWidget(self.search_button);self.library_filters.addWidget(searchbar,4)
        lv.addLayout(self.library_filters)
        self.search_panel=_panel();sp=_vertical(self.search_panel,10,6)
        self.search_title=_label("SEARCH MUSIC  ·  DISCOVER YOUR NEXT FAVORITE","bpEyebrow");self.search_title.setWordWrap(True);sp.addWidget(self.search_title)
        self.search_options=QBoxLayout(QBoxLayout.Direction.LeftToRight);self.search_options.setSpacing(8)
        for title,items,slot,attr in (("SOURCE",SEARCH_SOURCES,self.choose_search_source,"search_source"),("MEDIA TYPE",SEARCH_TYPES,self.choose_search_type,"search_type")):
            box=QWidget();bl=_vertical(box,0,3);bl.addWidget(_label(title,"bpMuted"));combo=QComboBox();combo.addItems(items);combo.setAccessibleName(title.title());combo.setMinimumHeight(48);combo.setMinimumWidth(0);combo.setSizePolicy(QSizePolicy.Policy.Ignored,QSizePolicy.Policy.Fixed);combo.currentTextChanged.connect(slot);bl.addWidget(combo);self.search_options.addWidget(box,1);setattr(self,attr,combo)
        sp.addLayout(self.search_options)
        self.search_hint=_label("Library includes saved music; genres and radio are library-only.","bpMuted");self.search_hint.setWordWrap(True);sp.addWidget(self.search_hint);lv.addWidget(self.search_panel)
        self.artist_panel=ArtistPanel(self.owner);lv.addWidget(self.artist_panel)
        v=QListView();self.library_grid=v;v.setModel(self.owner.library_model);v.setModelColumn(0)
        v.setViewMode(QListView.ViewMode.IconMode);v.setFlow(QListView.Flow.LeftToRight);v.setWrapping(True)
        v.setResizeMode(QListView.ResizeMode.Adjust);v.setMovement(QListView.Movement.Static);v.setUniformItemSizes(True);v.setEditTriggers(QAbstractItemView.EditTrigger.NoEditTriggers)
        v.setSelectionMode(QAbstractItemView.SelectionMode.SingleSelection);v.setHorizontalScrollBarPolicy(Qt.ScrollBarPolicy.ScrollBarAlwaysOff);v.setVerticalScrollMode(QAbstractItemView.ScrollMode.ScrollPerPixel)
        v.setItemDelegate(CardDelegate(v));v.setGridSize(QSize(175,202));v.setAccessibleName("Music library artwork grid")
        QScroller.grabGesture(v.viewport(),QScroller.ScrollerGestureType.TouchGesture)
        v.selectionModel().currentChanged.connect(lambda i,_:self.select_row("library",i))
        v.doubleClicked.connect(lambda _:self.activate_library());v.setContextMenuPolicy(Qt.ContextMenuPolicy.CustomContextMenu);v.customContextMenuRequested.connect(lambda point:self.owner.item_context(point,v,self));lv.addWidget(v,1)
        self.library_selection=_label("Select an item","bpMuted");self.library_selection.setWordWrap(True);lv.addWidget(self.library_selection)
        self.library_page_row=_horizontal();self.library_prev=_button("‹ Page",lambda:self.proxy("prev_page"));self.library_next=_button("Page ›",lambda:self.proxy("next_page"));self.library_refresh=_button("Refresh",lambda:self.proxy("refresh"))
        self.library_page=_label("Page 1","bpMuted");self.library_page.setAlignment(Qt.AlignmentFlag.AlignCenter)
        self.library_page_row.addWidget(self.library_prev,1);self.library_page_row.addWidget(self.library_page,1);self.library_page_row.addWidget(self.library_next,1);self.library_page_row.addWidget(self.library_refresh,1);lv.addLayout(self.library_page_row)
        self.library_actions={};self.library_actions_layout=QGridLayout();self.library_actions_layout.setSpacing(6)
        for k,text in (("openitem","Open"),("playitem","Play now"),("shuffleitem","Shuffle + play"),("nextitem","Play next"),("enqueue","Add to queue"),("moreitem","⋯ More")):
            b=_button(text,lambda k=k:self.owner.show_item_actions(self) if k=="moreitem" else self.proxy(k),primary=k=="playitem");self.library_actions[k]=b
        lv.addLayout(self.library_actions_layout)

    def build_queue(self):
        w=QWidget();w.setMinimumSize(0,0);qv=_vertical(w,0,8);self.stack.addWidget(w)
        self.queue_heading=_label("Playback queue","bpHeading");qv.addWidget(self.queue_heading)
        self.queue_info=_label("Choose an available player","bpMuted");self.queue_info.setWordWrap(True);qv.addWidget(self.queue_info)
        v=QListView();self.queue_view=v;v.setModel(self.owner.queue_model);v.setModelColumn(0);v.setUniformItemSizes(True)
        v.setSelectionMode(QAbstractItemView.SelectionMode.SingleSelection);v.setEditTriggers(QAbstractItemView.EditTrigger.NoEditTriggers)
        v.setHorizontalScrollBarPolicy(Qt.ScrollBarPolicy.ScrollBarAlwaysOff);v.setVerticalScrollMode(QAbstractItemView.ScrollMode.ScrollPerPixel)
        v.setItemDelegate(CardDelegate(v,True));v.setAccessibleName("Playback queue items")
        QScroller.grabGesture(v.viewport(),QScroller.ScrollerGestureType.TouchGesture)
        v.selectionModel().currentChanged.connect(lambda i,_:self.select_row("queue",i));v.doubleClicked.connect(lambda _:self.proxy("queue_play"));qv.addWidget(v,1)
        row=_horizontal();self.queue_prev=_button("‹ Page",lambda:self.proxy("queue_prev"));self.queue_next=_button("Page ›",lambda:self.proxy("queue_next"))
        self.queue_page=_label("1","bpMuted");self.queue_page.setAlignment(Qt.AlignmentFlag.AlignCenter)
        row.addWidget(self.queue_prev,1);row.addWidget(self.queue_page,1);row.addWidget(self.queue_next,1);qv.addLayout(row)
        self.queue_actions_layout=QGridLayout();self.queue_actions_layout.setSpacing(6);self.queue_actions={}
        for k,text in (("queue_play","Play selected"),("queue_remove","Remove"),("queue_clear","Clear queue")):
            self.queue_actions[k]=_button(text,self.clear_queue if k=="queue_clear" else lambda k=k:self.proxy(k),primary=k=="queue_play")
        qv.addLayout(self.queue_actions_layout)

    def build_footer(self):
        self.footer=_panel();row=_horizontal(8,8);self.footer.setLayout(row)
        self.mini_title=_label("Nothing playing","bpMuted");self.mini_title.setSizePolicy(QSizePolicy.Policy.Ignored,QSizePolicy.Policy.Fixed);row.addWidget(self.mini_title,1)
        self.mini_pause=_button("▶ Play",lambda:self.proxy("pause"),primary=True);self.mini_pause.setMaximumWidth(116);row.addWidget(self.mini_pause)
        self.mini_next=_button("Next ⏭",lambda:self.proxy("next"));self.mini_next.setMaximumWidth(100);row.addWidget(self.mini_next)
        self.layout_root.addWidget(self.footer)

    def set_page(self,page):
        if page not in self.nav_buttons:return
        self._page=page;self.stack.setCurrentIndex({"Now Playing":0,"Library":1,"Search":1,"Queue":2}[page])
        if page=="Search" and self.owner.page!="Search":self.choose_library("Search")
        elif page=="Library" and self.owner.page=="Search":self.choose_library("Playlists")
        for p,b in self.nav_buttons.items():b.setChecked(p==page)
        self.footer.setVisible(page!="Now Playing")
        self.fit_layout();self.sync()

    def browse(self,page):
        self.set_page("Search" if page=="Search" else "Library");self.choose_library(page)
        self.library_kind.setFocus()

    def choose_library(self,page):
        if page not in PAGES:return
        i=PAGES.index(page)
        if self.owner.nav.currentRow()!=i:self.owner.nav.setCurrentRow(i)
        elif self.owner.page!=page:self.owner.navigate(page)
        with QSignalBlocker(self.library_kind):self.library_kind.setCurrentText(page)
        self.library_search.setText(self.owner.search.text())
        if self._page in ("Library","Search"):
            self._page="Search" if page=="Search" else "Library"
            for p,b in self.nav_buttons.items():b.setChecked(p==self._page)
        self.sync()

    def choose_category(self,name):
        if self.owner.page!="Favorites" or self.owner.collection:return
        i=self.owner.category.findText(name)
        if i>=0 and i!=self.owner.category.currentIndex():self.owner.category.setCurrentIndex(i)
        self.sync()

    def toggle_artist_filter(self):
        self.library_artist_filter_open=self.library_artist_filter.isChecked();self.sync()
    def choose_search_source(self,source):
        self.owner.search_source.setCurrentText(source);self.sync()
    def choose_search_type(self,kind):
        self.owner.search_type.setCurrentText(kind);self.sync()
    def search_now(self):
        if not self.owner.api.authenticated:return
        self.owner.search.setText(self.library_search.text());self.owner.search_now();self.sync()

    def select_player(self,index):
        if index<0:return
        pid=self.player.currentData();i=self.owner.player_combo.findData(pid)
        if i>=0 and i!=self.owner.player_combo.currentIndex():self.owner.player_combo.setCurrentIndex(i)
        self.sync()

    def select_row(self,kind,index):
        if self._closing:return
        src=self.owner.library if kind=="library" else self.owner.queue_table
        if index.isValid() and index.model() is src.model():
            src.selectRow(index.row())
        else:
            src.selectionModel().clear()
        self.owner.refresh_enable();self.sync()

    def activate_library(self):
        # Opening a collection is navigation. A track only starts when the
        # user explicitly activates it (double click / keyboard activation).
        if self.owner.openitem.isEnabled():self.proxy("openitem")
        elif self.owner.playitem.isEnabled():self.proxy("playitem")

    def proxy(self,key):
        source=getattr(self.owner,key,None)
        if source is not None and source.isEnabled():
            source.click();self.sync()

    def clear_queue(self):
        if not self.owner.queue_clear.isEnabled():return
        p=self.owner.current_player();qid=self.owner.queue_id;pid=self.owner.player_id
        if QMessageBox.question(self,"Clear queue?",f"Clear the queue for {p.get('name','selected player')}?",
                QMessageBox.StandardButton.Yes|QMessageBox.StandardButton.Cancel,QMessageBox.StandardButton.Cancel)==QMessageBox.StandardButton.Yes:
            if self.owner.queue_id==qid and self.owner.player_id==pid and self.owner.queue_clear.isEnabled():self.owner.qcontrol("clear")
            self.sync()

    def _sync_button(self,key,b,text=None):
        source=getattr(self.owner,key,None)
        if source is None:return
        enabled=source.isEnabled()
        if key=="shuffle":enabled=enabled and "shuffle_enabled" in self.owner.current_queue and not self.owner.current_queue.get("smart_shuffle_active",False)
        if key=="repeat":enabled=enabled and "repeat_mode" in self.owner.current_queue
        if key=="crossfade":enabled=enabled and "crossfade_enabled" in self.owner.current_queue
        if key=="autoplay":enabled=enabled and "autoplay_enabled" in self.owner.current_queue
        b.setEnabled(enabled)
        if b.isCheckable():b.setChecked(source.isChecked())
        if text is not None:b.setText(text)
        else:b.setText(source.text())

    def _sync_model_selection(self,v,other):
        want=other.currentIndex();cur=v.currentIndex()
        if not want.isValid() and not cur.isValid():return
        if want.isValid() and cur.isValid() and want.row()==cur.row():return
        with QSignalBlocker(v.selectionModel()):
            if want.isValid():
                idx=v.model().index(want.row(),0)
                v.selectionModel().setCurrentIndex(idx,QItemSelectionModel.SelectionFlag.ClearAndSelect)
                if v.isVisible():v.scrollTo(idx)
            else:v.selectionModel().clear()

    def sync(self):
        if self._closing or not self._ready:return
        o=self.owner;p=o.current_player();q=o.current_queue
        self.connection.setText("Connected" if o.api.authenticated else "Not connected")
        rows=[(o.player_combo.itemText(i),o.player_combo.itemData(i)) for i in range(o.player_combo.count())]
        current=[(self.player.itemText(i),self.player.itemData(i)) for i in range(self.player.count())]
        with QSignalBlocker(self.player):
            if rows!=current:
                self.player.clear()
                for name,pid in rows:self.player.addItem(name,pid)
            self.player.setCurrentIndex(self.player.findData(o.player_id))
        self.player.setEnabled(bool(rows) and o.api.authenticated)
        self.state.setText(str(p.get("playback_state") or "idle").upper() if p else "NO PLAYER SELECTED")
        self.title.setText(o.track.text()[:180]);self.artist.setText(o.artist.text()[:160])
        self.output.setText(str(p.get("name") or "Choose a player")[:100]+"  ·  Music Assistant")
        self.mini_title.setText(QFontMetrics(self.mini_title.font()).elidedText(o.track.text(),Qt.TextElideMode.ElideRight,max(40,self.mini_title.width())))
        for k,b in self.transport.items():
            text={"previous":"⏮  Previous","next":"Next  ⏭","stop":"■ Stop"}.get(k)
            self._sync_button(k,b,text)
        for k,b in self.options.items():self._sync_button(k,b)
        self.seek.update_from(o.seek,o.time_current.text());self.total.setText(o.time_total.text())
        self.volume.update_from(o.volume,o.volume_num.text())
        self._sync_button("pause",self.mini_pause);self._sync_button("next",self.mini_next,"Next ⏭")
        self.library_heading.setText(o.heading.text()[:120]);self.library_selection.setText(o.selection_info.text()[:160])
        self.artist_panel.sync()
        if o.collection and o.collection.get("media_type")=="artist":self.library_selection.setText(o.subtitle.text()[:250])
        self.library_page.setText(o.page_label.text());self.queue_page.setText(o.queue_page_label.text())
        self.queue_heading.setText("Queue  ·  "+o.queue_heading.text()[:80]);self.queue_info.setText(o.queue_status.text()[:160])
        with QSignalBlocker(self.library_kind):self.library_kind.setCurrentText(o.page)
        self.library_category.setVisible(o.page=="Favorites" and not o.collection)
        searching=o.page=="Search" and not o.collection
        self.search_panel.setVisible(searching)
        artist_view=bool(o.collection and o.collection.get("media_type")=="artist")
        key=(o.collection.get("provider"),o.collection.get("item_id")) if artist_view else None
        if key!=self._artist_filter_key:
            self._artist_filter_key=key;self.library_artist_filter_open=False;self.library_artist_filter.setChecked(False)
        self.library_artist_filter.setVisible(artist_view)
        QTimer.singleShot(0,self.adjust_library_grid)
        self.library_kind.setVisible(not searching and not artist_view)
        self.library_searchbar.setVisible(not artist_view or self.library_artist_filter_open)
        with QSignalBlocker(self.search_source):self.search_source.setCurrentText(o.search_source.currentText())
        with QSignalBlocker(self.search_type):self.search_type.setCurrentText(o.search_type.currentText())
        self.search_hint.setText("Genres and radio search the local Music Assistant library." if o.search_type.currentText() in ("Genres","Radio") else "Search saved library music and Spotify's available catalog. Choose a media type to narrow results.")
        self.search_source.setEnabled(o.api.authenticated);self.search_type.setEnabled(o.api.authenticated)
        self.library_search.setMinimumHeight(52 if searching else 46)
        self.library_search.setStyleSheet("font-size:19px;" if searching else "")
        with QSignalBlocker(self.library_category):self.library_category.setCurrentText(o.category.currentText())
        if not self.library_search.hasFocus():self.library_search.setText(o.search.text())
        self.library_search.setPlaceholderText(o.search.placeholderText());self.search_button.setEnabled(o.api.authenticated)
        self.library_back.setVisible(bool(o.library_history))
        for source,b in (("prev_page",self.library_prev),("next_page",self.library_next),("refresh",self.library_refresh),
                         ("queue_prev",self.queue_prev),("queue_next",self.queue_next),("back",self.library_back)):
            b.setEnabled(getattr(o,source).isEnabled())
        self._sync_model_selection(self.library_grid,o.library);self._sync_model_selection(self.queue_view,o.queue_table)
        for k,b in self.library_actions.items():self._sync_button(k,b)
        for k,b in self.queue_actions.items():self._sync_button(k,b,{"queue_play":"Play selected","queue_remove":"Remove","queue_clear":"Clear queue"}[k])
        if self._page=="Now Playing":self.refresh_art()

    def refresh_art(self):
        o=self.owner;p=o.current_player();q=o.current_queue;current=q.get("current_item") or {};m=p.get("current_media") or {}
        item=current.get("media_item") or {}
        url=(o.art_url(item if q.get("active") and current else m,512)
             or o.art_url(current,512) or o.art_url(m,512))
        cached=o._art_cache.get(url) if url else None
        if cached is None and o._image_url:cached=o._art_cache.get(o._image_url)
        signature=(url,o._image_url,id(cached),self.art.width())
        if signature!=getattr(self,"_art_signature",None):
            self._art_signature=signature
            if cached is not None:self.art.setPixmap(cached.scaled(self.art.size(),Qt.AspectRatioMode.KeepAspectRatio,Qt.TransformationMode.SmoothTransformation))
            else:self.art.clear();self.art.setText("♪")
        if url and url not in o._art_cache:o.request_art(url)

    @staticmethod
    def _grid(layout,widgets,columns):
        values=list(widgets)
        for w in values:layout.removeWidget(w)
        for i,w in enumerate(values):layout.addWidget(w,i//columns,i%columns)
        for i in range(6):layout.setColumnStretch(i,1 if i<columns else 0)

    def fit_layout(self):
        if not self._ready:return
        w=max(240,self.width());h=max(360,self.height());narrow=w<650;short=h<770
        margin=10 if narrow else 16 if short else 28
        self.layout_root.setContentsMargins(margin,margin,margin,margin)
        self.connection.setVisible(not narrow)
        self.brand.setText("HAMC  ·  Home Assistant Media Center" if w>=800 else "HAMC")
        direction=QBoxLayout.Direction.TopToBottom if narrow else QBoxLayout.Direction.LeftToRight
        key=(narrow,short)
        if self._fit!=key:
            self._fit=key;self.header_nav.setDirection(direction);self.library_filters.setDirection(direction);self.search_options.setDirection(direction)
            self.hero_layout.setDirection(direction)
            self.hero_layout.setContentsMargins(8 if narrow else 16,8 if narrow else 14,8 if narrow else 16,8 if narrow else 14)
            self.hero_layout.setSpacing(9 if narrow else 18)
            self._grid(self.transport_layout,self.transport.values(),2 if narrow else 4)
            self._grid(self.options_layout,self.options.values(),2 if narrow else 3)
            self._grid(self.quick_layout,self.quick_buttons,2 if narrow else 5)
            self._grid(self.library_actions_layout,self.library_actions.values(),3 if narrow else 6)
            self._grid(self.queue_actions_layout,self.queue_actions.values(),3)
            self.title.setStyleSheet("font-size:23px;" if narrow else "font-size:30px;" if short else "font-size:39px;")
            self.artist.setStyleSheet("font-size:15px;" if narrow else "font-size:18px;")
            for b in (*self.transport.values(),*self.options.values(),*self.quick_buttons):
                b.setMinimumHeight(46 if short or narrow else 54)
        if narrow:
            cover=max(100,min(300,w-margin*2-46,h//3))
        else:
            cover=max(160,min(500,int(w*.36),h-(330 if short else 310)))
        self.art.setFixedSize(cover,cover)
        # Updating horizontal-to-vertical layout must release the old wider
        # minimum immediately; the scroll area may otherwise keep one stale frame.
        body=self.hero_scroll.widget()
        body.layout().invalidate();body.layout().activate();body.updateGeometry()
        self.adjust_library_grid()
    def adjust_library_grid(self):
        width=max(230,self.library_grid.viewport().width())
        cols=max(1,width//(145 if self.width()<650 else 185))
        cell=max(84,width//cols-2)
        artist_view=bool(self.owner.collection and self.owner.collection.get("media_type")=="artist")
        height=min(245,cell+44)
        if artist_view and self.height()<770:height=min(height,max(112,min(155,self.library_grid.viewport().height()-6)))
        self._library_cols=cols;self.library_grid.setGridSize(QSize(cell,height))
    def resizeEvent(self,event):
        super().resizeEvent(event)
        self.fit_layout()
    def showEvent(self,event):
        super().showEvent(event)
        self.timer.start();self.fit_layout();self.sync()
    def closeEvent(self,event):
        self._closing=True;self.timer.stop();self.seek.delay.stop();self.volume.delay.stop()
        super().closeEvent(event)
    def _directional(self,widget,key):
        # Native item navigation remains intact inside grids; elsewhere move to
        # the nearest visible enabled focus target in the intended direction.
        if isinstance(widget,QListView):
            row=widget.currentIndex().row();total=widget.model().rowCount()
            if row<0 and total:return False
            cols=self._library_cols if widget is self.library_grid else 1
            if key==Qt.Key.Key_Left and cols>1 and row%cols>0:return False
            if key==Qt.Key.Key_Right and cols>1 and row%cols<cols-1 and row+1<total:return False
            if key==Qt.Key.Key_Up and row>=cols:return False
            if key==Qt.Key.Key_Down and row+cols<total:return False
        if isinstance(widget,QLineEdit) and key in (Qt.Key.Key_Left,Qt.Key.Key_Right):return False
        if isinstance(widget,QSlider) and key in (Qt.Key.Key_Left,Qt.Key.Key_Right):return False
        if isinstance(widget,QComboBox) and widget.view().isVisible():return False
        axes={Qt.Key.Key_Left:(-1,0),Qt.Key.Key_Right:(1,0),Qt.Key.Key_Up:(0,-1),Qt.Key.Key_Down:(0,1)}
        dx,dy=axes[key];a=widget.mapToGlobal(widget.rect().center());best=None
        for b in self.findChildren(QWidget):
            if b is widget or not isinstance(b,(QPushButton,QComboBox,QLineEdit,QSlider,QListView)) or not b.isVisible() or not b.isEnabled():continue
            if isinstance(b,QListView) and b not in (self.library_grid,self.queue_view):continue
            c=b.mapToGlobal(b.rect().center());vx=c.x()-a.x();vy=c.y()-a.y();along=vx*dx+vy*dy
            if along<=1:continue
            across=abs(vx*dy-vy*dx);cost=along+across*2.5
            if best is None or cost<best[0]:best=(cost,b)
        if best is not None:best[1].setFocus(Qt.FocusReason.ShortcutFocusReason);return True
        return False
    def eventFilter(self,widget,event):
        if widget is self.library_grid.viewport() and event.type()==QEvent.Type.Resize:self.adjust_library_grid()
        if event.type()==QEvent.Type.KeyPress:
            key=event.key()
            if key==Qt.Key.Key_Escape:
                if isinstance(widget,QComboBox) and widget.view().isVisible():return False
                self.close();return True
            if key in (Qt.Key.Key_Enter,Qt.Key.Key_Return) and widget in (self.library_grid,self.queue_view):
                if widget is self.library_grid:self.activate_library()
                else:self.proxy("queue_play")
                return True
            if key in (Qt.Key.Key_Enter,Qt.Key.Key_Return) and isinstance(widget,QPushButton):
                widget.click();return True
            if key in (Qt.Key.Key_Enter,Qt.Key.Key_Return,Qt.Key.Key_Space) and isinstance(widget,QComboBox) and not widget.view().isVisible():
                widget.showPopup();return True
            if key in (Qt.Key.Key_Left,Qt.Key.Key_Right,Qt.Key.Key_Up,Qt.Key.Key_Down):
                if self._directional(widget,key):return True
        return super().eventFilter(widget,event)

def open_big_picture(owner,parent=None,*,fullscreen=True,settings=None):
    """Present or refocus the one media-center window; no playback/connect."""
    current=getattr(owner,"_haqt_big_picture",None)
    if current is not None and not current._closing:
        current.raise_();current.activateWindow();return current
    dialog=BigPictureDialog(owner,parent,settings=settings);owner._haqt_big_picture=dialog
    def released(*_):
        dialog._closing=True;dialog.timer.stop();dialog.seek.delay.stop();dialog.volume.delay.stop()
        if getattr(owner,"_haqt_big_picture",None) is dialog:owner._haqt_big_picture=None
    dialog.finished.connect(released)
    if fullscreen:dialog.showFullScreen()
    else:dialog.show()
    dialog.raise_();dialog.activateWindow();dialog.exit_button.setFocus()
    return dialog

def close_big_picture(owner):
    dialog=getattr(owner,"_haqt_big_picture",None)
    if dialog is not None and not dialog._closing:dialog.close()
