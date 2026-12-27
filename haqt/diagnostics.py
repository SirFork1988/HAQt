"""Opt-in local HAQt diagnostics; never transmit during collection.

Only explicit, allowlisted technical metadata is recorded. Arbitrary messages,
HA payloads, exception text, file names, widget titles and resource URLs are
intentionally not accepted, even in verbose mode.
"""
from collections import deque
from pathlib import Path
from urllib.parse import urlencode
import json, math, os, platform, re, stat, sys, threading, time, traceback

ISSUE_BASE = "https://github.com/SirFork1988/HAQt/issues/new"
MAX_ISSUE_URL = 5000
MAX_REPORT_CHARS = 18000
MAX_EVENT_BYTES = 4096
EVENTS = frozenset(("startup", "connection", "render", "layout", "shutdown",
                    "exception", "qt", "compatibility", "diagnostics", "action",
                    "auth", "navigation", "renderer", "warning"))
PLATFORM = frozenset(("Linux","Windows","Darwin","FreeBSD","Other"))
SESSION = frozenset(("wayland","x11","mir","tty","unspecified"))
DESKTOPS = frozenset(("kde","gnome","xfce","lxqt","mate","cinnamon","cosmic",
                      "sway","hyprland","i3","pantheon","budgie","windows","macos","other"))
QT_PLATFORMS = frozenset(("xcb","wayland","wayland-egl","windows","cocoa","offscreen","minimal",
                          "eglfs","linuxfb","vnc","android","ios","unknown"))
PHASES = frozenset(("startup","shutdown","connection","render","layout","ui","auth","action",
                    "navigation","network","dashboard","setup","qt","other"))
ERRORS = frozenset(("ValueError","TypeError","RuntimeError","AttributeError","KeyError","IndexError",
                    "PermissionError","FileNotFoundError","TimeoutError","ConnectionError","OSError",
                    "RecursionError","MemoryError","OverflowError","AssertionError","NotImplementedError",
                    "ImportError","ModuleNotFoundError","KeyboardInterrupt","SystemExit",
                    "SSLError","HTTPError","RequestException","ConnectTimeout","ReadTimeout","Exception"))
COMPAT_KEYS = ("supported","unsupported","features","unsupported_features","alternate_actions","frontend_strategies")
COUNT_KEYS = frozenset(("width","height","x","y","available_width","available_height","screen_count","widget_count",
                        "visible_widgets","dashboard_count","view_count","card_count","entity_count","count",
                        "features","unsupported_features","supported","unsupported","errors","warnings",
                        "render_count","failure_count","success_count","failed_cards","rendered_cards","line",
                        "attempt","http_status","columns","rows","layout_count","max_width","max_height"))
METRIC_KEYS = frozenset(("scale","dpr","refresh_hz","dpi","duration_ms","elapsed_ms","ratio"))
BOOL_KEYS = frozenset(("success","verbose","connected","visible","maximized","fullscreen","is_primary","detail"))
ENUM_KEYS = {
    "phase": PHASES, "where": PHASES, "platform": PLATFORM, "qt_platform": QT_PLATFORMS,
    "session": SESSION, "desktop": DESKTOPS,
    "renderer": frozenset(("native-qt","native","fallback","placeholder","compatibility","unknown")),
    "status": frozenset(("ok","error","failed","ready","connected","disconnected","connecting","unknown","warning")),
    "severity": frozenset(("debug","info","warning","critical","fatal","unknown")),
    "category": frozenset(("qpa","display","compositor","scenegraph","rhi","graphics","layout","network","other")),
    "cause": frozenset(("geometry","scale","paint","surface","context","opengl","egl","vulkan","wayland","xcb","network","other")),
    "error_type": ERRORS,
    "component": frozenset(("haqt","qt","stdlib","dependency","unknown")),
}
VERSION_KEYS = frozenset(("python","qt_version","pyside_version","kernel_version","app_version"))
VERSION_RE = re.compile(r"^\d+(?:\.\d+){0,3}(?:[a-z]\d+)?$")
def _version(value):
    # Kernel descriptions sometimes contain build-user or host strings.
    # The generic numeric version alone suffices for reproducibility.
    if not isinstance(value,str):return None
    m=re.match(r"\d+(?:\.\d+){0,3}(?:[a-z]\d+)?",value)
    return m.group() if m else None

