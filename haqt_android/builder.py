"""Offline-by-default local Android build, alignment, and private signing."""
import json,os,shutil,subprocess,tempfile,re,stat,zipfile,xml.etree.ElementTree as ET
from pathlib import Path
from .exporter import package_name,literal_label,entity,CARD_TYPES,FEATURE_TYPES,SERVICES,digest,load_document,portable_appearance,portable_lighting_adapter,dashboard_light_entities,validate_adapter_targets,portable_roku_adapter,validate_roku_targets,portable_status_lookups,status_row,direct_script
class BuildError(RuntimeError):pass
def command(name):
    return shutil.which(name)
def build_tools(sdk=None,jdk=None):
    raw=sdk or os.environ.get("ANDROID_SDK_ROOT") or os.environ.get("ANDROID_HOME")
    root=Path(raw).expanduser() if raw else Path.home()/"Android"/"Sdk"
    tools=root/"build-tools"
    versions=[]
    if tools.is_dir():
        for d in tools.iterdir():
            if d.is_dir() and re.fullmatch(r'\d+(?:\.\d+){1,3}',d.name):
                versions.append((tuple(map(int,d.name.split("."))),d))
    bt=next((p for _,p in sorted(versions,reverse=True) if all((p/x).is_file() and os.access(p/x,os.X_OK) for x in ("zipalign","apksigner","aapt2","d8"))),None)
    jdk_root=Path(jdk or os.environ.get("JAVA_HOME","")).expanduser() if jdk or os.environ.get("JAVA_HOME") else None
    def jtool(x):
        if jdk_root:
            p=jdk_root/"bin"/x
            return str(p) if p.is_file() and os.access(p,os.X_OK) else None
        return command(x)
    androidjar=root/"platforms"/"android-35"/"android.jar"
    result={"sdk":str(root) if root.is_dir() else None,"jdk":str(jdk_root) if jdk_root and jdk_root.is_dir() else None,
            "android_jar":str(androidjar) if androidjar.is_file() else None,
            "java":jtool("java"),"javac":jtool("javac"),"keytool":jtool("keytool"),"gradle":command("gradle")}
    for x in ("zipalign","apksigner","aapt2","d8"):result[x]=str(bt/x) if bt else command(x)
    lambda_stubs=bt/"core-lambda-stubs.jar" if bt else None
    result["lambda_stubs"]=str(lambda_stubs) if lambda_stubs and lambda_stubs.is_file() else None
    return result

