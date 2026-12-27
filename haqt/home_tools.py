"""Native Home Assistant tools using the existing authenticated WebSocket.
No browser, app telemetry, external map tiles, external thumbnail downloads or
hidden service calls. Requests are bounded and mutations require a new click.
"""
from datetime import datetime, timezone, timedelta
from urllib.parse import urlsplit
import math
import re
from PySide6.QtCore import Qt, QTimer, QPointF, QRectF
from PySide6.QtGui import QPainter, QPen, QBrush, QColor
from PySide6.QtWidgets import (QDialog, QWidget, QVBoxLayout, QHBoxLayout, QGridLayout, QComboBox,
    QLabel, QPushButton, QTableWidget, QTableWidgetItem, QHeaderView, QAbstractItemView,
    QMessageBox, QInputDialog, QSizePolicy)

TOOLS={"history":"History","logbook":"Activity","energy":"Energy","map":"Map","media-browser":"Media","todo":"To-do lists"}
ENTITY=re.compile(r"^[a-z0-9_]+\.[a-z0-9_]+$")
STAT=re.compile(r"^[a-z0-9_]+[.:][a-z0-9_]+$")
BROWSE=131072;PLAY_MEDIA=512
MAX_ROWS=500

def home_tool_route(path,base):
    """Only known paths on the configured HA origin; never hijack an external site."""
    if not isinstance(path,str):return None
    try:u=urlsplit(path);origin=urlsplit(base)
    except ValueError:return None
    if u.scheme or u.netloc:
        if u.scheme!=origin.scheme or u.netloc.lower()!=origin.netloc.lower() or u.username or u.password:return None
    elif not path.startswith("/"):return None
    parts=u.path.strip("/").split("/")
    if not parts or parts[0] not in TOOLS:return None
    selected=parts[1] if len(parts)>1 and ENTITY.fullmatch(parts[1]) else ""
    return parts[0],selected

def obj(value):return value if isinstance(value,dict) else {}
def array(value):return value if isinstance(value,list) else []
def txt(value,limit=240):
    if value is None:return ""
    return "".join(c for c in str(value)[:limit*2] if c in "\t\n" or ord(c)>=32)[:limit]
def attrs(state):return obj(obj(state).get("attributes"))
def finite(value):
    try:
        n=float(value)
        return n if math.isfinite(n) else None
    except (ValueError,TypeError,OverflowError):return None
def feature(state,bit):
    try:return bool(int(attrs(state).get("supported_features",0))&bit)
    except (ValueError,TypeError):return False
def available(state):return bool(state) and obj(state).get("state") not in ("unavailable","unknown",None)
def utc_window(hours):
    end=datetime.now(timezone.utc);return (end-timedelta(hours=hours)).isoformat(),end.isoformat()
def stamp(value):
    try:
        if isinstance(value,(int,float)):
            n=float(value);dt=datetime.fromtimestamp(n/1000 if n>1e11 else n,timezone.utc)
        else:dt=datetime.fromisoformat(str(value).replace("Z","+00:00"))
        return dt.astimezone().strftime("%Y-%m-%d %H:%M:%S")
    except (ValueError,TypeError,OverflowError,OSError):return "—"
def energy_sources(prefs):
    # Only configured recorder statistic identifiers, not arbitrary entity values.
    allowed={"stat_energy_from","stat_energy_to","stat_consumption","stat_cost","stat_compensation","stat_gas_from","stat_water_from"}
    out={}
    def visit(value,category="",depth=0):
        if depth>5:return
        if isinstance(value,list):
            for row in value[:64]:visit(row,category,depth+1)
        elif isinstance(value,dict):
            category=txt(value.get("type") or category or "Device",40)
            for key,val in value.items():
                if key in allowed and isinstance(val,str) and STAT.fullmatch(val) and len(out)<16:
                    out.setdefault(val,category+" • "+key.removeprefix("stat_").replace("_"," "))
                elif isinstance(val,(list,dict)):visit(val,category,depth+1)
    for key in ("energy_sources","device_consumption","device_consumption_water","device_consumption_gas"):
        visit(obj(prefs).get(key),key.replace("_"," "))
    return out

