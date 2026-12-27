"""Direct Music Assistant schema 133 JSON WebSocket client. No browser engine."""
from __future__ import annotations
import json, os, tempfile, uuid, hashlib, stat, importlib
from pathlib import Path
from urllib.parse import urlsplit
from PySide6.QtCore import QObject, Signal, QTimer, QUrl
from PySide6.QtWebSockets import QWebSocket
DEVICE = "HAQt Music Assistant"
CONFIG = Path(os.environ.get("XDG_CONFIG_HOME", str(Path.home()/".config"))) / "haqt" / "music_native"
PAGE = 100
LIBRARIES = {"Playlists":"playlists","Artists":"artists","Albums":"albums","Tracks":"tracks","Radio":"radios"}
MEDIA_TYPES = ["playlist","artist","album","track","radio"]
COLLECTIONS = {"artist":"music/artists/artist_tracks","album":"music/albums/album_tracks","playlist":"music/playlists/playlist_tracks","genre":"music/genres/tracks"}
SEARCH_SOURCES = {"Library + Spotify":["library","spotify"],"Library":["library"],"Spotify":["spotify"],"All providers":None}
SEARCH_TYPES = {"All media":None,"Artists":"artist","Albums":"album","Tracks":"track","Playlists":"playlist","Genres":"genre","Radio":"radio"}
def search_query_args(term,source="Library + Spotify",kind="All media"):
    providers=SEARCH_SOURCES[source];media_type=SEARCH_TYPES[kind]
    if media_type in ("genre","radio"):providers=["library"]
    media_types=[media_type] if media_type else (["artist","album","track","playlist"] if source=="Spotify" else ["artist","album","track","playlist","genre","radio"])
    args={"search_query":term.strip(),"media_types":media_types,"limit":35}
    if providers is not None:args["providers"]=list(providers)
    return args
PLAYER_COMMANDS = {"play","pause","play_pause","previous","next","stop","seek","volume_set","volume_mute"}
QUEUE_COMMANDS = {"shuffle","repeat","crossfade","autoplay","play_index","delete_item","move_item","clear"}
PLAY_OPTIONS = {"play","replace","next","replace_next","add"}
def normalize_server(base):
    if not isinstance(base,str): raise ValueError("Enter an HTTPS Music Assistant server origin")
    u=urlsplit(base.strip().rstrip("/"))
    if u.scheme!="https" or not u.hostname or u.username or u.password or u.query or u.fragment or u.path:
        raise ValueError("Enter an HTTPS Music Assistant server origin, without a path or credentials")
    try:port=u.port
    except ValueError:raise ValueError("Invalid server port") from None
    return "https://"+u.netloc.lower()
def ws_url(base):
    return normalize_server(base).replace("https://","wss://",1)+"/ws"
def _private_directory(directory):
    directory=Path(directory);directory.mkdir(mode=0o700,parents=True,exist_ok=True)
    if directory.is_symlink() or directory.stat().st_uid!=os.getuid():raise PermissionError("Unsafe configuration folder")
    directory.chmod(0o700);return directory
def _read_private(path):
    try:
        path=Path(path)
        if path.is_symlink():return None
        fd=os.open(path,os.O_RDONLY|getattr(os,"O_NOFOLLOW",0))
        try:
            st=os.fstat(fd)
            if not stat.S_ISREG(st.st_mode) or st.st_uid!=os.getuid() or st.st_mode&0o077 or st.st_size>65536:return None
            with os.fdopen(fd,"r",encoding="utf8") as stream:
                fd=-1;return stream.read()
        finally:
            if fd!=-1:os.close(fd)
    except (OSError,UnicodeError):return None
def _write_private(path,value):
    path=Path(path);_private_directory(path.parent)
    fd,temp=tempfile.mkstemp(prefix=".haqt-",dir=path.parent)
    try:
        os.fchmod(fd,0o600)
        with os.fdopen(fd,"w",encoding="utf8") as stream:stream.write(value)
        os.replace(temp,path)
    finally:
        if os.path.exists(temp):os.unlink(temp)