def _num(value,lo=-100000,hi=1000000):
    if type(value) is int:return min(hi,max(lo,value))
    if type(value) is not float or not math.isfinite(value):return None
    return min(hi,max(lo,value))

def compatibility_counts(report):
    """Aggregate by compatibility class, never disclose card/entity names."""
    if not isinstance(report,dict):return {}
    out={}
    for key in COMPAT_KEYS:
        v=report.get(key)
        if isinstance(v,dict):
            n=sum(min(100000,max(0,x)) for x in v.values() if type(x) is int)
            out[key]=min(n,1000000)
        elif type(v) is int:
            out[key]=min(1000000,max(0,v))
    return out

def _safe_fields(fields, *, include_nested=True):
    if not isinstance(fields,dict):return {}
    result={}
    for key,value in fields.items():
        if key in COUNT_KEYS and type(value) is int:
            result[key]=int(_num(value,-100000 if key in ("x","y") else 0,1000000))
        elif key in METRIC_KEYS:
            n=_num(value,0,1000000)
            if n is not None:result[key]=round(n,3)
        elif key in BOOL_KEYS and type(value) is bool:
            result[key]=value
        elif key in ENUM_KEYS and isinstance(value,str):
            if value in ENUM_KEYS[key]:result[key]=value
        elif key in VERSION_KEYS:
            v=_version(value)
            if v is not None:result[key]=v
        elif include_nested and key=="compatibility":
            result[key]=compatibility_counts(value)
        elif include_nested and key=="screens" and isinstance(value,(list,tuple)):
            result[key]=[_safe_fields(v,include_nested=False) for v in value[:16] if isinstance(v,dict)]
        elif include_nested and key=="window":
            result[key]=_safe_fields(value,include_nested=False)
        elif include_nested and key=="frames" and isinstance(value,(list,tuple)):
            result[key]=[_safe_fields(v,include_nested=False) for v in value[-12:] if isinstance(v,dict)]
    return result

def _safe_record(record):
    if not isinstance(record,dict):return {}
    event=record.get("event")
    if event not in EVENTS:return {}
    safe={"event":event}
    stamp=record.get("utc")
    if isinstance(stamp,str) and re.fullmatch(r"\d{4}-\d\d-\d\dT\d\d:\d\d:\d\dZ",stamp):safe["utc"]=stamp
    safe.update(_safe_fields(record))
    return safe

def _runtime_metadata(app=None):
    system=platform.system()
    data={
        "python": platform.python_version(),
        "platform": system if system in PLATFORM else "Other",
        "kernel_version":platform.release(),
        "session":os.getenv("XDG_SESSION_TYPE","").lower(),
    }
    # Never include raw XDG_CURRENT_DESKTOP, WAYLAND_DISPLAY, DISPLAY,
    # environment dumps, hostname, driver-provided display names or argv.
    desk=next((p for p in re.split("[:;]",os.getenv("XDG_CURRENT_DESKTOP","").lower()) if p in DESKTOPS),"other")
    data["desktop"]=desk
    if data["session"] not in SESSION:data["session"]="unspecified"
    try:
        from . import __version__ as version
        data["app_version"]=version
    except (ImportError,ValueError):
        try:
            from importlib.metadata import version as v
            data["app_version"]=v("haqt")
        except Exception:pass
    try:
        from PySide6 import __version__ as pyside_version
        from PySide6.QtCore import qVersion
        data["pyside_version"]=pyside_version;data["qt_version"]=qVersion()
        if app is not None:
            name=app.platformName()
            data["qt_platform"]=name if name in QT_PLATFORMS else "unknown"
    except Exception:pass
    return _safe_fields(data)

