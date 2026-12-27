"""Home Assistant OAuth + WebSocket client. No embedded browser or raw token logs."""
import base64,hashlib,hmac,json,secrets,re,threading,urllib.parse
from http.server import HTTPServer,BaseHTTPRequestHandler
import requests
from PySide6.QtCore import QObject,Signal,QTimer,QUrl
from PySide6.QtGui import QDesktopServices
from PySide6.QtWebSockets import QWebSocket
from keyring.backends.SecretService import Keyring

from .model import normalize_url
SERVICE='HAQt'
def service_message(ready,domain,service,data,return_response=False):
 if not ready:raise ValueError('Not connected')
 if not re.fullmatch(r'[a-z0-9_]+',domain) or not re.fullmatch(r'[a-z0-9_]+',service) or not isinstance(data,dict):raise ValueError('Invalid action')
 r={'type':'call_service','domain':domain,'service':service,'service_data':data}
 if return_response:r['return_response']=True
 return r
def extract_state(msg):
 try:
  d=msg['event']['data'];return d['entity_id'],d.get('new_state')
 except (KeyError,TypeError):return None
class OAuthRequest:
 def __init__(self,base,port):
  self.base=base; self.client_id=f'http://127.0.0.1:{port}/';self.redirect=self.client_id+'callback'
  self.state=secrets.token_urlsafe(32); self.verifier=secrets.token_urlsafe(64)
  challenge=base64.urlsafe_b64encode(hashlib.sha256(self.verifier.encode()).digest()).rstrip(b'=').decode()
  self.url=base+'/auth/authorize?'+urllib.parse.urlencode({'client_id':self.client_id,'redirect_uri':self.redirect,'state':self.state,'code_challenge':challenge,'code_challenge_method':'S256'})
 def accept(self,query):
  d=urllib.parse.parse_qs(query)
  if len(d.get('state',[]))!=1 or not hmac.compare_digest(d['state'][0],self.state):return None
  return d['code'][0] if len(d.get('code',[]))==1 and d['code'][0] else None