def safe_media_id(value):
    return isinstance(value,str) and 0<len(value)<=2048 and not any(ord(c)<32 for c in value) and not value.startswith("//") and not re.match(r"(?i)^(?:https?|ftp|file|javascript|data):",value)
def safe_token(value,maxlen=500):
    return isinstance(value,str) and 0<len(value)<=maxlen and not any(ord(c)<32 for c in value)

class LocalPlot(QWidget):
    """Small native plot for numeric samples or local coordinate points."""
    def __init__(self,parent=None):
        super().__init__(parent);self.setMinimumHeight(150);self.setSizePolicy(QSizePolicy.Policy.Expanding,QSizePolicy.Policy.Preferred);self.points=[];self.kind=""
    def set_points(self,kind,points):
        self.kind=kind;self.points=points[:500];self.setVisible(bool(points));self.update()
    def paintEvent(self,_event):
        if not self.points:return
        p=QPainter(self);p.setRenderHint(QPainter.RenderHint.Antialiasing)
        rect=self.rect().adjusted(24,12,-24,-20);p.setPen(QPen(self.palette().color(self.palette().ColorRole.Mid),1));p.drawRect(rect)
        xs=[x[0] for x in self.points];ys=[x[1] for x in self.points]
        x0,x1=min(xs),max(xs);y0,y1=min(ys),max(ys)
        dx=max(x1-x0,1e-6);dy=max(y1-y0,1e-6)
        def px(x):return rect.left()+8+(x-x0)/dx*max(1,rect.width()-16) if x1!=x0 else rect.center().x()
        def py(y):return rect.bottom()-8-(y-y0)/dy*max(1,rect.height()-16) if y1!=y0 else rect.center().y()
        color=self.palette().color(self.palette().ColorRole.Highlight);p.setPen(QPen(color,2));p.setBrush(QBrush(color))
        if self.kind=="history":
            previous=None
            for x,y,_ in self.points:
                q=QPointF(px(x),py(y))
                if previous:p.drawLine(previous,q)
                else:p.drawEllipse(q,3,3)
                previous=q
            p.setPen(self.palette().color(self.palette().ColorRole.Text))
            p.drawText(rect.adjusted(3,2,-3,-2),Qt.AlignmentFlag.AlignTop|Qt.AlignmentFlag.AlignLeft,f"{y1:.5g}")
            p.drawText(rect.adjusted(3,2,-3,-2),Qt.AlignmentFlag.AlignBottom|Qt.AlignmentFlag.AlignLeft,f"{y0:.5g}")
        else:
            for x,y,name in self.points:
                q=QPointF(px(x),py(y));p.drawEllipse(q,4,4)
                p.setPen(self.palette().color(self.palette().ColorRole.Text));p.drawText(QPointF(min(q.x()+5,rect.right()-80),max(q.y()-4,rect.top()+10)),txt(name,22));p.setPen(QPen(color,2))
        p.end()