def layout_metadata(window=None,app=None,compatibility=None,renderer=None):
    """Qt geometry only: no titles, object names, display IDs or source."""
    out={}
    if compatibility is not None:out["compatibility"]=compatibility_counts(compatibility)
    if isinstance(renderer,dict):
        # Do not merge arbitrary input into screen/window/frame structures.
        out.update(_safe_fields(renderer,include_nested=False))
    if app is None:
        try:
            from PySide6.QtWidgets import QApplication
            app=QApplication.instance()
        except ImportError:pass
    if app is not None:
        try:
            screens=app.screens();primary=app.primaryScreen();data=[]
            for i,s in enumerate(screens[:16]):
                g=s.geometry();a=s.availableGeometry()
                data.append({"x":g.x(),"y":g.y(),"width":g.width(),"height":g.height(),
                    "available_width":a.width(),"available_height":a.height(),
                    "scale":s.devicePixelRatio(),"refresh_hz":s.refreshRate(),
                    "dpi":s.logicalDotsPerInch(),"is_primary":s is primary})
            out["screen_count"]=len(screens);out["screens"]=data
        except (RuntimeError,AttributeError,TypeError):pass
    if window is not None:
        try:
            rect=window.geometry()
            out["window"]={"x":rect.x(),"y":rect.y(),"width":rect.width(),"height":rect.height(),
                "scale":window.devicePixelRatioF(),"maximized":window.isMaximized(),
                "fullscreen":window.isFullScreen(),"visible":window.isVisible()}
            from PySide6.QtWidgets import QWidget
            widgets=window.findChildren(QWidget)
            out["widget_count"]=len(widgets);out["visible_widgets"]=sum(w.isVisible() for w in widgets)
        except (RuntimeError,AttributeError,TypeError,ImportError):pass
    return _safe_fields(out)

def _default_dir():
    if os.name=="nt":return Path(os.getenv("LOCALAPPDATA") or (Path.home()/"AppData/Local"))/"HAQt"/"diagnostics"
    if sys.platform=="darwin":return Path.home()/"Library/Logs/HAQt"
    return Path(os.getenv("XDG_STATE_HOME") or (Path.home()/".local/state"))/"haqt"

def _stack_metadata(tb):
    out=[]
    while tb is not None:
        frame=tb.tb_frame
        name=frame.f_globals.get("__name__","")
        if not isinstance(name,str):name=""
        root=name.split(".",1)[0]
        component="haqt" if root in ("haqt","music_native") else "qt" if root=="PySide6" else "stdlib" if root in sys.stdlib_module_names else "dependency"
        out.append({"component":component,"line":tb.tb_lineno})
        tb=tb.tb_next
    return out[-12:]

