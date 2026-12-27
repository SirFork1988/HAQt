import json,os,stat,tempfile,unittest,zipfile
from pathlib import Path
from unittest.mock import patch
from haqt_android.exporter import export_dashboard
from haqt_android.builder import build_apk,validate_manifest,BuildError
from haqt_android.__main__ import main
DOC={"title":"Demo","views":[{"path":"main","title":"Demo controls","cards":[
    {"type":"light","entity":"light.demo","name":"Demo light"},
    {"type":"button","entity":"light.demo","tap_action":{"action":"perform-action","perform_action":"light.turn_on","target":{"entity_id":"light.demo"}}},
    {"type":"button","entity":"light.demo","tap_action":{"action":"perform-action","perform_action":"shell_command.risky","target":{"entity_id":"light.demo"}}},
    {"type":"custom:test","source":"https://private.example.invalid/?token=never-include"},
    {"type":"markdown","content":"password=secret-do-not-export"},
    {"type":"conditional","conditions":[{"condition":"unknown","entity":"light.demo"}],"card":{"type":"light","entity":"light.demo"}}
]}]}
class TestBuilder(unittest.TestCase):
    def test_review_and_filter(self):
        m,r=export_dashboard(DOC,"Demo app","org.example.demo")
        validate_manifest(m)
        self.assertEqual(sum(v for k,v in r["exported_cards"].items() if k!="notice"),3)
        self.assertEqual(r["exported_cards"]["notice"],3)
        self.assertEqual(r["omitted"]["unsupported_custom_card"],1)
        self.assertEqual(r["omitted"]["unsupported_service"],1)
        self.assertEqual(r["omitted"]["unsupported_condition"],1)
        action=r["review_actions"][0]
        self.assertFalse(action["enabled"])
        self.assertNotIn("never-include",json.dumps(m))
        self.assertNotIn("secret-do-not-export",json.dumps(m))
        m2,r2=export_dashboard(DOC,"Demo app","org.example.demo",approved=[action["review_id"]])
        a=m2["dashboards"][0]["views"][0]["cards"][1]["tap_action"]
        self.assertTrue(a["enabled"]);self.assertTrue(a["confirmation"])
        validate_manifest(m2)
    def test_portable_appearance(self):
        m,_=export_dashboard(DOC,"Demo app","org.example.demo",appearance={"primary":"#1266aa","background":"#000022","font_size":15,"radius":7})
        validate_manifest(m)
        self.assertEqual(m["appearance"]["primary"],"#1266aa")
        m["appearance"]["primary"]="url(https://private.invalid)"
        with self.assertRaises(ValueError):validate_manifest(m)
    def test_no_unexpected_fields(self):
        m,_=export_dashboard(DOC,"Demo app","org.example.demo")
        m["server"]="https://private.example.invalid"
        with self.assertRaises(ValueError):validate_manifest(m)
        del m["server"]
        m["dashboards"][0]["views"][0]["cards"][1]["tap_action"]["entities"]=["light.other"]
        with self.assertRaises(ValueError):validate_manifest(m)
    def test_review_and_overwrite_gate(self):
        with tempfile.TemporaryDirectory() as tmp:
            p=Path(tmp);src=p/"in.json";src.write_text(json.dumps(DOC))
            args=["export",str(src),"--name","Demo","--package","org.example.demo","--report",str(p/"r.json"),"--manifest",str(p/"m.json")]
            self.assertEqual(main(args),2)
            self.assertFalse((p/"m.json").exists())
            self.assertEqual(main(args+["--reviewed"]),0)
            self.assertEqual(stat.S_IMODE((p/"m.json").stat().st_mode),0o600)
            self.assertEqual(main(args+["--reviewed"]),2)
    def test_direct_build_mock_and_signing_safety(self):
        with tempfile.TemporaryDirectory() as tmp:
            p=Path(tmp);template=p/"runtime";src=template/"app"/"src"/"main";java=src/"java";java.mkdir(parents=True)
            (src/"AndroidManifest.xml").write_text('<manifest xmlns:android="http://schemas.android.com/apk/res/android"><application><activity android:name="org.example.runtime.MainActivity"/></application></manifest>')
            (java/"MainActivity.java").write_text("class MainActivity {}")
            m,_=export_dashboard(DOC,"Demo app","org.example.demo")
            manifest=p/"manifest.json";manifest.write_text(json.dumps(m));key=p/"key.jks";key.write_bytes(b"fixture");key.chmod(0o600)
            calls=[]
            def fake_runner(args,**kwargs):
                cmd=str(args[0]);args=list(map(str,args));calls.append((args,kwargs))
                self.assertNotIn("fixture-password",args)
                if cmd=="aapt2" and args[1]=="link":
                    output=Path(args[args.index("-o")+1]);assets=Path(args[args.index("-A")+1])
                    with zipfile.ZipFile(output,"w") as z:z.write(assets/"haqt-dashboard.json","assets/haqt-dashboard.json")
                elif cmd=="javac":(Path(args[args.index("-d")+1])/"MainActivity.class").write_bytes(b"fixture")
                elif cmd=="d8":(Path(args[args.index("--output")+1])/"classes.dex").write_bytes(b"dex fixture")
                elif cmd=="zipalign" and "-f" in args:Path(args[-1]).write_bytes(Path(args[-2]).read_bytes())
                elif cmd=="apksigner" and args[1]=="sign":
                    self.assertTrue(kwargs["private"]);self.assertEqual(kwargs["stdin"],"fixture-password\nfixture-password\n")
                    Path(args[args.index("--out")+1]).write_bytes(Path(args[-1]).read_bytes())
            tools={k:k for k in ("sdk","jdk","java","javac","zipalign","apksigner","aapt2","d8","android_jar")}
            with patch("haqt_android.builder.build_tools",return_value=tools):
                out=build_apk(manifest,template,p/"demo.apk",key,"demo","fixture-password",runner=fake_runner)
                self.assertEqual(stat.S_IMODE(out.stat().st_mode),0o600)
                self.assertIn("classes.dex",zipfile.ZipFile(out).namelist())
                self.assertFalse((src/"assets").exists())
                with self.assertRaises(BuildError):build_apk(manifest,template,out,key,"demo","fixture-password",runner=fake_runner)
                def fail(*_,**__):raise BuildError("mock failure")
                with self.assertRaises(BuildError):build_apk(manifest,template,p/"failed.apk",key,"demo","fixture-password",runner=fail)
                self.assertFalse((p/"failed.apk").exists())
if __name__=="__main__":unittest.main()