class SecretStore:
    """Use only known OS credential stores. Never fall back to plaintext files."""
    service="HAQt Music Assistant"
    # Do not select via keyring.get_keyring(): third-party fallback backends may
    # write unencrypted token files. Instantiate only vetted OS backends.
    candidates=(("keyring.backends.SecretService","Keyring"),
                ("keyring.backends.kwallet","DBusKeyring"),
                ("keyring.backends.kwallet","DBusKeyringKWallet4"),
                ("keyring.backends.macOS","Keyring"),
                ("keyring.backends.Windows","WinVaultKeyring"))
    def __init__(self,backend=None):
        self.backend=backend
        if backend is None:
            for candidate,classname in self.candidates:
                try:
                    impl=getattr(importlib.import_module(candidate),classname)
                    if impl.priority<=0:continue
                    self.backend=impl();break
                except Exception:continue
    def account(self,server):
        return hashlib.sha256(normalize_server(server).encode()).hexdigest()
    def load(self,server):
        if self.backend is None or not server:return None
        try:return self.backend.get_password(self.service,self.account(server)) or None
        except Exception:return None
    def save(self,server,token):
        if self.backend is None:raise OSError("OS credential store unavailable; session will not be saved.")
        try:self.backend.set_password(self.service,self.account(server),token)
        except Exception:raise OSError("OS credential store unavailable; session will not be saved.") from None
    def forget(self,server):
        if self.backend is None or not server:return
        try:
            if self.backend.get_password(self.service,self.account(server)) is not None:
                self.backend.delete_password(self.service,self.account(server))
        except Exception:raise OSError("Unable to remove remembered session from OS credential store.") from None
class Settings:
    """Local endpoint preferences and private endpoint-scoped MA session files."""
    def __init__(self,directory=None,secret_store=None):
        self.secrets=secret_store if secret_store is not None else SecretStore()
        self.directory=Path(directory) if directory is not None else CONFIG
        self.path=self.directory/"settings.json"
        try:self.data=json.loads(_read_private(self.path) or "{}")
        except (TypeError,ValueError):self.data={}
        if not isinstance(self.data,dict):self.data={}
    def server(self):
        try:return normalize_server(self.data.get("server"))
        except ValueError:return None
    def change_server(self,server):
        self.data["server"]=normalize_server(server);_write_private(self.path,json.dumps(self.data))
    def _key(self,server):
        return hashlib.sha256(normalize_server(server).encode()).hexdigest()
    def player(self,server):
        return self.data.get("players",{}).get(self._key(server),"") if server and isinstance(self.data.get("players",{}),dict) else ""
    def save_player(self,server,player):
        if not server:return
        if not isinstance(self.data.get("players"),dict):self.data["players"]={}
        self.data["players"][self._key(server)]=str(player);_write_private(self.path,json.dumps(self.data))
    def load_token(self,server):return self.secrets.load(server)
    def save_token(self,server,token):self.secrets.save(server,token)
    def forget_token(self,server):self.secrets.forget(server)
def library_query(page,search="",offset=0,favorites=False):
    if page not in LIBRARIES: raise ValueError("Unknown library page")
    args={"limit":PAGE,"offset":max(0,int(offset))}
    if search: args["search"]=search
    if favorites: args["favorite"]=True
    return "music/"+LIBRARIES[page]+"/library_items",args
def collection_query(item,offset=0):
    command=COLLECTIONS[item.get("media_type","")]
    if item.get("media_type")=="genre":return command,{"item_id":str(item["item_id"]),"limit":PAGE,"offset":max(0,int(offset))}
    return command,{"item_id":str(item["item_id"]),"provider_instance_id_or_domain":item["provider"],"limit":PAGE,"offset":max(0,int(offset))}
def player_call(player_id,command,**args):
    if not player_id or command not in PLAYER_COMMANDS: raise ValueError("Unsupported player command")
    return "players/cmd/"+command,{"player_id":player_id,**args}
def queue_call(queue_id,command,**args):
    if not queue_id or command not in QUEUE_COMMANDS: raise ValueError("Unsupported queue command")
    return "player_queues/"+command,{"queue_id":queue_id,**args}
def play_call(player_id,uri,option,shuffle=None):
    if not player_id or not isinstance(uri,str) or not uri or option not in PLAY_OPTIONS:
        raise ValueError("Choose an available player and media item")
    args={"queue_id":player_id,"media":uri,"option":option}
    if shuffle is not None: args["shuffle"]=bool(shuffle)
    return "player_queues/play_media",args
def queue_for(player,queues):
    if not player: return {}
    return queues.get(player.get("active_source")) or queues.get(player.get("synced_to")) or queues.get(player.get("player_id")) or {}
