"""Artist details and honest, quota-bounded catalog fallbacks; no playback or external paths."""
from __future__ import annotations
import re
from PySide6.QtCore import Qt,QSignalBlocker
from PySide6.QtWidgets import QWidget,QLabel,QPushButton,QHBoxLayout,QVBoxLayout,QBoxLayout,QScrollArea,QSizePolicy
TRACK_LIMIT=20
TABS=("Albums","Tracks","Top tracks")
def clean(value,limit):
    return "".join(c for c in str(value or "") if c in "\n\t" or ord(c)>=32 and ord(c)!=127)[:limit].strip()
def identity(item):
    return (str(item.get("provider") or ""),str(item.get("item_id") or "")) if isinstance(item,dict) else ("","")
def spotify_identity(item,wanted=None):
    if not isinstance(item,dict):return None
    for row in (item.get("provider_mappings") or [])[:32]:
        if not isinstance(row,dict) or row.get("provider_domain")!="spotify" or row.get("available",True) is False:continue
        prov,id_=str(row.get("provider_instance") or ""),str(row.get("item_id") or "")
        if prov and id_ and (wanted is None or (wanted[1]==id_ and wanted[0] in (prov,"spotify"))):return (prov,id_)
    if wanted and wanted[0]=="spotify" and wanted[1] and identity(item)==wanted:return wanted
    return None
def choose_identity(item,detail,source):
    orig=identity(item)
    if orig[0]=="library" and source=="Spotify catalog":
        return spotify_identity(detail) or spotify_identity(item) or orig
    return orig
def listing_query(item,detail,source,tab,offset,limit,filter_):
    provider,id_=choose_identity(item,detail,source)
    cmd={"Albums":"music/artists/artist_albums","Tracks":"music/artists/artist_tracks","Top tracks":"music/artists/top_tracks"}[tab]
    args={"item_id":id_,"provider_instance_id_or_domain":provider,"limit":limit,"offset":offset}
    if tab=="Albums":args.update(sort_field="release_date",sort_direction="desc")
    if filter_:args["search"]=filter_
    return cmd,args
def fallback_query(item,detail,source,offset,filter_):
    if offset!=0:return None
    selected=choose_identity(item,detail,source)
    if selected[0]=="library":return None
    match=spotify_identity(detail,selected) or spotify_identity(item,selected)
    if not match:return None
    provider,id_=match
    name=clean(item.get("name"),160).replace('"'," ").replace("\n"," ").strip()
    suffix=clean(filter_,120).replace('"'," ").replace("\n"," ").strip()
    if not name:return None
    return {"search_query":'artist:"'+name+'"'+(" "+suffix if suffix else ""),"media_types":["track"],"limit":TRACK_LIMIT,"providers":[provider]},match
def matching_tracks(result,match):
    provider,id_=match;found=[];seen=set()
    rows=result.get("tracks",[]) if isinstance(result,dict) else []
    for row in rows[:TRACK_LIMIT]:
        if not isinstance(row,dict) or row.get("media_type")!="track":continue
        valid=False
        for credit in row.get("artists",[]):
            if not isinstance(credit,dict):continue
            if identity(credit) in ((provider,id_),("spotify",id_)) or spotify_identity(credit,(provider,id_)) is not None:
                valid=True;break
        key=identity(row)
        if valid and all(key) and key not in seen:
            seen.add(key);found.append(row)
    return found
def photo_items(detail,base):
    imgs=[]
    for item in (detail,base):
        if not isinstance(item,dict):continue
        if isinstance(item.get("image"),dict):imgs.append(item["image"])
        m=item.get("metadata")
        if isinstance(m,dict):imgs.extend(x for x in (m.get("images") or [])[:12] if isinstance(x,dict))
    out=[];seen=set()
    for im in imgs:
        key=im.get("proxy_id")
        if not isinstance(key,str) or not re.fullmatch(r"[0-9a-fA-F]{64}",key) or key.lower() in seen:continue
        seen.add(key.lower());out.append({"image":im})
        if len(out)>=12:break
    return out