class HAClient(QObject):
 state_changed=Signal(str); snapshot=Signal(); connection=Signal(bool,str)
 configs_changed=Signal(); token_result=Signal(object); login_url=Signal(str)
 error=Signal(str)
 def __init__(self,base,parent=None):
  super().__init__(parent);self.base=normalize_url(base);self.dashboard_index={};self.config_errors={};self.states={};self.configs={};self.ready=False;self.authenticated=False
  self.access=None;self.session=None;self.pending={};self.streams={};self.counter=0;self.connecting=False;self.retry_delay=2;self.stopped=False;self.oauth_server=None
  self.ws=QWebSocket(); self.ws.textMessageReceived.connect(self.receive);self.ws.disconnected.connect(self.disconnected);self.ws.errorOccurred.connect(lambda _:self.error.emit('Connection error — retrying'))
  self.ws.sslErrors.connect(lambda _:self.error.emit('TLS verification failed — connection blocked'))
  self.token_result.connect(self.on_token)
  self.retry=QTimer(self);self.retry.setSingleShot(True);self.retry.timeout.connect(self.reconnect)
  self.refresh_timer=QTimer(self);self.refresh_timer.setSingleShot(True);self.refresh_timer.timeout.connect(self.refresh)
  self.ping=QTimer(self);self.ping.setInterval(25000);self.ping.timeout.connect(lambda:self.request({'type':'ping'}) if self.authenticated else None)
 def start(self):
  self.connection.emit(False,'Connecting to Home Assistant…')
  def job():
   try:
    raw=Keyring().get_password(SERVICE,self.base)
    if raw:
     self.session=json.loads(raw);self.exchange(refresh=True)
    else:self.token_result.emit({'login':True})
   except Exception:self.token_result.emit({'login':True,'info':'Secure keyring unavailable or locked. Sign in to continue.'})
  threading.Thread(target=job,daemon=True).start()
 def begin_login(self):
  if self.oauth_server is not None:
   self.error.emit('A sign-in window is already open.');return
  outer=self
  class Callback(BaseHTTPRequestHandler):
   def log_message(self,*args):pass
   def do_GET(self):
    q=urllib.parse.urlsplit(self.path);code=outer.oauth.accept(q.query) if q.path=='/callback' else None
    if not code:
     self.send_response(400);self.end_headers();return
    self.send_response(200);self.send_header('Content-Type','text/html; charset=utf-8');self.send_header('Cache-Control','no-store');self.end_headers();self.wfile.write(b'<!doctype html><title>HAQt</title><h1>Home Assistant authorization received.</h1><p>You can close this tab and return to HAQt.</p>')
    threading.Thread(target=outer.exchange,kwargs={'code':code},daemon=True).start()
    threading.Thread(target=self.server.shutdown,daemon=True).start()
  try:
   srv=HTTPServer(('127.0.0.1',0),Callback);self.oauth_server=srv;self.oauth=OAuthRequest(self.base,srv.server_port)
  except OSError:self.error.emit('Could not open local authentication callback');return
  def run():
   try:srv.serve_forever(poll_interval=.2)
   finally:srv.server_close();self.oauth_server=None
  threading.Thread(target=run,daemon=True).start()
  self.login_url.emit(self.oauth.url);QDesktopServices.openUrl(QUrl(self.oauth.url))
  self.connection.emit(False,'Authorize in your browser; return to HAQt afterward.')
 def exchange(self,refresh=False,code=None):
  try:
   if refresh:
    sess=self.session
    if not sess:return self.token_result.emit({'login':True})
    data={'grant_type':'refresh_token','client_id':sess['client_id'],'refresh_token':sess['refresh_token']}
   else:data={'grant_type':'authorization_code','client_id':self.oauth.client_id,'code':code,'code_verifier':self.oauth.verifier}
   r=requests.post(self.base+'/auth/token',data=data,timeout=12,allow_redirects=False)
   if r.status_code in (400,401,403):
    self.token_result.emit({'login':True,'info':'Authorization expired or was denied; sign in again.'});return
   r.raise_for_status();v=r.json()
   if not isinstance(v.get('access_token'),str):raise ValueError('Invalid token response')
   if not refresh:
    self.session={'client_id':self.oauth.client_id,'refresh_token':v['refresh_token']}
    try:Keyring().set_password(SERVICE,self.base,json.dumps(self.session))
    except Exception:self.error.emit('Sign-in works for this session; secure wallet could not save it.')
   self.token_result.emit({'access':v['access_token'],'expires':v.get('expires_in',1800)})
  except Exception:self.token_result.emit({'failure':True})
 def refresh(self):
  if self.session:threading.Thread(target=self.exchange,kwargs={'refresh':True},daemon=True).start()
 def on_token(self,result):
  if self.stopped:return
  if result.get('login'):
   self.session=None;self.access=None;self.connection.emit(False,result.get('info','Sign in to Home Assistant'));return
  if result.get('failure'):
   self.connection.emit(False,'Could not reach Home Assistant authentication; retrying')
   self.retry.start(10000);return
  self.access=result['access'];self.refresh_timer.start(max(30000,(int(result['expires'])-60)*1000))
  if self.authenticated:return
  self.reconnect()
 def reconnect(self):
  if self.stopped or self.connecting or self.authenticated:return
  if not self.access:
   if self.session:self.refresh()
   return
  self.connecting=True;self.connection.emit(False,'Connecting…')
  self.ws.open(QUrl(self.base.replace('https://','wss://').replace('http://','ws://')+'/api/websocket'))
 def disconnected(self):
  self.connecting=False;self.authenticated=False;self.ready=False;self.ping.stop()
  completions=list(self.pending.values());self.pending.clear();self.streams.clear()
  for fn in completions:
   if fn:fn(None,'Connection closed')
  self.connection.emit(False,'Disconnected — controls disabled')
  if self.access and not self.stopped:self.retry.start(min(30000,self.retry_delay*1000));self.retry_delay=min(30,self.retry_delay*2)
 def send(self,v):self.ws.sendTextMessage(json.dumps(v,separators=(',',':')))
 def request(self,v,callback=None,stream=None):
  if not self.authenticated:
   if callback:callback(None,'Not connected')
   return None
  self.counter+=1;i=self.counter;self.pending[i]=callback
  if stream:self.streams[i]=stream
  self.send(dict(v,id=i));return i
 def unsubscribe(self,i):
  if i is None:return
  self.streams.pop(i,None)
  if self.authenticated:self.request({'type':'unsubscribe_events','subscription':i})
 def receive(self,raw):
  try:m=json.loads(raw)
  except ValueError:return
  kind=m.get('type')
  if kind=='auth_required':
   if self.access:self.send({'type':'auth','access_token':self.access})
   return
  if kind=='auth_invalid':
   self.access=None;self.authenticated=False;self.connecting=False
   if self.session:self.refresh()
   else:self.connection.emit(False,'Sign in to Home Assistant')
   return
  if kind=='auth_ok':
   self.authenticated=True;self.connecting=False;self.retry_delay=2;self.ping.start()
   self.request({'type':'subscribe_events','event_type':'state_changed'},stream=self.state_event)
   self.request({'type':'get_states'},self.initial)
   self.discover_dashboards()
   return
  i=m.get('id')
  if kind=='event' and i in self.streams:self.streams[i](m);return
  if kind=='result' or kind=='pong':
   fn=self.pending.pop(i,None)
   if m.get('success',kind=='pong'):
    if fn:fn(m.get('result'),None)
   else:
    self.streams.pop(i,None)
    if fn:fn(None,str((m.get('error') or {}).get('message','Request failed'))[:300])
 def initial(self,result,error):
  if error or not isinstance(result,list):
   self.error.emit('Could not read current Home Assistant states');return
  self.states={s['entity_id']:s for s in result if isinstance(s,dict) and 'entity_id' in s}
  self.ready=True;self.connection.emit(True,'Connected · native API');self.snapshot.emit()
 def state_event(self,m):
  v=extract_state(m)
  if v is None:return
  eid,record=v
  if record:self.states[eid]=record
  else:self.states.pop(eid,None)
  self.state_changed.emit(eid)
 def discover_dashboards(self):
  self.dashboard_index={'lovelace':{'title':'Overview','url_path':'lovelace'}}
  self.config_errors.clear()
  self.request({'type':'lovelace/config'},lambda res,err:self.config('lovelace',res,err))
  self.request({'type':'lovelace/dashboards/list'},self.dashboard_list)
 def dashboard_list(self,result,error):
  if not isinstance(result,list):return
  for row in result:
   if not isinstance(row,dict):continue
   k=row.get('url_path')
   if not isinstance(k,str) or not re.fullmatch(r'[a-zA-Z0-9_-]+',k) or k=='lovelace':continue
   self.dashboard_index[k]={'title':str(row.get('title') or k),'url_path':k,'show_in_sidebar':row.get('show_in_sidebar',True)}
   self.request({'type':'lovelace/config','url_path':k},lambda res,err,k=k:self.config(k,res,err))
  self.configs_changed.emit()
 def config(self,key,res,error):
  if isinstance(res,dict) and isinstance(res.get('views'),list):
   self.configs[key]=res;self.config_errors.pop(key,None)
  else:self.config_errors[key]=str(error or 'Dashboard configuration is generated by Home Assistant')
  self.configs_changed.emit()
 def resources(self,callback):
  return self.request({'type':'lovelace/resources/list'},callback)

 def call(self,d,s,data,callback=None,return_response=False):
  try:message=service_message(self.ready,d,s,data,return_response)
  except ValueError as e:
   if callback:callback(None,str(e))
   return
  self.request(message,callback)
 def template(self,text,callback):
  def handle(m):
   e=m.get('event',{})
   if isinstance(e,dict) and 'result' in e:callback(str(e.get('result','')))
  return self.request({'type':'render_template','template':text},lambda _,err:callback('Status unavailable: '+err) if err else None,stream=handle)
 def close(self):
  self.stopped=True;self.retry.stop();self.refresh_timer.stop();self.ping.stop();self.ws.close()
  if self.oauth_server:threading.Thread(target=self.oauth_server.shutdown,daemon=True).start()