def time_fmt(value):
    if value is None: return "—"
    n=max(0,int(value)); return f"{n//3600}:{n%3600//60:02}:{n%60:02}" if n>=3600 else f"{n//60}:{n%60:02}"
def item_name(item):
    return str(item.get("name") or item.get("title") or "Unknown")
def item_artist(item):
    v=item.get("artists")
    if isinstance(v,list): return ", ".join(str(a.get("name","")) for a in v if isinstance(a,dict))
    return str(item.get("artist") or item.get("owner") or "")
def image_proxy(item,server=None,size=256):
    # Only MA-issued opaque IDs; never load arbitrary artwork origins or paths.
    if not isinstance(item,dict) or size not in (80,160,256,512,1024):return None
    if not server:return None
    imgs=[]
    if isinstance(item.get("image"),dict):imgs.append(item["image"])
    meta=item.get("metadata")
    if isinstance(meta,dict) and isinstance(meta.get("images"),list):imgs.extend(x for x in meta["images"][:12] if isinstance(x,dict))
    def valid(key):return isinstance(key,str) and len(key)==64 and all(c in "0123456789abcdef" for c in key.lower())
    key=next((im["proxy_id"] for im in imgs if valid(im.get("proxy_id"))),None)
    if not key:
        # PlayerMedia.image_url is generated from the server's own imageproxy;
        # discard its origin and use only the canonical opaque path.
        try:
            from urllib.parse import urlsplit
            path=urlsplit(item.get("image_url") or "").path.rstrip("/")
            prefix="/imageproxy/"
            if path.startswith(prefix) and valid(path[len(prefix):]):key=path[len(prefix):]
        except (ValueError,TypeError):pass
    return normalize_server(server)+"/imageproxy/"+key.lower()+"?size="+str(size) if key else None
def lyrics_track(queue):
    """Only the selected active playback queue has a full MA Track to request."""
    if not isinstance(queue,dict) or not queue.get("active"):return None
    current=queue.get("current_item")
    track=current.get("media_item") if isinstance(current,dict) else None
    if not isinstance(track,dict) or track.get("media_type")!="track" or not track.get("item_id") or not track.get("provider"):return None
    return track

def lyrics_display(track,result=None):
    """Render bounded plain text/timestamped LRC; never interpret HTML."""
    import re
    def cleaned(value):
        return "".join(c for c in value[:64000] if c in "\n\r\t" or ord(c)>=32 and ord(c)!=127).strip() if isinstance(value,str) else ""
    if isinstance(result,(tuple,list)) and len(result)>=2:
        plain,timed=map(cleaned,result[:2])
    else:
        metadata=track.get("metadata") if isinstance(track,dict) else None
        metadata=metadata if isinstance(metadata,dict) else {}
        plain,timed=cleaned(metadata.get("lyrics")),cleaned(metadata.get("lrc_lyrics"))
    lines=[]
    for line in timed.splitlines()[:1200]:
        m=re.fullmatch(r"\[(\d{1,3}:\d{2})(?:[.:]\d{1,3})?\]\s*(.*)",line)
        if m and m[2]:lines.append(m[1]+"   "+m[2])
    if lines:return ("Lyrics • timestamps","\n".join(lines)[:64000])
    return ("Lyrics",plain)