def validate_manifest(m):
    """Check output manifest again before packaging; reject unknown/dynamic fields."""
    if not isinstance(m,dict) or set(m)-{"appearance","lighting_adapter","roku_adapter","status_lookups"}!={"schema","app","capabilities","dashboards","compatibility"} or m.get("schema")!=1:raise ValueError("Unsupported manifest schema")
    if "appearance" in m and portable_appearance(m["appearance"])!=m["appearance"]:raise ValueError("Invalid portable appearance")
    if "status_lookups" in m:portable_status_lookups(m["status_lookups"])
    app=m["app"]
    if not isinstance(app,dict) or set(app)-{"default_mobile_theme"}!={"package","name"} or not literal_label(app["name"],80):raise ValueError("Invalid app metadata")
    package_name(app["package"])
    if "default_mobile_theme" in app and (not isinstance(app["default_mobile_theme"],str) or not re.fullmatch(r"[a-z0-9][a-z0-9-]{0,63}",app["default_mobile_theme"])):raise ValueError("Invalid default mobile theme")
    if not isinstance(m["capabilities"],dict) or set(m["capabilities"])!={"music_assistant"} or type(m["capabilities"]["music_assistant"]) is not bool:raise ValueError("Invalid capabilities")
    if not isinstance(m["compatibility"],dict) or set(m["compatibility"])!={"exported_cards","omitted"}:raise ValueError("Invalid compatibility report")
    for v in m["compatibility"].values():
        if not isinstance(v,dict) or any(not re.fullmatch(r'[a-z0-9_-]+',str(k)) or type(n) is not int or n<0 for k,n in v.items()):raise ValueError("Invalid compatibility totals")
    from .exporter import Translator,ID,SAFE_ICON,scalar
    t=Translator()
    def action(a):
        if not isinstance(a,dict):raise ValueError("Invalid action")
        if a.get("kind") in ("default","none","toggle","details"):
            if set(a)!={"kind"}:raise ValueError("Unexpected action fields")
            return
        if a.get('kind') in ('script-args','script-form','assist','web-page','home-tool'):
            from .assistant import verify
            if not verify(a):raise ValueError('Unreviewable assistant action')
            return
        if a.get('kind')=='script':
            if set(a)!={'kind','service','confirmation','review_id','enabled'} or not direct_script(a.get('service')) or a['confirmation'] is not True or type(a['enabled']) is not bool or digest({'kind':'script','service':a['service'],'confirmation':True})!=a['review_id']:raise ValueError('Unreviewable script action')
            return
        if a.get('kind')=='navigate':
            if set(a)!={'kind','dashboard','view','section'}:raise ValueError('Invalid navigation action')
            ident(a['dashboard']);ident(a['view'])
            if a['section']:ident(a['section'])
            return
        if set(a)!={"kind","service","entities","confirmation","review_id","enabled"} or a.get("kind")!="service" or a.get("service") not in SERVICES or a.get("confirmation") is not True or type(a.get("enabled")) is not bool:raise ValueError("Unreviewable service action")
        rebuilt=t.action({"action":"perform-action","perform_action":a["service"],"target":{"entity_id":a["entities"]}})
        if not rebuilt or rebuilt["review_id"]!=a["review_id"]:raise ValueError("Action review ID mismatch")
    def ident(s):
        if not isinstance(s,str) or not ID.fullmatch(s):raise ValueError("Invalid dashboard identifier")
    count=0
    def card(c,depth=0):
        nonlocal count;count+=1
        if depth>12 or count>2000:raise ValueError("Manifest too large")
        if not isinstance(c,dict) or c.get("type") not in CARD_TYPES:raise ValueError("Unsupported card")
        if c['type']=='assistant-insights':
            from .assistant import verify
            if not verify(c):raise ValueError('Unreviewable assistant snapshot')
            return
        allowed={"type","title","name","heading","entity","icon","show_name","show_state","show_icon","show_header_toggle","square","min","max","columns","tap_action","entities","features","conditions","card","cards","section_id"}
        if set(c)-allowed:raise ValueError("Unexpected card fields")
        if c['type']=='status' and (set(c)!={'type','name','entities'} or not isinstance(c['entities'],list) or not 1<=len(c['entities'])<=96):raise ValueError('Invalid status card')
        if c['type']=='notice' and set(c)-{'type','name','heading'}:raise ValueError('Invalid notice')
        if "section_id" in c:
            if c['type']!='vertical-stack':raise ValueError('Section ID requires a stack')
            ident(c['section_id'])
        for k in ("title","name","heading"):
            if k in c and literal_label(c[k]) is None:raise ValueError("Unsafe label")
        if "entity" in c and not entity(c["entity"]):raise ValueError("Invalid entity")
        if "icon" in c and not (isinstance(c["icon"],str) and SAFE_ICON.fullmatch(c["icon"])):raise ValueError("Invalid icon")
        for k in ("show_name","show_state","show_icon","show_header_toggle","square"):
            if k in c and type(c[k]) is not bool:raise ValueError("Invalid card boolean")
        for k in ("min","max","columns"):
            if k in c and scalar(c[k]) is None:raise ValueError("Invalid card number")
        if "tap_action" in c:action(c["tap_action"])
        if "entities" in c:
            if not isinstance(c["entities"],list) or len(c["entities"])>300:raise ValueError("Invalid entity rows")
            for r in c["entities"]:
                if c['type']=='status':
                    if status_row(r)!=r or ('lookup' in r and r['lookup'] not in m.get('status_lookups',{})):raise ValueError('Invalid read-only status row')
                    continue
                if not isinstance(r,dict) or set(r)-{"entity","name","tap_action"} or not entity(r.get("entity")):raise ValueError("Invalid entity row")
                if "name" in r and literal_label(r["name"]) is None:raise ValueError("Unsafe label")
                if "tap_action" in r:action(r["tap_action"])
        if "features" in c:
            if not isinstance(c["features"],list) or any(not isinstance(f,dict) or set(f)!={"type"} or f["type"] not in FEATURE_TYPES for f in c["features"]):raise ValueError("Unexpected feature")
        if "conditions" in c:
            if not isinstance(c["conditions"],list) or not c["conditions"] or any(t.condition(x)!=x for x in c["conditions"]):raise ValueError("Unexpected condition")
        if "card" in c:card(c["card"],depth+1)
        if "cards" in c:
            if not isinstance(c["cards"],list):raise ValueError("Unexpected nested cards")
            for child in c["cards"]:card(child,depth+1)
    if not isinstance(m["dashboards"],list) or not m["dashboards"] or len(m["dashboards"])>64:raise ValueError("No valid dashboards")
    for d in m["dashboards"]:
        if not isinstance(d,dict) or set(d)!={"id","title","views"} or literal_label(d["title"]) is None or not isinstance(d["views"],list):raise ValueError("Invalid dashboard")
        ident(d["id"])
        for v in d["views"]:
            if not isinstance(v,dict) or set(v)!={"id","title","cards"} or literal_label(v["title"]) is None or not isinstance(v["cards"],list):raise ValueError("Invalid view")
            ident(v["id"])
            for c in v["cards"]:card(c)
    if "lighting_adapter" in m:
        adapter=portable_lighting_adapter(m["lighting_adapter"])
        if adapter!=m["lighting_adapter"]:raise ValueError("Invalid reviewed lighting adapter targets")
        validate_adapter_targets(adapter,m["dashboards"])
    if "roku_adapter" in m:
        adapter=portable_roku_adapter(m["roku_adapter"])
        if adapter!=m["roku_adapter"]:raise ValueError("Invalid reviewed Roku adapter targets")
        validate_roku_targets(adapter,m["dashboards"])
    if not count:raise ValueError("No compatible cards")
    return m
