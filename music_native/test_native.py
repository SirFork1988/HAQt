import os
os.environ.setdefault("QT_QPA_PLATFORM","offscreen")
import json,unittest,tempfile,stat
from PySide6.QtCore import QObject,Signal
from PySide6.QtWidgets import QApplication
from .ma_api import *
class FakeSocket(QObject):
    connected=Signal();disconnected=Signal();textMessageReceived=Signal(str);errorOccurred=Signal(object)
    def __init__(self):super().__init__();self.sent=[]
    def sendTextMessage(self,s):self.sent.append(json.loads(s))
    def open(self,url): self.url=url
    def close(self):self.disconnected.emit()
class TestMA(unittest.TestCase):
    @classmethod
    def setUpClass(cls):cls.app=QApplication.instance() or QApplication([])
    def test_read_commands(self):
        self.assertEqual(library_query("Playlists","Rush",100),("music/playlists/library_items",{"limit":100,"offset":100,"search":"Rush"}))
        self.assertEqual(library_query("Tracks",favorites=True)[1]["favorite"],True)
        self.assertEqual(collection_query({"media_type":"playlist","item_id":"12","provider":"library"})[0],"music/playlists/playlist_tracks")
    def test_action_payloads(self):
        self.assertEqual(player_call("id","volume_set",volume_level=42),("players/cmd/volume_set",{"player_id":"id","volume_level":42}))
        self.assertEqual(play_call("id","library://playlist/7","replace",True)[1]["shuffle"],True)
        self.assertEqual(queue_call("id","shuffle",shuffle_enabled=False)[1]["shuffle_enabled"],False)
        with self.assertRaises(ValueError):play_call("","test","replace")
    def test_grouped_player(self):
        q={"group":{"queue_id":"group"},"bed":{"queue_id":"bed"}}
        self.assertEqual(queue_for({"player_id":"bed","active_source":"group"},q)["queue_id"],"group")
    def test_tls(self):
        self.assertEqual(ws_url("https://music.example.invalid:443"),"wss://music.example.invalid:443/ws")
        for url in ["http://x","https://user:pw@x","https://x?foo=bar"]:
            with self.assertRaises(ValueError):ws_url(url)
    def test_auth_gate_and_result(self):
        s=FakeSocket();client=Api(socket=s,token="",server="https://music.example.invalid")
        client.connected=True; r=[]
        client.call("players/all",done=r.append)
        self.assertEqual(s.sent,[])
        client.authenticated=True
        client.call("players/all",done=r.append)
        mid=s.sent[0]["message_id"];self.assertEqual(s.sent[0]["command"],"players/all")
        client._message(json.dumps({"message_id":mid,"result":[{"name":"Demo player"}]}))
        self.assertEqual(r,[[{"name":"Demo player"}]])
        self.assertEqual(client.pending,{})
        client.close()
    def test_image_policy(self):
        self.assertIsNone(image_proxy({"image":{"path":"https://other.example.invalid/token"}},"https://music.example.invalid"))
        self.assertTrue(image_proxy({"image":{"proxy_id":"0"*64}},"https://music.example.invalid").startswith("https://music.example.invalid"))
    def test_private_endpoint_settings(self):
        class FakeOSWallet:
            def __init__(self):self.values={}
            def get_password(self,s,u):return self.values.get((s,u))
            def set_password(self,s,u,p):self.values[(s,u)]=p
            def delete_password(self,s,u):self.values.pop((s,u),None)
        with tempfile.TemporaryDirectory() as root:
            directory=Path(root)/"music"
            wallet=FakeOSWallet();store=SecretStore(backend=wallet)
            cfg=Settings(directory,secret_store=store)
            a="https://music.example.invalid:443";b="https://second.example.invalid"
            self.assertIsNone(cfg.server())
            cfg.change_server(a);cfg.save_token(a,"mock-session-token")
            cfg.save_player(a,"mock-player")
            self.assertEqual(Settings(directory,secret_store=store).server(),a)
            self.assertEqual(cfg.load_token(a),"mock-session-token")
            self.assertIsNone(cfg.load_token(b))
            self.assertEqual(cfg.player(a),"mock-player")
            self.assertEqual(cfg.player(b),"")
            self.assertEqual(stat.S_IMODE(cfg.path.stat().st_mode),0o600)
            self.assertEqual(stat.S_IMODE(directory.stat().st_mode),0o700)
            self.assertEqual(list(directory.iterdir()),[cfg.path])
            self.assertNotIn("mock-session-token",cfg.path.read_text())
            cfg.forget_token(a);self.assertIsNone(cfg.load_token(a))
            store.backend=None
            self.assertIsNone(cfg.load_token(a))
            with self.assertRaises(OSError):cfg.save_token(a,"mock-session-token")
            self.assertEqual(list(directory.iterdir()),[cfg.path])
    def test_no_default_endpoint(self):
        with tempfile.TemporaryDirectory() as root:
            sock=FakeSocket();client=Api(socket=sock,token="",config_dir=root)
            setup=[];client.setup_needed.connect(lambda:setup.append(True))
            client.connect()
            self.assertEqual(setup,[True])
            self.assertEqual(sock.sent,[])
            self.assertFalse(hasattr(sock,"url"))
            client.close()
    def test_time(self):
        self.assertEqual(time_fmt(3661),"1:01:01")
if __name__=="__main__":unittest.main()