class Api(QObject):
    status=Signal(str)
    ready=Signal(dict)
    auth_needed=Signal(str)
    event=Signal(dict)
    error=Signal(str)
    setup_needed=Signal()
    def __init__(self,parent=None,socket=None,token=None,server=None,config_dir=None):
        super().__init__(parent)
        self.settings=Settings(config_dir)
        self.server=normalize_server(server) if server is not None else self.settings.server()
        self.ws=socket or QWebSocket()
        self.ws.connected.connect(self._on_connected)
        self.ws.disconnected.connect(self._on_disconnected)
        self.ws.textMessageReceived.connect(self._message)
        self.ws.errorOccurred.connect(self._socket_error)
        self.pending={}
        self.server_info={}
        self.authenticated=False; self.connected=False; self.closing=False
        self.token=token if token is not None else self.settings.load_token(self.server)
        self.remember=bool(self.token)
        self.reconnect=QTimer(self); self.reconnect.setSingleShot(True); self.reconnect.timeout.connect(self.connect)
    def connect(self):
        if self.closing or self.connected:return
        self.status.emit("Connecting to Music Assistant…")
        if not self.server:self.setup_needed.emit();return
        self.ws.open(QUrl(ws_url(self.server)))
    def configure_server(self,server):
        target=normalize_server(server)
        self.closing=True;self.reconnect.stop();self.ws.abort();self.authenticated=False;self.connected=False
        self.server=target;self.settings.change_server(target);self.token=self.settings.load_token(target);self.remember=bool(self.token)
        self.closing=False;self.connect()
    def close(self):
        self.closing=True; self.reconnect.stop(); self.ws.close()
    def _on_connected(self):
        self.connected=True;self.status.emit("Connected · authenticating")
    def _on_disconnected(self):
        self.connected=False;self.authenticated=False
        pending=list(self.pending.values());self.pending.clear()
        for _,failure,timer in pending:
            timer.stop(); timer.deleteLater()
            if failure: failure("Connection lost; command not retried.")
        self.status.emit("Disconnected · reconnecting")
        if not self.closing:self.reconnect.start(4000)
    def _socket_error(self,*_):
        self.status.emit("Connection unavailable")
        # TLS validation remains enabled; no insecure fallback and no automatic writes.
        if not self.closing and not self.connected:self.reconnect.start(6000)
    def call(self,command,args=None,done=None,failed=None,auth=False):
        if not self.connected or (not self.authenticated and not auth):
            if failed: failed("Connect and sign in first.")
            else:self.error.emit("Connect and sign in first.")
            return None
        message_id=uuid.uuid4().hex
        timer=QTimer(self);timer.setSingleShot(True)
        self.pending[message_id]=(done,failed,timer)
        def expire():
            pair=self.pending.pop(message_id,None)
            if pair:
                cb=pair[1]
                if cb:cb("Music Assistant did not respond in time.")
                elif not auth:self.error.emit("Music Assistant did not respond in time.")
            timer.deleteLater()
        timer.timeout.connect(expire);timer.start(20000)
        self.ws.sendTextMessage(json.dumps({"command":command,"message_id":message_id,"args":args or {}},separators=(",",":")))
        return message_id
    def _message(self,text):
        try:data=json.loads(text)
        except (ValueError,TypeError):return
        if not isinstance(data,dict):return
        if "server_version" in data and "server_id" in data:
            self.server_info=data
            if self.token:self.authenticate(self.token,self.remember)
            else:self.auth_needed.emit("Sign in to your Music Assistant server.")
            return
        if "event" in data:
            if self.authenticated:self.event.emit(data)
            return
        mid=data.get("message_id")
        row=self.pending.pop(mid,None)
        if not row:return
        done,failed,timer=row;timer.stop();timer.deleteLater()
        if "error_code" in data or "error" in data:
            # Never echo raw authentication/server input; display a general message.
            msg="The server rejected this command."
            if failed:failed(msg)
            else:self.error.emit(msg)
        elif done:done(data.get("result"))
    def login(self,user,password,remember=True):
        self.status.emit("Signing in…")
        def got(result):
            result=result if isinstance(result,dict) else {}
            token=result.get("access_token") or result.get("token")
            if not token or result.get("success") is False:
                self.auth_needed.emit("Sign-in failed. Check your Music Assistant credentials.")
                return
            self.authenticate(token,remember)
        self.call("auth/login",{"username":user,"password":password,"device_name":DEVICE},got,self.auth_needed.emit,auth=True)
    def authenticate(self,token,remember=True):
        self.status.emit("Signing in…")
        def failed(msg):
            self.token=None;self.authenticated=False
            self.auth_needed.emit("Session not accepted. Enter your Music Assistant credentials or a session token.")
        def got(result):
            if not isinstance(result,dict) or not result.get("user"):
                failed("");return
            self.token=token;self.remember=remember;self.authenticated=True
            if remember:
                try:self.settings.save_token(self.server,token)
                except OSError:self.error.emit("Signed in, but session could not be saved securely.")
            else:
                try:self.settings.forget_token(self.server)
                except OSError:self.error.emit("Signed in, but unable to delete the previously remembered session.")
            self.status.emit("Connected")
            self.ready.emit(self.server_info)
        self.call("auth",{"token":token,"device_name":DEVICE},got,failed,auth=True)