def run(args,*,cwd=None,env=None,stdin=None,private=False,timeout=1800):
    try:
        proc=subprocess.run([str(x) for x in args],cwd=cwd,env=env,input=stdin,text=True,check=False,
                            stdout=subprocess.DEVNULL if private else None,stderr=subprocess.DEVNULL if private else None,timeout=timeout)
    except (OSError,subprocess.TimeoutExpired) as exc:raise BuildError("Local build command unavailable or timed out") from exc
    if proc.returncode:raise BuildError(f"Local {'signing/verification' if private else 'build'} command failed (exit {proc.returncode})")
def private_output(path,data):
    path=Path(path);path.parent.mkdir(parents=True,exist_ok=True)
    # Never overwrite a user's previous personal APK or manifest.
    fd=os.open(path,os.O_WRONLY|os.O_CREAT|os.O_EXCL|getattr(os,"O_NOFOLLOW",0),0o600)
    try:
        with os.fdopen(fd,"wb") as out:out.write(data)
    except BaseException:
        path.unlink(missing_ok=True);raise
    return path
def _template_copy(src,dst):
    src=Path(src)
    if not src.is_dir():raise BuildError("Choose an existing trusted Android runtime project")
    def ignore(directory,names):
        skipped=[]
        for n in names:
            p=Path(directory)/n
            if p.is_symlink():raise BuildError("Runtime template contains a symlink; provide a trusted self-contained copy")
            low=n.lower()
            if low in {".git",".gradle","build","local.properties",".env","keystore.properties","haqt-dashboard.json"} or low.endswith((".jks",".keystore",".apk",".aab",".env",".p12",".pem",".key")):
                skipped.append(n)
        return skipped
    shutil.copytree(src,dst,ignore=ignore)