class Diagnostics:
    def __init__(self,log_dir=None,*,verbose=False,max_bytes=131072,backups=2):
        self.verbose=bool(verbose);self.max_bytes=max(2048,min(1048576,int(max_bytes)))
        self.backups=max(0,min(5,int(backups)));self.path=Path(log_dir or _default_dir())/"diagnostics.log"
        self._recent=deque(maxlen=100);self._lock=threading.RLock();self._closed=False
        self._sys_hook=None;self._thread_hook=None;self._qt_hook=None;self._previous_qt=None
        self._qt_installed=False;self._startup={};self._layout={};self.disk_available=True
        self._qt_recent={};self._qt_rate=deque(maxlen=64)
        try:self.path.parent.mkdir(parents=True,exist_ok=True,mode=0o700)
        except OSError:self.disk_available=False

    def set_verbose(self,value):
        self.verbose=bool(value)
        self.log_event("diagnostics",verbose=self.verbose)

    def _write(self,record):
        raw=(json.dumps(record,ensure_ascii=True,separators=(",",":"),allow_nan=False)+"\n").encode()
        if len(raw)>min(self.max_bytes,MAX_EVENT_BYTES):
            # Geometry-heavy snapshots still retain aggregate counts. A
            # shorter ring entry avoids producing oversized report records.
            record={k:v for k,v in record.items() if k not in ("screens","frames")}
            raw=(json.dumps(record,ensure_ascii=True,separators=(",",":"))+"\n").encode()
        self._recent.append(record)
        if not self.disk_available or len(raw)>self.max_bytes:return
        # Private regular files only, with restrictive permissions even after
        # each rollover. Never follow symlinks to arbitrary destinations.
        try:
            if self.path.is_symlink():raise OSError("unsafe log path")
            size=self.path.stat().st_size if self.path.exists() else 0
            if size+len(raw)>self.max_bytes:
                if not self.backups:
                    if self.path.exists():self.path.unlink()
                else:
                    for n in range(self.backups,0,-1):
                        target=self.path.with_name(self.path.name+f".{n}")
                        source=self.path if n==1 else self.path.with_name(self.path.name+f".{n-1}")
                        if source.is_symlink() or target.is_symlink():raise OSError("unsafe log rollover")
                        if source.exists():os.replace(source,target)
            fd=os.open(self.path,os.O_WRONLY|os.O_CREAT|os.O_APPEND|getattr(os,"O_NOFOLLOW",0),0o600)
            try:
                if not stat.S_ISREG(os.fstat(fd).st_mode):raise OSError("not a regular log")
                if hasattr(os,"fchmod"):os.fchmod(fd,0o600)
                os.write(fd,raw)
            finally:os.close(fd)
        except OSError:
            self.disk_available=False

    def log_event(self,event,**fields):
        if not isinstance(event,str) or event not in EVENTS: event="warning"
        if fields.get("detail") is True and not self.verbose:return
        record={"event":event,"utc":time.strftime("%Y-%m-%dT%H:%M:%SZ",time.gmtime())}
        record.update(_safe_fields(fields))
        with self._lock:
            if not self._closed:self._write(record)

    def log_exception(self,exc,where="other",tb=None):
        name=type(exc).__name__;name=name if name in ERRORS else "Exception"
        self.log_event("exception",where=where if where in PHASES else "other",error_type=name,
                       frames=_stack_metadata(tb if tb is not None else getattr(exc,"__traceback__",None)))

    def capture_startup(self,app=None,window=None):
        self._startup=_runtime_metadata(app)
        self.log_event("startup",**self._startup)
        if window is not None or app is not None:self.capture_layout(window,app=app)
        if app is not None:self.install_qt_handler()
        return dict(self._startup)

    def capture_layout(self,window=None,*,app=None,compatibility=None,renderer=None):
        self._layout=layout_metadata(window,app,compatibility,renderer)
        self.log_event("layout",**self._layout)
        return dict(self._layout)

    def install_hooks(self):
        if self._sys_hook is not None:return
        self._previous_sys=sys.excepthook;self._previous_thread=threading.excepthook
        def syshook(exc_type,exc,tb):
            try:
                self.log_exception(exc,"ui",tb)
                # Avoid default traceback: exception strings can contain URLs,
                # file paths, tokens and HA entity identifiers.
                sys.stderr.write("HAQt: unexpected error; see Diagnostics and Send Bug Report.\n")
            except Exception:pass
        def threadhook(args):
            try:self.log_exception(args.exc_value,"ui",args.exc_traceback)
            except Exception:pass
        self._sys_hook=syshook;self._thread_hook=threadhook
        sys.excepthook=syshook;threading.excepthook=threadhook

    def install_qt_handler(self):
        if self._qt_installed:return
        try:
            from PySide6.QtCore import qInstallMessageHandler,QtMsgType
            levels={QtMsgType.QtDebugMsg:"debug",QtMsgType.QtInfoMsg:"info",QtMsgType.QtWarningMsg:"warning",
                    QtMsgType.QtCriticalMsg:"critical",QtMsgType.QtFatalMsg:"fatal"}
            def handler(kind,context,message):
                try:
                    severity=levels.get(kind,"unknown")
                    if severity in ("debug","info") and not self.verbose:return
                    cat=getattr(context,"category","") or ""
                    category=next((bucket for prefix,bucket in (
                        ("qt.qpa","qpa"),("qt.scenegraph","scenegraph"),("qt.rhi","rhi"),
                        ("qt.gui","graphics"),("qt.widgets","layout"),("qt.network","network")
                    ) if isinstance(cat,str) and cat.startswith(prefix)),"other")
                    # Match only a fixed diagnosis word; never retain message,
                    # context filename/function, or arbitrary category names.
                    msg=message.lower() if isinstance(message,str) else ""
                    cause=next((k for k in ("geometry","scale","paint","surface","context","opengl","egl","vulkan","wayland","xcb","network") if k in msg),"other")
                    # A broken graphics context can emit hundreds of identical
                    # messages per second. Bound logger load during failures.
                    now=time.monotonic();key=(severity,category,cause)
                    with self._lock:
                        if now-self._qt_recent.get(key,float("-inf"))<(.2 if self.verbose else 1.):return
                        while self._qt_rate and now-self._qt_rate[0]>=1.:self._qt_rate.popleft()
                        if len(self._qt_rate)>=40:return
                        self._qt_recent[key]=now;self._qt_rate.append(now)
                        self.log_event("qt",category=category,cause=cause,severity=severity)
                except Exception:pass
            self._qt_hook=handler;self._previous_qt=qInstallMessageHandler(handler)
            self._qt_installed=True
        except (ImportError,AttributeError,RuntimeError):pass

    def _tail(self):
        records=[]
        # Parse bounded logs again through the same allowlist: accidentally
        # edited or corrupt files cannot disclose new keys in exported reports.
        for n in range(self.backups,-1,-1):
            p=self.path.with_name(self.path.name+f".{n}") if n else self.path
            try:
                if p.is_symlink():continue
                with p.open("rb") as f:
                    f.seek(max(0,p.stat().st_size-self.max_bytes));blob=f.read(self.max_bytes)
                for line in blob.splitlines()[-100:]:
                    try:
                        obj=_safe_record(json.loads(line))
                        if obj:records.append(obj)
                    except (ValueError,TypeError,UnicodeError):pass
            except OSError:pass
        # Memory ring fallback for an unwritable log location.
        if not records:return list(self._recent)
        return records[-100:]

    def make_report(self,*,app=None,window=None,compatibility=None,renderer=None,summary=""):
        # Always take a fresh snapshot, even when there is no exception.
        runtime=_runtime_metadata(app)
        if window is not None or app is not None:
            layout=layout_metadata(window,app,compatibility,renderer)
        else:
            layout=dict(self._layout)
            if compatibility is not None:layout["compatibility"]=compatibility_counts(compatibility)
            if isinstance(renderer,dict):layout.update(_safe_fields(renderer,include_nested=False))
        with self._lock:
            snapshot={"runtime":runtime or self._startup,"layout":layout,"verbose":self.verbose}
            events=self._tail()
        # Include only newest bounded, sanitized events; drop oldest first to
        # keep reports useful even after a long verbose session.
        while True:
            body=json.dumps({"snapshot":snapshot,"recent_events":events},indent=2,ensure_ascii=True)
            if len(body)<=MAX_REPORT_CHARS-2000 or not events:break
            events=events[1:]
        note=sanitize_user_text(summary).strip()[:1000]
        return ("## What happened?\n"+(note or "Describe what you were doing and what looked wrong.")+
            "\n\n## HAQt diagnostics (technical metadata only)\n```json\n"+body+"\n```\n"+
            "\nReview before submitting. Credentials, server origins, entity names, resource source and private paths are not captured automatically.\n")

    def close(self):
        with self._lock:
            if self._closed:return
            self._closed=True
        if self._sys_hook is not None and sys.excepthook is self._sys_hook:sys.excepthook=self._previous_sys
        if self._thread_hook is not None and threading.excepthook is self._thread_hook:threading.excepthook=self._previous_thread
        if self._qt_installed:
            try:
                from PySide6.QtCore import qInstallMessageHandler
                qInstallMessageHandler(self._previous_qt)
            except Exception:pass

