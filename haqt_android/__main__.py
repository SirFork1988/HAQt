"""Local-only command line: inspect, export, doctor, keygen, build."""
import argparse,getpass,json,os,sys,subprocess,re
from pathlib import Path
from .exporter import export_dashboard,load_document
from .builder import build_tools,build_apk,private_output,BuildError,validate_manifest
def json_bytes(value):return (json.dumps(value,indent=2,ensure_ascii=True,sort_keys=True)+"\n").encode()
def approvals(path):
    if not path:return []
    body=load_document(path)
    if not isinstance(body,list) or len(body)>2000 or not all(isinstance(x,str) and re.fullmatch(r"[0-9a-f]{64}",x) for x in body):
        raise ValueError("Approval file must be a JSON array of reviewed action IDs")
    return body
def keygen(args):
    tools=build_tools(jdk=args.jdk)
    if not tools["keytool"]:raise BuildError("JDK keytool unavailable")
    output=Path(args.keystore).expanduser()
    if output.exists() or output.is_symlink():raise BuildError("Choose a new keystore path")
    if not re.fullmatch(r"[A-Za-z0-9_.-]{1,80}",args.alias):raise BuildError("Invalid key alias")
    output.parent.mkdir(mode=0o700,parents=True,exist_ok=True)
    # Java keytool prompts interactively; do not send passwords in command arguments.
    old=os.umask(0o077)
    try:
        result=subprocess.run([tools["keytool"],"-genkeypair","-keystore",str(output),"-storetype","PKCS12",
                               "-alias",args.alias,"-keyalg","RSA","-keysize","3072","-validity","10000",
                               "-dname","CN=HAQt Personal APK"])
        if result.returncode:
            output.unlink(missing_ok=True);raise BuildError("Signing key generation failed")
        output.chmod(0o600)
    finally:os.umask(old)
    print("Personal signing key created locally. Keep a private backup for future updates.")
def parser():
    p=argparse.ArgumentParser(prog="haqt-android",description="Local private Android APK builder for reviewed HAQt dashboard JSON.")
    sub=p.add_subparsers(dest="command",required=True)
    for cmd in ("inspect","export"):
        a=sub.add_parser(cmd)
        a.add_argument("dashboard");a.add_argument("--name",required=True);a.add_argument("--package",required=True)
        a.add_argument("--music-assistant",action="store_true");a.add_argument("--appearance",help="Optional portable palette JSON")
        a.add_argument("--report",required=True);a.add_argument("--lighting-adapter",help="Optional explicitly reviewed static-light script contract JSON");a.add_argument("--roku-adapter",help="Optional reviewed Roku remote contract JSON")
        if cmd=="export":
            a.add_argument("--manifest",required=True);a.add_argument("--approved-actions")
            a.add_argument("--reviewed",action="store_true",help="Confirm desktop dashboard and compatibility report were reviewed")
    for cmd in ("doctor","build"):
        a=sub.add_parser(cmd);a.add_argument("--sdk");a.add_argument("--jdk")
        if cmd=="build":
            a.add_argument("--manifest",required=True);a.add_argument("--template",required=True);a.add_argument("--output",required=True)
            a.add_argument("--keystore",required=True);a.add_argument("--alias",default="haqt");a.add_argument("--separate-key-password",action="store_true")
            a.add_argument("--method",choices=("direct","gradle"),default="direct")
            a.add_argument("--allow-downloads",action="store_true",help="Only affects optional Gradle mode");a.add_argument("--sendspin-source",help="Pinned official SDK source checkout for optional local playback")
    a=sub.add_parser("keygen");a.add_argument("--jdk");a.add_argument("--keystore",required=True);a.add_argument("--alias",default="haqt")
    return p
def main(argv=None):
    args=parser().parse_args(argv)
    try:
        if args.command=="doctor":
            tools=build_tools(args.sdk,args.jdk);print(json.dumps({k:bool(v) for k,v in tools.items()},indent=2))
            return 0 if all(tools[k] for k in ("sdk","java","javac","android_jar","aapt2","d8","zipalign","apksigner")) else 1
        if args.command in ("inspect","export"):
            if args.command=="export" and not args.reviewed:raise ValueError("Review the compatibility report first, then use --reviewed")
            doc=load_document(args.dashboard)
            manifest,report=export_dashboard(doc,args.name,args.package,args.music_assistant,approvals(getattr(args,"approved_actions",None)),appearance=load_document(args.appearance) if args.appearance else None,lighting_adapter=load_document(args.lighting_adapter) if args.lighting_adapter else None,roku_adapter=load_document(args.roku_adapter) if args.roku_adapter else None)
            if args.command=="export":
                validate_manifest(manifest)
                m=Path(args.manifest);r=Path(args.report)
                if m.resolve()==r.resolve() or m.exists() or r.exists() or m.is_symlink() or r.is_symlink():raise ValueError("Choose new distinct manifest/report paths")
                private_output(r,json_bytes(report))
                try:private_output(m,json_bytes(manifest))
                except BaseException:r.unlink(missing_ok=True);raise
            else:private_output(args.report,json_bytes(report))
            print("Compatible cards:",sum(report["exported_cards"].values()),"; omitted items:",sum(report["omitted"].values()),
                  "; explicit actions requiring review:",sum(not x["enabled"] for x in report["review_actions"]))
            return 0
        if args.command=="keygen":keygen(args);return 0
        if args.command=="build":
            # Refuse noninteractive use of passwords (no CLI switch or environment secret).
            if not sys.stdin.isatty():raise BuildError("Signing requires an interactive terminal for private password entry")
            store=getpass.getpass("Keystore password: ")
            key=getpass.getpass("Key password: ") if args.separate_key_password else None
            build_apk(args.manifest,args.template,args.output,args.keystore,args.alias,store,key,args.allow_downloads,
                      sdk=args.sdk,jdk=args.jdk,method=args.method,sendspin_source=args.sendspin_source)
            print("APK built, aligned, signed and verified locally.")
            return 0
    except (BuildError,ValueError,TypeError,KeyError,OSError,subprocess.SubprocessError) as exc:
        # Errors from untrusted JSON or filesystem details may contain private data;
        # only render short messages generated by our validators/build steps.
        msg=str(exc) if isinstance(exc,BuildError) else str(exc) if type(exc)==ValueError and not isinstance(exc,json.JSONDecodeError) else "Invalid input or local file could not be processed."
        print("Error:",msg,file=sys.stderr);return 2
if __name__=="__main__":raise SystemExit(main())