ANDROID_NS="http://schemas.android.com/apk/res/android"
def direct_unsigned(work,manifest,tools,env,runner):
    work=Path(work)
    main=next((x for x in (work/"app"/"src"/"main",work/"src"/"main") if (x/"AndroidManifest.xml").is_file()),None)
    if main is None:raise BuildError("Runtime template must have app/src/main or src/main with AndroidManifest.xml")
    raw=(main/"AndroidManifest.xml").read_bytes()
    if len(raw)>1000000 or b"<!DOCTYPE" in raw.upper():raise BuildError("Invalid runtime Android manifest")
    root=ET.fromstring(raw)
    if root.tag!="manifest":raise BuildError("Expected a native Android manifest")
    root.set("package",manifest["app"]["package"])
    app=root.find("application")
    if app is None:raise BuildError("Runtime manifest needs an application")
    app.set("{"+ANDROID_NS+"}label",manifest["app"]["name"])
    for activity in app.findall("activity"):
        name=activity.attrib.get("{"+ANDROID_NS+"}name","")
        if "." not in name or name.startswith("."):raise BuildError("Runtime activity name must be fully qualified")
    ET.register_namespace("android",ANDROID_NS)
    generated=work/".haqt-output";generated.mkdir()
    xml=generated/"AndroidManifest.xml";ET.ElementTree(root).write(xml,encoding="utf-8",xml_declaration=True)
    assets=main/"assets";assets.mkdir(exist_ok=True)
    private_output(assets/"haqt-dashboard.json",json.dumps(manifest,ensure_ascii=True,sort_keys=True).encode())
    res=main/"res";compiled=generated/"resources.zip";rjava=generated/"generated-java";rjava.mkdir()
    if res.is_dir() and any(x.is_file() for x in res.rglob("*")):
        runner([tools["aapt2"],"compile","--dir",res,"-o",compiled],env=env,cwd=work)
    apk=generated/"base.apk"
    link=[tools["aapt2"],"link","-I",tools["android_jar"],"--manifest",xml,"--java",rjava,"-A",assets,
          "-o",apk,"--min-sdk-version","26","--target-sdk-version","35"]
    if compiled.exists():link+=["-R",compiled]
    runner(link,env=env,cwd=work)
    classes=generated/"classes";classes.mkdir()
    code=list((main/"java").rglob("*.java"))+list(rjava.rglob("*.java"))
    if not code:raise BuildError("Runtime template has no Java source")
    boot=os.pathsep.join(x for x in (tools.get("lambda_stubs"),tools["android_jar"]) if x)
    runner([tools["javac"],"-encoding","UTF-8","-source","8","-target","8","-bootclasspath",boot,"-d",classes]+code,env=env,cwd=work)
    classfiles=list(classes.rglob("*.class"))
    if not classfiles:raise BuildError("Java compilation produced no classes")
    dex=generated/"dex";dex.mkdir()
    runner([tools["d8"],"--lib",tools["android_jar"],"--min-api","26","--output",dex]+classfiles,env=env,cwd=work)
    dexfiles=sorted(dex.glob("classes*.dex"))
    if not dexfiles:raise BuildError("D8 produced no classes")
    with zipfile.ZipFile(apk,"a",compression=zipfile.ZIP_STORED) as out:
        for f in dexfiles:out.write(f,f.name)
    return apk