class ArtistPanel(QWidget):
    """Shared compact artist hero used by Qt window and HAMC, backed by owner art cache."""
    def __init__(self,owner,parent=None):
        super().__init__(parent);self.owner=owner;self._identity=None;self._photos=[];self._labels=[];self._signature=None
        self.setSizePolicy(QSizePolicy.Policy.Ignored,QSizePolicy.Policy.Fixed)
        v=QVBoxLayout(self);v.setContentsMargins(4,3,4,3);v.setSpacing(4)
        self.hero_row=QBoxLayout(QBoxLayout.Direction.TopToBottom);v.addLayout(self.hero_row)
        lead=QWidget();head=QHBoxLayout(lead);head.setContentsMargins(0,0,0,0);self.portrait=QLabel("♪");self.portrait.setAlignment(Qt.AlignmentFlag.AlignCenter);self.portrait.setFixedSize(84,84);self.portrait.setObjectName("bpArtwork");head.addWidget(self.portrait)
        words=QVBoxLayout();self.name=QLabel();self.name.setObjectName("bpHeading");self.name.setTextFormat(Qt.TextFormat.PlainText);self.name.setWordWrap(True);words.addWidget(self.name)
        self.info=QLabel();self.info.setTextFormat(Qt.TextFormat.PlainText);self.info.setWordWrap(True);words.addWidget(self.info)
        self.more=QPushButton("Artist information");self.more.setCheckable(True);self.more.toggled.connect(self.toggle_details);words.addWidget(self.more);head.addLayout(words,1);self.hero_row.addWidget(lead,1)
        self.details=QWidget();dv=QVBoxLayout(self.details);dv.setContentsMargins(0,0,0,0)
        self.description=QLabel();self.description.setTextFormat(Qt.TextFormat.PlainText);self.description.setWordWrap(True);self.description.setTextInteractionFlags(Qt.TextInteractionFlag.TextSelectableByMouse)
        description_scroll=QScrollArea();description_scroll.setWidgetResizable(True);description_scroll.setHorizontalScrollBarPolicy(Qt.ScrollBarPolicy.ScrollBarAlwaysOff);description_scroll.setFixedHeight(110);description_scroll.setWidget(self.description);dv.addWidget(description_scroll)
        self.gallery=QScrollArea();self.gallery.setWidgetResizable(True);self.gallery.setFixedHeight(98);self.gallery.setVerticalScrollBarPolicy(Qt.ScrollBarPolicy.ScrollBarAlwaysOff)
        self.gallery_body=QWidget();self.gallery_layout=QHBoxLayout(self.gallery_body);self.gallery_layout.setContentsMargins(0,0,0,0);self.gallery_layout.setSpacing(5);self.gallery.setWidget(self.gallery_body);dv.addWidget(self.gallery);v.addWidget(self.details);self.details.hide()
        nav=QWidget();nav_layout=QVBoxLayout(nav);nav_layout.setContentsMargins(0,0,0,0);nav_layout.setSpacing(4)
        self.sources=QWidget();sr=QHBoxLayout(self.sources);sr.setContentsMargins(0,0,0,0);self.source_buttons={}
        for name in ("Saved library","Spotify catalog"):
            b=QPushButton(name);b.setMinimumWidth(0);b.setSizePolicy(QSizePolicy.Policy.Ignored,QSizePolicy.Policy.Fixed);b.setCheckable(True);b.clicked.connect(lambda _,n=name:self.owner.choose_artist_source(n));sr.addWidget(b,1);self.source_buttons[name]=b
        nav_layout.addWidget(self.sources)
        tr=QHBoxLayout();self.tab_buttons={}
        for name in TABS:
            b=QPushButton(name);b.setMinimumWidth(0);b.setSizePolicy(QSizePolicy.Policy.Ignored,QSizePolicy.Policy.Fixed);b.setCheckable(True);b.clicked.connect(lambda _,n=name:self.owner.choose_artist_tab(n));tr.addWidget(b,1);self.tab_buttons[name]=b
        nav_layout.addLayout(tr);self.hero_row.addWidget(nav,1);self.hide()
    def resizeEvent(self,event):
        super().resizeEvent(event)
        self.hero_row.setDirection(QBoxLayout.Direction.LeftToRight if self.width()>=850 else QBoxLayout.Direction.TopToBottom)
    def toggle_details(self,show):
        self.details.setVisible(show and self.isVisible());self.refresh_photos()
    def sync(self):
        o=self.owner;item=o.collection
        if not isinstance(item,dict) or item.get("media_type")!="artist":self.hide();return
        self.show();detail=o.artist_detail or item;key=identity(item)
        if key!=self._identity:
            self._identity=key;self.more.setChecked(False);self.details.hide();self.portrait.clear();self.portrait.setText("♪")
        self.name.setText(clean(detail.get("name") or item.get("name"),180))
        meta=detail.get("metadata") if isinstance(detail.get("metadata"),dict) else {}
        genres=", ".join(clean(x,48) for x in (meta.get("genres") or [])[:6] if isinstance(x,str))
        self.info.setText("ARTIST"+("  ·  "+genres if genres else ""))
        self.description.setText(clean(meta.get("description"),6000) or "Music Assistant has no artist biography for this source.")
        mapped=identity(item)[0]=="library" and bool(spotify_identity(detail) or spotify_identity(item))
        self.sources.setVisible(mapped)
        for name,b in self.source_buttons.items():
            with QSignalBlocker(b):b.setChecked(o.artist_source==name)
        for name,b in self.tab_buttons.items():
            with QSignalBlocker(b):b.setChecked(o.artist_tab==name)
        photos=photo_items(detail,item);urls=[o.art_url(p,256) for p in photos];urls=[x for x in urls if x]
        if urls!=self._photos:
            self._photos=urls;self.portrait.clear();self.portrait.setText("♪")
            while self.gallery_layout.count():
                w=self.gallery_layout.takeAt(0).widget()
                if w:w.deleteLater()
            self._labels=[]
            for url in urls:
                lab=QLabel("♪");lab.setAlignment(Qt.AlignmentFlag.AlignCenter);lab.setFixedSize(80,80);self.gallery_layout.addWidget(lab);self._labels.append(lab)
            self.gallery_layout.addStretch(1)
        self.gallery.setVisible(bool(urls));self.more.setText("Artist information"+(f" · {len(urls)} photos" if urls else ""))
        self.refresh_photos()
    def refresh_photos(self):
        if not self.isVisible():return
        o=self.owner
        def apply(url,lab):
            pix=o._art_cache.get(url)
            if pix is not None:lab.setPixmap(pix.scaled(lab.size(),Qt.AspectRatioMode.KeepAspectRatio,Qt.TransformationMode.SmoothTransformation))
            else:o.request_art(url)
        if self._photos:apply(self._photos[0],self.portrait)
        if self.more.isChecked():
            for url,lab in zip(self._photos,self._labels):apply(url,lab)