def install(*,log_dir=None,verbose=False):
    """Install local-only unhandled-exception hooks before app initialization."""
    diag=Diagnostics(log_dir,verbose=verbose);diag.install_hooks();return diag

_PRIVATE_PATTERNS=(
    (r"(?i)\b(?:https?|wss?|file)://[^\s<>'`\"]+", "[redacted URL]"),
    (r"(?i)\bBearer\s+[^\s,;\"]+", "[redacted credential]"),
    (r"\beyJ[A-Za-z0-9_-]+\.[A-Za-z0-9_-]+\.[A-Za-z0-9_-]+\b", "[redacted token]"),
    (r"\b(?:gh[pousr]_[A-Za-z0-9_]+|github_pat_[A-Za-z0-9_]+|sk-[A-Za-z0-9_-]{12,})\b","[redacted token]"),
    (r"(?i)\b(?:password|authorization|access_token|refresh_token|api_key|secret|token)\s*[:=]\s*[^\s,;]+","[redacted credential]"),
    (r"\b[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\.[A-Za-z]{2,}\b","[redacted email]"),
    (r"(?i)\b(?:light|switch|sensor|binary_sensor|script|automation|input_boolean|input_select|input_number|input_text|media_player|climate|cover|lock|device_tracker|person|camera|scene|fan|button|number|select|text|weather|alarm_control_panel)\.[A-Za-z0-9_]+\b","[redacted entity]"),
    (r"(?i)\b(?:[a-z0-9][a-z0-9-]*\.)+(?:local|lan|internal|home|localhost)\b", "[redacted host]"),
    (r"\b(?:\d{1,3}\.){3}\d{1,3}\b", "[redacted address]"),
    (r"(?i)\b(?:[0-9a-f]{2}:){5}[0-9a-f]{2}\b","[redacted address]"),
    (r"(?i)\b(?:[0-9a-f]{1,4}:){2,}[0-9a-f:]{0,39}\b","[redacted address]"),
    (r"(?i)\b[0-9a-f]{8}-(?:[0-9a-f]{4}-){3}[0-9a-f]{12}\b","[redacted identifier]"),
    (r"(?i)\b[A-Z]:\\[^\s<>'`\"]+","[redacted path]"),
    (r"(?<![\w])/(?:[^\s<>'`\"]+/)+[^\s<>'`\"]*","[redacted path]"),
    (r"(?m)^\s*(?:<script\b|function\s+\w+\s*\(|(?:const|let|var)\s+\w+\s*=|import\s+.+\s+from\s+)[^\n]*","[redacted source]"),
)
def sanitize_user_text(text):
    """Defense-in-depth for explicitly edited text, not an arbitrary DLP system."""
    if not isinstance(text,str):return ""
    text=text[:MAX_REPORT_CHARS]
    for pattern,replacement in _PRIVATE_PATTERNS:
        text=re.sub(pattern,replacement,text)
    return text

def issue_url(title,body):
    """Return prefilled public issue URL; body stays local when oversized."""
    title=sanitize_user_text(title).strip()[:160] or "HAQt bug report"
    body=sanitize_user_text(body)
    url=ISSUE_BASE+"?"+urlencode({"title":title,"body":body})
    if len(url)>MAX_ISSUE_URL:return ISSUE_BASE+"?"+urlencode({"title":title}),True
    return url,False