def build_apk(manifest_path,template,out,keystore,alias,store_password,key_password=None,allow_downloads=False,runner=run,sdk=None,jdk=None,method="direct",sendspin_source=None):
    manifest=validate_manifest(load_document(manifest_path))
    sendspin_path=None
    if sendspin_source is not None:
        if method!="gradle":raise BuildError("Sendspin source requires the Gradle build method")
        sendspin_path=Path(sendspin_source).expanduser().resolve()
        try:
            actual=subprocess.run(["git","-C",str(sendspin_path),"rev-parse","HEAD"],capture_output=True,text=True,check=True,timeout=15).stdout.strip()
            dirty=subprocess.run(["git","-C",str(sendspin_path),"status","--porcelain","--untracked-files=no"],capture_output=True,text=True,check=True,timeout=15).stdout.strip()
        except (OSError,subprocess.SubprocessError) as exc:raise BuildError("Unable to verify the local Sendspin source revision") from exc
        if actual!="b490f94a9e167da1a6ca12724cf0bfd55785a8f0" or dirty:raise BuildError("Use the clean official Sendspin source at the pinned revision")
        if not (sendspin_path/"sendspin-kmp"/"build.gradle.kts").is_file():raise BuildError("Pinned SDK checkout does not contain sendspin-kmp")
    elif method=="gradle":raise BuildError("Gradle local playback requires --sendspin-source pointing to the verified SDK checkout")
    tools=build_tools(sdk,jdk);required=("sdk","java","zipalign","apksigner")+(("android_jar","javac","aapt2","d8") if method=="direct" else ())
    missing=[k for k in required if not tools[k]]
    if missing:raise BuildError("Missing Android prerequisites: "+", ".join(missing))
    out=Path(out).expanduser()
    if out.suffix.lower()!=".apk" or out.exists() or out.is_symlink():raise BuildError("Choose a new .apk output path")
    keystore=Path(keystore).expanduser().resolve()
    if not keystore.is_file():raise BuildError("Provide your own local signing keystore")
    if os.name=="posix" and (keystore.stat().st_uid!=os.getuid() or keystore.stat().st_mode&0o077):raise BuildError("Signing keystore must be owned by this user and have private permissions (0600)")
    if not re.fullmatch(r'[A-Za-z0-9_.-]{1,80}',alias):raise BuildError("Invalid key alias")
    if not store_password or any(c in store_password for c in "\r\n") or (key_password is not None and any(c in key_password for c in "\r\n")):raise BuildError("Invalid signing password")
    with tempfile.TemporaryDirectory(prefix="haqt-android-") as temp:
        work=Path(temp)/"runtime";_template_copy(template,work)
        env=os.environ.copy();env["ANDROID_HOME"]=tools["sdk"];env["ANDROID_SDK_ROOT"]=tools["sdk"]
        if tools["jdk"]:env["JAVA_HOME"]=tools["jdk"];env["PATH"]=str(Path(tools["jdk"])/"bin")+os.pathsep+env.get("PATH","")
        if method=="direct":
            unsigned=direct_unsigned(work,manifest,tools,env,runner)
        elif method=="gradle":
            assets=work/"app"/"src"/"main"/"assets";assets.mkdir(parents=True,exist_ok=True)
            private_output(assets/"haqt-dashboard.json",json.dumps(manifest,ensure_ascii=True,sort_keys=True).encode())
            wrapper=work/"gradlew"
            if wrapper.is_file():gradle=[str(wrapper)] if os.access(wrapper,os.X_OK) else ["/bin/sh",str(wrapper)]
            elif tools["gradle"]:gradle=[tools["gradle"]]
            else:raise BuildError("Runtime has no Gradle wrapper and Gradle is not installed")
            runner(gradle+["--no-daemon"]+([] if allow_downloads else ["--offline"])+[":app:assembleRelease",
                "-PhaqtApplicationId="+manifest["app"]["package"],"-PhaqtAppName="+manifest["app"]["name"],"-PsendspinSource="+str(sendspin_path),"-PhaqtVersionCode=17"],cwd=work,env=env)
            unsigned=work/"app"/"build"/"outputs"/"apk"/"release"/"app-release-unsigned.apk"
        else:raise BuildError("Unknown build method")
        if not unsigned.is_file() or unsigned.is_symlink():raise BuildError("Unsigned release APK was not produced")
        aligned=Path(temp)/"aligned.apk";signed=Path(temp)/"signed.apk"
        runner([tools["zipalign"],"-P","16","-f","4",unsigned,aligned],env=env)
        # Android apksigner reads passwords from stdin lines, never from argv or shell history.
        sign_args=[tools["apksigner"],"sign","--ks",keystore,"--ks-key-alias",alias,"--ks-pass","stdin","--key-pass","stdin","--out",signed,aligned]
        runner(sign_args,env=env,stdin=store_password+"\n"+(key_password if key_password is not None else store_password)+"\n",private=True,timeout=120)
        runner([tools["apksigner"],"verify","--verbose",signed],env=env,private=True,timeout=120)
        runner([tools["zipalign"],"-c","-P","16","4",signed],env=env,private=True,timeout=120)
        if not signed.is_file() or signed.is_symlink():raise BuildError("Signed output not produced")
        private_output(out,signed.read_bytes())
    return out