class HomeToolsDialog(QDialog):
    def __init__(self,parent,client,tool,entity=""):
        super().__init__(parent);self.client=client;self.tool=tool;self.ticket=0;self.closed=False;self.media_stack=[];self.media_rows=[];self.todo_rows=[]
        self.setWindowTitle("Home Tools");self.setAttribute(Qt.WidgetAttribute.WA_DeleteOnClose)
        self.resize(min(840,max(300,parent.width()-24)),min(660,max(380,parent.height()-24)))
        l=QVBoxLayout(self);self.nav=QComboBox();self.nav.setObjectName("home_tools_selector")
        for key,name in TOOLS.items():self.nav.addItem(name,key)
        self.nav.setCurrentIndex(self.nav.findData(tool));l.addWidget(self.nav)
        self.description=QLabel();self.description.setTextFormat(Qt.TextFormat.PlainText);self.description.setWordWrap(True);l.addWidget(self.description)
        self.entity=QComboBox();self.entity.setObjectName("home_tools_entity");self.entity.setSizePolicy(QSizePolicy.Policy.Expanding,QSizePolicy.Policy.Fixed);l.addWidget(self.entity)
        self.range=QComboBox();self.range.addItem("Past hour",1);self.range.addItem("Past 6 hours",6);self.range.addItem("Past 24 hours",24);self.range.setCurrentIndex(1);l.addWidget(self.range)
        self.target=QComboBox();self.target.setObjectName("home_tools_media_target");l.addWidget(self.target)
        for combo in (self.nav,self.entity,self.target):
            combo.setSizeAdjustPolicy(QComboBox.SizeAdjustPolicy.AdjustToMinimumContentsLengthWithIcon);combo.setMinimumContentsLength(4)
        actions=QGridLayout();self.refresh=QPushButton("Refresh");self.back=QPushButton("‹ Back");self.open=QPushButton("Open");self.play=QPushButton("Play");self.refresh.clicked.connect(self.load);self.back.clicked.connect(self.back_media);self.open.clicked.connect(self.open_media);self.play.clicked.connect(self.play_media)
        for i,b in enumerate((self.refresh,self.back,self.open,self.play)):actions.addWidget(b,i//2,i%2)
        l.addLayout(actions)
        self.plot=LocalPlot();l.addWidget(self.plot)
        self.table=QTableWidget(0,3);self.table.setEditTriggers(QAbstractItemView.EditTrigger.NoEditTriggers);self.table.setSelectionBehavior(QAbstractItemView.SelectionBehavior.SelectRows);self.table.setSelectionMode(QAbstractItemView.SelectionMode.SingleSelection)
        self.table.horizontalHeader().setSectionResizeMode(QHeaderView.ResizeMode.Stretch);self.table.verticalHeader().hide();l.addWidget(self.table,1)
        todo=QGridLayout();self.add=QPushButton("Add item");self.complete=QPushButton("Complete / reopen");self.rename=QPushButton("Rename");self.remove=QPushButton("Remove");self.add.clicked.connect(lambda:self.todo_action("add_item"));self.complete.clicked.connect(lambda:self.todo_action("update_item"));self.rename.clicked.connect(lambda:self.todo_action("rename"));self.remove.clicked.connect(lambda:self.todo_action("remove_item"))
        for i,b in enumerate((self.add,self.complete,self.rename,self.remove)):todo.addWidget(b,i//2,i%2)
        l.addLayout(todo)
        self.status=QLabel("");self.status.setTextFormat(Qt.TextFormat.PlainText);self.status.setWordWrap(True);l.addWidget(self.status)
        close=QPushButton("Close");close.clicked.connect(self.close);l.addWidget(close)
        for widget in (self.refresh,self.back,self.open,self.play,self.add,self.complete,self.rename,self.remove,close):widget.setMinimumHeight(34)
        self.nav.currentIndexChanged.connect(self.switch);self.entity.currentIndexChanged.connect(self.entity_changed);self.range.currentIndexChanged.connect(self.load)
        self.target.currentIndexChanged.connect(self.update_buttons);self.table.itemSelectionChanged.connect(self.update_buttons)
        self.table.cellDoubleClicked.connect(lambda *_:self.open_media() if self.tool=="media-browser" else None)
        self.finished.connect(self.closed_dialog);self.setup(entity)
    @property
    def states(self):return getattr(self.client,"states",{}) or {}
    def name(self,e):return txt(attrs(self.states.get(e)).get("friendly_name") or e,120)
    def selected(self):return self.entity.currentData()
    def populate(self,combo,items,preferred=""):
        combo.blockSignals(True);combo.clear()
        for title,e in items:combo.addItem(title,e)
        i=combo.findData(preferred);combo.setCurrentIndex(i if i>=0 else 0);combo.blockSignals(False)
    def switch(self,*_):self.tool=self.nav.currentData();self.setup()
    def select_tool(self,tool,entity=""):
        self.nav.blockSignals(True);self.nav.setCurrentIndex(self.nav.findData(tool));self.nav.blockSignals(False);self.tool=tool;self.setup(entity)
    def setup(self,entity=""):
        self.ticket+=1;self.media_stack=[];self.media_rows=[];self.todo_rows=[];self.plot.set_points("",[])
        hist=self.tool in ("history","logbook");media=self.tool=="media-browser";todo=self.tool=="todo";energy=self.tool=="energy"
        self.entity.setVisible(hist or media or todo);self.range.setVisible(hist or energy);self.target.setVisible(media)
        for b in (self.back,self.open,self.play):b.setVisible(media)
        for b in (self.add,self.complete,self.rename,self.remove):b.setVisible(todo)
        self.description.setText({"history":"Recorded state changes and numeric history for one entity.","logbook":"Recorded activity for one entity, limited to the selected period.","energy":"Configured energy statistics from HA Recorder. Values are recorded changes, not estimated totals.","map":"Local coordinate plot of HA zones and tracked entities. No map tiles or external location sharing.","media-browser":"Browse Home Assistant media sources or a capable player. Nothing plays without confirmation.","todo":"View and manage actual Home Assistant to-do lists."}[self.tool])
        rows=[]
        for e,state in sorted(self.states.items(),key=lambda x:self.name(x[0]).lower()):
            if not ENTITY.fullmatch(e):continue
            if hist or (media and e.startswith("media_player.") and available(state) and feature(state,BROWSE)) or (todo and e.startswith("todo.")):rows.append((self.name(e)+" · "+e,e))
        if media:rows.insert(0,("Home Assistant media sources",""))
        self.populate(self.entity,rows[:1500],entity)
        if media:
            targets=[(self.name(e),e) for e,state in self.states.items() if ENTITY.fullmatch(e) and e.startswith("media_player.") and available(state) and feature(state,PLAY_MEDIA)]
            self.populate(self.target,[("Choose playback player",None)]+targets[:150],entity)
        self.load()
    def entity_changed(self,*_):
        self.media_stack=[]
        if self.tool=="media-browser" and self.selected():
            i=self.target.findData(self.selected());self.target.setCurrentIndex(max(0,i))
        self.load()
    def closed_dialog(self,*_):self.closed=True;self.ticket+=1
    def begin(self):
        self.ticket+=1;self.status.setText("Loading from Home Assistant…");self.refresh.setEnabled(False);return self.ticket
    def guarded_callback(self,ticket,callback):
        def received(value,error):
            if self.closed or ticket!=self.ticket:return
            if error:self.status.setText("Unavailable: "+txt(error,200));self.refresh.setEnabled(True);return
            callback(value)
        return received
    def request(self,request,ticket,callback):
        if not getattr(self.client,"ready",False):self.status.setText("Home Assistant is disconnected.");self.refresh.setEnabled(True);return
        self.client.request(request,self.guarded_callback(ticket,callback))
        def timeout():
            if not self.closed and self.ticket==ticket and not self.refresh.isEnabled():
                self.ticket+=1;self.status.setText("Request timed out. Refresh to try again.");self.refresh.setEnabled(True)
        QTimer.singleShot(18000,timeout)
    def finish(self,message):
        self.status.setText(message);self.refresh.setEnabled(True);self.update_buttons()
    def rows(self,headers,values):
        self.table.clear();self.table.setColumnCount(len(headers));self.table.setHorizontalHeaderLabels(headers)
        self.table.setRowCount(min(len(values),MAX_ROWS))
        for row,record in enumerate(values[:MAX_ROWS]):
            for col,value in enumerate(record):self.table.setItem(row,col,QTableWidgetItem(txt(value,600)))
    def load(self,*_):
        self.plot.set_points("",[]);self.rows(["Result"],[]);self.media_rows=[];self.todo_rows=[]
        ticket=self.begin();e=self.selected();start,end=utc_window(int(self.range.currentData() or 6));self.update_buttons()
        if self.tool in ("history","logbook"):
            if not isinstance(e,str) or e not in self.states or not ENTITY.fullmatch(e):self.finish("No entity available.");return
            req={"type":"history/history_during_period" if self.tool=="history" else "logbook/get_events","start_time":start,"end_time":end,"entity_ids":[e]}
            if self.tool=="history":
                req.update({"minimal_response":True,"no_attributes":True,"significant_changes_only":True})
                self.request(req,ticket,lambda value:self.show_history(value,e))
            else:self.request(req,ticket,self.show_logbook)
        elif self.tool=="energy":self.request({"type":"energy/get_prefs"},ticket,lambda value:self.load_energy(ticket,value,start,end))
        elif self.tool=="map":self.show_map()
        elif self.tool=="media-browser":self.load_media(ticket)
        elif self.tool=="todo":
            if not self.valid_entity(e,"todo"):self.finish("No to-do list available.");return
            if not self.client.ready:self.finish("Home Assistant is disconnected.");return
            self.client.call("todo","get_items",{"entity_id":e},callback=self.guarded_callback(ticket,lambda value:self.show_todo(e,value)),return_response=True)
            QTimer.singleShot(18000,lambda:self.finish("Request timed out; refresh to retry.") if not self.closed and ticket==self.ticket and not self.refresh.isEnabled() else None)
    def show_history(self,value,e):
        entries=array(obj(value).get(e));rows=[];points=[]
        for idx,row in enumerate(entries[:MAX_ROWS]):
            r=obj(row);state=r.get("s",r.get("state"));time=r.get("lu",r.get("last_updated",r.get("lc",r.get("last_changed"))))
            rows.append((stamp(time),txt(state),attrs(self.states.get(e)).get("unit_of_measurement","")))
            n=finite(state);t=finite(time)
            if n is not None and t is not None:points.append((t,n,""))
        self.rows(["Time","State","Unit"],rows);self.plot.set_points("history",points if len(points)>1 else [])
        self.finish(f"{len(rows)} recorded changes"+(" • first 500 shown" if len(entries)>MAX_ROWS else "") if rows else "No recorded history returned for this period.")
    def show_logbook(self,value):
        entries=array(value);rows=[]
        for row in entries[:MAX_ROWS]:
            r=obj(row);rows.append((stamp(r.get("when")),r.get("name") or r.get("entity_id",""),r.get("message") or r.get("state","")))
        self.rows(["Time","Entity","Activity"],rows)
        self.finish(f"{len(rows)} recorded events"+(" • first 500 shown" if len(entries)>MAX_ROWS else "") if rows else "No recorded activity returned for this period.")
    def load_energy(self,ticket,value,start,end):
        sources=energy_sources(value)
        if not sources:self.finish("No supported energy statistic sources configured in Home Assistant.");return
        def metadata(result):
            units={r.get("statistic_id"):r.get("unit_of_measurement") or r.get("statistics_unit_of_measurement") for r in array(result) if isinstance(r,dict)}
            req={"type":"recorder/statistics_during_period","start_time":start,"end_time":end,"statistic_ids":list(sources),"period":"hour","types":["change"]}
            self.request(req,ticket,lambda stats:self.show_energy(sources,units,stats))
        self.request({"type":"recorder/get_statistics_metadata","statistic_ids":list(sources)},ticket,metadata)
    def show_energy(self,sources,units,value):
        rows=[]
        for e,name in sources.items():
            series=array(obj(value).get(e));numbers=[v for v in (finite(obj(s).get("change")) for s in series[:48]) if v is not None]
            rows.append((name,e,f"{sum(numbers):.6g}" if numbers else "No recorded change",units.get(e) or "Unit not reported",f"{len(numbers)} recorded buckets"))
        self.rows(["Source","Statistic","Recorded change","Unit","Coverage"],rows);self.finish("Recorded hourly change for configured sources (up to 16); missing buckets are not estimated.")
    def show_map(self):
        rows=[];points=[]
        for e,state in self.states.items():
            if not e.startswith(("device_tracker.","person.","zone.")):continue
            a=attrs(state);lat=finite(a.get("latitude"));lon=finite(a.get("longitude"))
            if lat is None or lon is None or not -90<=lat<=90 or not -180<=lon<=180:continue
            rows.append((self.name(e),obj(state).get("state",""),f"{lat:.5f}",f"{lon:.5f}",a.get("radius","") if e.startswith("zone.") else ""))
            points.append((lon,lat,self.name(e)))
            if len(rows)>=100:break
        self.rows(["Entity","State","Latitude","Longitude","Zone radius (m)"],rows);self.plot.set_points("map",points)
        self.finish(("Local coordinates only; no street map or transmitted location data."+(" Showing last received coordinates while disconnected." if not self.client.ready else "")) if rows else "No valid coordinates are reported by Home Assistant.")
    def valid_entity(self,e,domain,bit=0):
        return isinstance(e,str) and bool(ENTITY.fullmatch(e)) and e.startswith(domain+".") and available(self.states.get(e)) and (not bit or feature(self.states.get(e),bit))
    def load_media(self,ticket):
        player=self.selected();req={"type":"media_source/browse_media"}
        if player:
            if not self.valid_entity(player,"media_player",BROWSE):self.finish("Selected player does not support browsing.");return
            req={"type":"media_player/browse_media","entity_id":player}
        if self.media_stack:
            item=self.media_stack[-1];mid=item.get("media_content_id");kind=item.get("media_content_type")
            if not safe_media_id(mid) or (player and not safe_token(kind,80)):self.finish("Unsupported media folder identifier.");return
            req["media_content_id"]=mid
            if player:req["media_content_type"]=kind
        self.request(req,ticket,self.show_media)
    def show_media(self,value):
        payload=obj(value);self.media_rows=[obj(x) for x in array(payload.get("children"))[:MAX_ROWS] if isinstance(x,dict)]
        rows=[(r.get("title","Untitled"),r.get("media_class") or r.get("media_content_type",""),"Folder" if r.get("can_expand") else "Playable" if r.get("can_play") else "Unavailable") for r in self.media_rows]
        self.rows(["Title","Type","Available action"],rows);self.finish((txt(payload.get("title")) or "Media")+" • "+str(len(rows))+" items"+(" (first 500)" if len(array(payload.get("children")))>MAX_ROWS else ""))
    def selected_row(self,rows):
        i=self.table.currentRow();return rows[i] if 0<=i<len(rows) else None
    def open_media(self):
        item=self.selected_row(self.media_rows)
        if self.tool!="media-browser" or not item or item.get("can_expand") is not True or not safe_media_id(item.get("media_content_id")) or len(self.media_stack)>=12:return
        self.media_stack.append(item);self.load()
    def back_media(self):
        if self.tool=="media-browser" and self.media_stack:self.media_stack.pop();self.load()
    def play_media(self):
        item=self.selected_row(self.media_rows);target=self.target.currentData()
        if self.tool!="media-browser" or not item or item.get("can_play") is not True or not self.valid_entity(target,"media_player",PLAY_MEDIA) or not safe_media_id(item.get("media_content_id")) or not safe_token(item.get("media_content_type"),80):return
        if not self.confirm("Play media",f"Play {txt(item.get('title'),100)} on {self.name(target)}?"):return
        if not self.valid_entity(target,"media_player",PLAY_MEDIA):return
        self.mutate("media_player","play_media",{"entity_id":target,"media_content_id":item["media_content_id"],"media_content_type":item["media_content_type"]},reload=False)
    def show_todo(self,e,value):
        payload=obj(value);response=obj(payload.get("response",payload));items=array(obj(response.get(e)).get("items"))
        self.todo_rows=[obj(r) for r in items[:MAX_ROWS] if isinstance(r,dict)]
        self.rows(["Item","Status","Due","Description"],[(r.get("summary",""),r.get("status",""),r.get("due",""),r.get("description","")) for r in self.todo_rows])
        self.finish(f"{len(self.todo_rows)} list items"+(" • first 500 shown" if len(items)>MAX_ROWS else ""))
    def confirm(self,title,message):
        box=QMessageBox(QMessageBox.Icon.Question,title,message,QMessageBox.StandardButton.Yes|QMessageBox.StandardButton.No,self);box.setTextFormat(Qt.TextFormat.PlainText);box.setDefaultButton(QMessageBox.StandardButton.No);return box.exec()==QMessageBox.StandardButton.Yes
    def todo_action(self,action):
        e=self.selected();item=self.selected_row(self.todo_rows)
        if self.tool!="todo" or not self.valid_entity(e,"todo") or not self.client.ready:return
        state=self.states[e];data={"entity_id":e};bit={"add_item":1,"update_item":4,"rename":4,"remove_item":2}.get(action,0)
        if not bit or not feature(state,bit):return
        if action=="add_item":
            name,ok=QInputDialog.getText(self,"Add item","New item:")
            if not ok or not safe_token(name.strip(),200):return
            data["item"]=name.strip();message=f"Add {name.strip()} to {self.name(e)}?"
        else:
            if not item or not safe_token(item.get("uid")):return
            data["item"]=item["uid"];name=txt(item.get("summary"),100)
            if action=="rename":
                new,ok=QInputDialog.getText(self,"Rename item","New name:",text=name)
                if not ok or not safe_token(new.strip(),200):return
                data["rename"]=new.strip();message=f"Rename {name} to {new.strip()}?";action="update_item"
            elif action=="update_item":
                status=item.get("status")
                if status not in ("needs_action","completed"):return
                data["status"]="completed" if status=="needs_action" else "needs_action";message=f"{'Complete' if status=='needs_action' else 'Reopen'} {name}?"
            else:message=f"Remove {name} from {self.name(e)}?"
        if not self.confirm("Confirm to-do action",message) or not self.valid_entity(e,"todo",bit):return
        self.mutate("todo",action,data)
    def mutate(self,domain,action,data,reload=True):
        if not self.client.ready:return
        ticket=self.begin();self.update_buttons()
        def result(_):self.finish("Home Assistant accepted the action.");self.load() if reload else None
        self.client.call(domain,action,data,callback=self.guarded_callback(ticket,result))
        QTimer.singleShot(18000,lambda:self.finish("Action outcome unconfirmed; refresh before retrying.") if not self.closed and ticket==self.ticket and not self.refresh.isEnabled() else None)
    def update_buttons(self,*_):
        media=self.tool=="media-browser";todo=self.tool=="todo";ready=self.refresh.isEnabled() and bool(getattr(self.client,"ready",False));item=self.selected_row(self.media_rows);task=self.selected_row(self.todo_rows);e=self.selected()
        self.back.setEnabled(media and ready and bool(self.media_stack));self.open.setEnabled(media and ready and bool(item and item.get("can_expand") is True));self.play.setEnabled(media and ready and bool(item and item.get("can_play") is True and self.valid_entity(self.target.currentData(),"media_player",PLAY_MEDIA)))
        for b,bit,needs in ((self.add,1,False),(self.complete,4,True),(self.rename,4,True),(self.remove,2,True)):
            b.setEnabled(todo and ready and self.valid_entity(e,"todo",bit) and (not needs or bool(task and safe_token(task.get("uid")))))

def show_home_tool(owner,client,tool,entity=""):
    old=getattr(owner,"_home_tools_dialog",None)
    if old is not None:
        old.select_tool(tool,entity);old.show();old.raise_();return old
    dialog=HomeToolsDialog(owner,client,tool,entity);owner._home_tools_dialog=dialog
    dialog.finished.connect(lambda *_:setattr(owner,"_home_tools_dialog",None) if getattr(owner,"_home_tools_dialog",None) is dialog else None)
    dialog.show();return dialog
