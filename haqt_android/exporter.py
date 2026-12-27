"""Bounded, non-executing translation of reviewed HAQt/Lovelace configurations."""
import hashlib,json,re,math
from collections import Counter
from . import SCHEMA_VERSION
MAX_INPUT=4_000_000
MAX_NODES=2000
MAX_DEPTH=12
ENTITY=re.compile(r'^[a-z0-9_]+\.[a-z0-9_]+$')
ID=re.compile(r'^[a-zA-Z0-9][a-zA-Z0-9_.-]{0,127}$')
PACKAGE=re.compile(r'^[a-zA-Z][a-zA-Z0-9_]*(?:\.[a-zA-Z][a-zA-Z0-9_]*){1,8}$')
SAFE_ICON=re.compile(r'^mdi:[a-z0-9-]{1,80}$')
SENSITIVE=re.compile(r'(?i)(://|\b(?:bearer|password|api[_ -]?key|access[_ -]?token|secret)\b|eyJ[a-zA-Z0-9_-]{20,}\.)')
# v1 baseline intentionally narrower than desktop. Runtime-specific compatibility must be explicit.
CARD_TYPES=frozenset({'button','tile','entity','entities','sensor','gauge','glance','light','media-control','heading','grid','vertical-stack','horizontal-stack','conditional','thermostat','empty','notice','status','assistant-insights'})
FEATURE_TYPES=frozenset({'light-brightness','light-color-temp','select-options','toggle','cover-open-close'})
# Conservative service allowlist; no unrestricted script, shell, URL, automation, lock, alarm, or custom service.
SERVICES=frozenset({'light.turn_on','light.turn_off','light.toggle','switch.turn_on','switch.turn_off','switch.toggle',
                    'input_boolean.turn_on','input_boolean.turn_off','input_boolean.toggle',
                    'media_player.media_play_pause','media_player.media_play','media_player.media_pause','media_player.media_next_track','media_player.media_previous_track','media_player.media_stop'})
def literal_label(value,limit=160):
    if not isinstance(value,str) or len(value)>limit or any(ord(c)<32 for c in value) or SENSITIVE.search(value):
        return None
    return value
SAFE_ATTR=frozenset({'effect','brightness','rgb_color','color_temp_kelvin','color_mode','timestamp','valid','renderer_available','control_session','rendered_fixtures','recipe_ids','selected_scene_ids','selected_scene_labels','scene_labels','fixtures','scenes','sessions','turns','effects','lan','scene','updated','light_on','kelvin','color','r','g','b','source','media_title','media_artist','volume_level','unit_of_measurement'})
def direct_script(value):
    return entity(value) and value.startswith('script.') and value.split('.',1)[1] not in {'turn_on','turn_off','toggle','reload'}
def status_path(value):
    return value if isinstance(value,list) and 1<=len(value)<=3 and all(isinstance(x,str) and (x in SAFE_ATTR or re.fullmatch(r'[0-9]{1,3}',x)) for x in value) else None
def status_row(r):
    if not isinstance(r,dict) or set(r)-{'entity','name','attribute','freshness','membership','lookup'} or not entity(r.get('entity')) or not literal_label(r.get('name')):return None
    out={'entity':r['entity'],'name':r['name']}
    if 'attribute' in r:
        if not status_path(r['attribute']):return None
        out['attribute']=r['attribute']
    if 'freshness' in r:
        f=r['freshness']
        if not isinstance(f,dict) or set(f)!={'attribute','seconds'} or not status_path(f['attribute']) or type(f['seconds']) is not int or not 1<=f['seconds']<=120:return None
        out['freshness']=f
    if 'membership' in r:
        m=r['membership']
        if not isinstance(m,dict) or set(m)!={'attribute','index'} or not status_path(m['attribute']) or type(m['index']) is not int or not 0<=m['index']<=299:return None
        out['membership']=m
    if 'lookup' in r:
        if not isinstance(r['lookup'],str) or not ID.fullmatch(r['lookup']):return None
        out['lookup']=r['lookup']
    return out
def portable_status_lookups(value):
    if not isinstance(value,dict) or len(value)>16:raise ValueError('Invalid status lookup table')
    for key,items in value.items():
        if not isinstance(key,str) or not ID.fullmatch(key) or not isinstance(items,dict) or len(items)>10000 or any(not isinstance(k,str) or not re.fullmatch(r"[A-Za-z0-9][A-Za-z0-9_.:-]{0,127}",k) or not literal_label(v) for k,v in items.items()):raise ValueError('Invalid literal status lookup')
    return value
def entity(value):return value if isinstance(value,str) and len(value)<=160 and ENTITY.fullmatch(value) else None
def safe_id(value,fallback):return value if isinstance(value,str) and ID.fullmatch(value) and not SENSITIVE.search(value) else fallback
def scalar(value):
    if isinstance(value,bool):return value
    if isinstance(value,(float,int)) and math.isfinite(value) and abs(value)<=1000000:return value
    return None
def load_document(path):
    with open(path,"rb") as f:raw=f.read(MAX_INPUT+1)
    if len(raw)>MAX_INPUT:raise ValueError("Input exceeds 4 MB limit")
    return json.loads(raw)
def digest(value):return hashlib.sha256(json.dumps(value,sort_keys=True,separators=(',',':'),ensure_ascii=True).encode()).hexdigest()
def package_name(value):
    if not isinstance(value,str) or len(value)>160 or not PACKAGE.fullmatch(value):raise ValueError("Use a valid Android package name, e.g. org.example.myhaqt")
    return value
class Translator:
    def __init__(self,approved=()):
        self.approved=set(approved);self.counts=Counter();self.issues=Counter();self.review=[];self.nodes=0
    def issue(self,kind):
        # The report contains counts and known reason codes, not raw URLs/config snippets.
        self.issues[kind]+=1
    def notice(self,reason,c=None):
        self.counts['notice']+=1
        name=literal_label((c or {}).get('name')) or literal_label((c or {}).get('title')) or 'Unsupported control'
        return {'type':'notice','name':name,'heading':reason}
    def fallback(self,c,depth):
        # Only explicit declarative entity locations, never parse template/JS/string literals,
        # and never walk visibility-dependent sections. No inferred mutations.
        rows=[];seen=set();budget=[1000]
        def walk(x,d):
            budget[0]-=1
            if budget[0]<0 or d>MAX_DEPTH or len(rows)>=96:return
            if isinstance(x,list):
                for a in x[:300]:walk(a,d+1)
            elif isinstance(x,dict) and not x.get('visibility') and x.get('type')!='conditional':
                e=entity(x.get('entity'))
                if e and e not in seen:
                    seen.add(e);rows.append({'entity':e,'name':literal_label(x.get('name')) or 'Reported state','tap_action':{'kind':'none'}})
                for key in ('cards','card','sections','groups','entities'):
                    v=x.get(key)
                    if key=='entities' and isinstance(v,list):v=[{'entity':a} if isinstance(a,str) else a for a in v[:300]]
                    if isinstance(v,(list,dict)):walk(v,d+1)
        walk(c,depth)
        notice=self.notice('Custom layout or behavior is not supported; only literal read-only states are shown.',c)
        if not rows:return notice
        self.counts['vertical-stack']+=1;self.counts['entities']+=1
        return {'type':'vertical-stack','cards':[notice,{'type':'entities','entities':rows}]}
    def action(self,a):
        if not isinstance(a,dict):return None
        from .assistant import action_record
        if (rich:=action_record(a)) is not None:
            if rich['kind']=='web-page' or rich['kind']=='home-tool' and 'confirmation' not in rich:return rich
            aid=digest(rich);rich.update(review_id=aid,enabled=aid in self.approved);self.review.append(dict(rich))
            if not rich['enabled']:self.issue('requires_action_review')
            return rich
        kind=a.get("action","default")
        if kind in ("default","none"):return {"kind":kind}
        if kind in ("toggle","more-info"):return {"kind":"toggle" if kind=="toggle" else "details"}
        if kind=="navigate":
            path=a.get('navigation_path')
            if isinstance(path,str) and (m:=re.fullmatch(r'/([A-Za-z0-9_.-]{1,128})/([A-Za-z0-9_.-]{1,128})(?:#([A-Za-z0-9_.-]{1,128}))?',path)):
                return {'kind':'navigate','dashboard':m.group(1),'view':m.group(2),'section':m.group(3) or ''}
            self.issue('unsupported_navigation');return None
        if kind not in ("perform-action","call-service"):
            self.issue("unsupported_action");return None
        service=a.get("perform_action") or a.get("service")
        if direct_script(service):
            if any(a.get(k) not in (None,{}) for k in ('target','data','service_data')):
                self.issue('unsupported_script_arguments');return None
            record={'kind':'script','service':service,'confirmation':True}
            aid=digest(record);record.update(review_id=aid,enabled=aid in self.approved)
            self.review.append(dict(record))
            if not record['enabled']:self.issue('requires_action_review')
            return record
        if service not in SERVICES:
            self.issue("unsupported_service");return None
        # Explicit entity target only; no wildcard, arbitrary service data, area/device or dynamic templates.
        target=a.get("target") or {};data=a.get("data",a.get("service_data",{})) or {}
        if not isinstance(target,dict) or not isinstance(data,dict) or set(target)-{"entity_id"} or set(data)-{"entity_id"}:
            self.issue("unsupported_service_data");return None
        requested=target.get("entity_id",data.get("entity_id"))
        targets=requested if isinstance(requested,list) else [requested]
        if not targets or len(targets)>32 or not all(entity(t) for t in targets):
            self.issue("missing_literal_target");return None
        if "entity_id" in target and "entity_id" in data and target["entity_id"]!=data["entity_id"]:
            self.issue("conflicting_target");return None
        if any(t.split(".",1)[0]!=service.split(".",1)[0] for t in targets):
            self.issue("mismatched_target_domain");return None
        record={"kind":"service","service":service,"entities":targets,"confirmation":True}
        aid=digest(record);record["review_id"]=aid;record["enabled"]=aid in self.approved
        self.review.append({"review_id":aid,"service":service,"entities":targets,"enabled":record["enabled"]})
        if not record["enabled"]:self.issue("requires_action_review")
        return record
    def condition(self,c,depth=0):
        if depth>MAX_DEPTH or not isinstance(c,dict):return None
        kind=c.get("condition","state")
        if kind=="state":
            e=entity(c.get("entity"));out={"condition":"state","entity":e}
            if not e:return None
            for k in ("state","state_not"):
                if k not in c:continue
                x=c[k]
                if isinstance(x,list):
                    if len(x)>32 or not all(literal_label(y,80) is not None for y in x):return None
                    out[k]=x
                elif literal_label(x,80) is not None:out[k]=x
                else:return None
            return out if ("state" in out or "state_not" in out) else None
        if kind=="numeric_state":
            e=entity(c.get("entity"));out={"condition":kind,"entity":e}
            if not e:return None
            for key in ("above","below"):
                if key in c:
                    v=scalar(c[key])
                    if v is None or isinstance(v,bool):return None
                    out[key]=v
            return out if len(out)>2 else None
        if kind in ("and","or","not"):
            values=c.get("conditions")
            if not isinstance(values,list) or not values or len(values)>32:return None
            children=[self.condition(v,depth+1) for v in values]
            return {"condition":kind,"conditions":children} if all(x is not None for x in children) else None
        return None
    def card(self,c,depth=0):
        self.nodes+=1
        if self.nodes>MAX_NODES:raise ValueError("Dashboard exceeds card count limit")
        if depth>MAX_DEPTH: self.issue("nesting_limit");return None
        if not isinstance(c,dict):self.issue("invalid_card");return None
        kind=c.get("type")
        if "visibility" in c:
            self.issue("unsupported_visibility");return self.notice('Visibility rules are unsupported; this control was not exported.',c)
        if kind=='custom:crelm-lcars-deck' and isinstance(c.get('groups'),list):
            groups=[]
            for g in c['groups'][:64]:
                if not isinstance(g,dict) or not isinstance(g.get('sections'),list):continue
                group={'type':'vertical-stack','title':literal_label(g.get('label')) or 'Controls','cards':[self.card(x,depth+2) for x in g['sections'][:300]]}
                group['cards']=[x for x in group['cards'] if x is not None]
                section=safe_id(g.get('id'),None)
                if section:group['section_id']=section
                self.counts['vertical-stack']+=1;groups.append(group)
            self.counts['vertical-stack']+=1
            return {'type':'vertical-stack','title':literal_label(c.get('title')) or 'Dashboard','cards':groups}
        if kind in ('custom:stack-in-card','custom:vertical-stack-in-card','custom:layout-card') and isinstance(c.get('cards'),list):
            return self.card({'type':'vertical-stack','title':literal_label(c.get('title')) or 'Controls','cards':c['cards']},depth+1)
        if kind not in CARD_TYPES:
            self.issue("unsupported_custom_card" if isinstance(kind,str) and kind.startswith("custom:") else "unsupported_card")
            if isinstance(kind,str) and kind.startswith('custom:'):return self.fallback(c,depth)
            return self.notice('This card is not supported by the native renderer.',c)
        if kind=='assistant-insights':
            from .assistant import insights_record
            rich=insights_record(c)
            if rich is None:self.issue('unsupported_assistant_mapping');return self.notice('Unsupported assistant snapshot mapping.',c)
            aid=digest(rich);rich.update(review_id=aid,enabled=aid in self.approved);self.review.append(dict(rich));self.counts[kind]+=1
            if not rich['enabled']:self.issue('requires_action_review')
            return rich
        if kind=='status':
            rows=c.get('entities');clean=[status_row(x) for x in rows[:96]] if isinstance(rows,list) else []
            if not clean or any(x is None for x in clean):self.issue('unsupported_status_row');return self.notice('Unsupported status mapping.',c)
            self.counts['status']+=1
            return {'type':'status','name':literal_label(c.get('name')) or 'Live status','entities':clean}
        out={"type":kind}
        for key in ("title","name","heading"):
            if key in c:
                clean=literal_label(c[key])
                if clean is not None:out[key]=clean
                else:self.issue("omitted_untrusted_text")
        if entity(c.get("entity")):out["entity"]=c["entity"]
        if isinstance(c.get("icon"),str) and SAFE_ICON.fullmatch(c["icon"]):out["icon"]=c["icon"]
        for key in ("show_name","show_state","show_icon","show_header_toggle","square"):
            if isinstance(c.get(key),bool):out[key]=c[key]
        for key in ("min","max","columns"):
            v=scalar(c.get(key))
            if v is not None and not isinstance(v,bool):out[key]=v
        for key in ("tap_action","hold_action","double_tap_action"):
            if key not in c:continue
            if key!="tap_action":self.issue("unsupported_alternate_action");continue
            action=self.action(c[key])
            # Unsupported actions are deliberately inert, not implicitly converted to toggle.
            out[key]=action or {"kind":"none"}
        if isinstance(c.get("entities"),list):
            rows=[]
            for r in c["entities"][:300]:
                if isinstance(r,str) and entity(r):rows.append({"entity":r})
                elif isinstance(r,dict) and entity(r.get("entity")) and r.get("type") in (None,'simple-entity') and not r.get("visibility"):
                    row={"entity":r["entity"]}
                    if literal_label(r.get("name")) is not None:row["name"]=r["name"]
                    if r.get('type')=='simple-entity':row['tap_action']={'kind':'none'}
                    elif "tap_action" in r:row["tap_action"]=self.action(r["tap_action"]) or {"kind":"none"}
                    rows.append(row)
                else:self.issue("unsupported_entity_row")
            out["entities"]=rows
        if isinstance(c.get("features"),list):
            features=[]
            for f in c["features"]:
                if isinstance(f,dict) and f.get("type") in FEATURE_TYPES and set(f)=={"type"}:features.append({"type":f["type"]})
                else:self.issue("unsupported_feature")
            out["features"]=features
        if kind=="conditional":
            conds=c.get("conditions")
            if not isinstance(conds,list) or not conds or len(conds)>32:self.issue("unsupported_condition");return self.notice('Conditional control is not supported.',c)
            cleaned=[self.condition(x) for x in conds]
            if any(x is None for x in cleaned):self.issue("unsupported_condition");return self.notice('Conditional control is not supported.',c)
            child=self.card(c.get("card"),depth+1)
            if child is None:return None
            out["conditions"]=cleaned;out["card"]=child
        elif kind in ("vertical-stack","horizontal-stack","grid"):
            children=c.get("cards",[])
            if not isinstance(children,list):self.issue("invalid_children");return None
            out["cards"]=[x for x in (self.card(child,depth+1) for child in children) if x is not None]
        # Entity-bound cards never gain actions by guessing absent targets.
        elif kind not in ("heading","empty","entities","glance","notice") and "entity" not in out:
            if kind=='button' and out.get('tap_action',{}).get('kind') in ('service','script','navigate','script-args','script-form','assist','web-page','home-tool'):pass
            else:self.issue("missing_entity");return self.notice('No supported literal control target.',c)
        self.counts[kind]+=1
        return out
    def dashboard(self,raw,index):
        if not isinstance(raw,dict):self.issue("invalid_dashboard");return None
        if raw.get("strategy"):self.issue("unsupported_dashboard_strategy")
        result={"id":safe_id(raw.get("id"),f"dashboard-{index}"),"title":literal_label(raw.get("title")) or f"Dashboard {index+1}","views":[]}
        for i,view in enumerate(raw.get("views",[]) if isinstance(raw.get("views"),list) else []):
            if not isinstance(view,dict):self.issue("invalid_view");continue
            if view.get("strategy"):self.issue("unsupported_view_strategy")
            if view.get("visible") is not None:self.issue("unsupported_view_visibility");continue
            cards=view.get("cards",[])
            if isinstance(view.get("sections"),list):
                cards=[{"type":"vertical-stack","title":sect.get("title"),"cards":sect.get("cards",[])} for sect in view["sections"] if isinstance(sect,dict)]
            if not isinstance(cards,list):self.issue("invalid_cards");continue
            result["views"].append({"id":safe_id(view.get("path"),f"view-{i}"),"title":literal_label(view.get("title")) or f"View {i+1}","cards":[c for c in (self.card(x) for x in cards) if c is not None]})
        return result
def portable_appearance(value):
    if not isinstance(value,dict):raise ValueError("Appearance palette must be an object")
    colors={"background","card","text","muted","primary","accent","border","control","secondary"}
    allowed=colors|{"font_size","radius","font_family","layout_style"}
    if set(value)-allowed:raise ValueError("Unexpected appearance tokens")
    result={}
    for k,v in value.items():
        if k in colors:
            if not isinstance(v,str) or not re.fullmatch(r"#[0-9a-fA-F]{6}",v):raise ValueError("Appearance colors must be literal #RRGGBB values")
            result[k]=v.lower()
        elif k=="layout_style":
            if v not in ("standard","segmented"):raise ValueError("Invalid layout style")
            result[k]=v
        elif k=="font_family":
            if not isinstance(v,str) or not re.fullmatch(r"[A-Za-z0-9 ._-]{0,100}",v):raise ValueError("Invalid portable font family")
            result[k]=v
        elif type(v) is int and ((k=="font_size" and 10<=v<=24) or (k=="radius" and 0<=v<=32)):
            result[k]=v
        else:raise ValueError("Invalid portable appearance size")
    return result

def portable_lighting_adapter(value):
    """Explicitly authored script contract, never inferred from custom card JavaScript."""
    if not isinstance(value,dict) or set(value)-{"room"}!={"contract","script","entities"} or value.get("contract")!="haqt-static-v1":
        raise ValueError("Invalid lighting adapter contract")
    script=value.get("script");entities=value.get("entities")
    if not entity(script) or not script.startswith("script.") or not isinstance(entities,list) or not 1<=len(entities)<=96 or not all(entity(e) and e.startswith("light.") for e in entities) or len(set(entities))!=len(entities):
        raise ValueError("Invalid explicitly reviewed lighting adapter targets")
    result={"contract":"haqt-static-v1","script":script,"entities":list(entities)}
    if "room" in value:
        r=value["room"]
        fields={"dashboard","view","apply_script","return_script","state","selection","all_on_script","all_off_script"}
        if not isinstance(r,dict) or set(r)!=fields:raise ValueError("Invalid reviewed room control")
        if any(safe_id(r.get(k),None) is None for k in ("dashboard","view")):raise ValueError("Invalid room dashboard/view")
        scripts=[r.get(k) for k in ("apply_script","return_script","all_on_script","all_off_script")]
        if not all(entity(x) and x.startswith("script.") for x in scripts) or len(set(scripts+[script]))!=5:raise ValueError("Invalid room script targets")
        if not entity(r.get("state")) or not r["state"].split(".")[0] in ("switch","input_boolean") or not entity(r.get("selection")) or not r["selection"].startswith("input_text."):raise ValueError("Invalid room state entities")
        result["room"]=dict(r)
    return result
def validate_adapter_targets(adapter,dashboards):
    if not set(adapter["entities"])<=dashboard_light_entities(dashboards):raise ValueError("Lighting adapter targets must appear in exported dashboard")
    r=adapter.get("room")
    if r and not any(d["id"]==r["dashboard"] and any(v["id"]==r["view"] for v in d["views"]) for d in dashboards):
        raise ValueError("Room adapter dashboard and view must appear in export")
    return adapter

def dashboard_light_entities(dashboards):
    result=set()
    def walk(x):
        if isinstance(x,dict):
            e=x.get("entity")
            if entity(e) and e.startswith("light."):result.add(e)
            for k in ("views","cards","card","entities"):walk(x.get(k))
        elif isinstance(x,list):
            for child in x:walk(child)
    walk(dashboards)
    return result

def portable_roku_adapter(value):
    """A reviewed, view-scoped Roku remote contract, not a general service interface."""
    fields={"contract","dashboard","view","remote","media_player"}
    if not isinstance(value,dict) or set(value)!=fields or value.get("contract")!="haqt-roku-v1":
        raise ValueError("Invalid Roku adapter contract")
    if any(safe_id(value.get(k),None) is None for k in ("dashboard","view")):
        raise ValueError("Invalid Roku dashboard/view")
    for key,domain in (("remote","remote."),("media_player","media_player.")):
        if not entity(value.get(key)) or not value[key].startswith(domain):
            raise ValueError("Invalid reviewed Roku entity target")
    return dict(value)

def validate_roku_targets(adapter,dashboards):
    def contains_player(cards,depth=0):
        if not isinstance(cards,list) or depth>12:return False
        for c in cards:
            if not isinstance(c,dict):continue
            if c.get("type")=="media-control" and c.get("entity")==adapter["media_player"]:return True
            if contains_player(c.get("cards"),depth+1):return True
            if "card" in c and contains_player([c["card"]],depth+1):return True
        return False
    if not any(d["id"]==adapter["dashboard"] and any(v["id"]==adapter["view"] and contains_player(v["cards"]) for v in d["views"]) for d in dashboards):
        raise ValueError("Roku media player must have a media-control card in its reviewed view")
    return adapter

def export_dashboard(doc,app_name,package,music=False,approved=(),appearance=None,lighting_adapter=None,roku_adapter=None):
    name=literal_label(app_name,80)
    if not name or not name.strip():raise ValueError("Enter a plain, non-secret application name")
    if not isinstance(doc,dict):raise ValueError("Dashboard JSON object required")
    # Accept an authored Lovelace dashboard or {dashboards:[...]}.
    sources=doc.get("dashboards") if "dashboards" in doc else [doc]
    if not isinstance(sources,list) or len(sources)>64:raise ValueError("Expected at most 64 dashboards")
    t=Translator(approved)
    dashboards=[x for x in (t.dashboard(d,i) for i,d in enumerate(sources)) if x is not None]
    def clean_navigation(x):
        if isinstance(x,dict):
            a=x.get('tap_action')
            if isinstance(a,dict) and a.get('kind')=='navigate':
                target=next((v for d in dashboards if d['id']==a['dashboard'] for v in d['views'] if v['id']==a['view']),None)
                def contains(y):
                    return isinstance(y,dict) and (y.get('section_id')==a['section'] or any(contains(z) for z in y.get('cards',[])) or contains(y.get('card')))
                if target is None or a['section'] and not any(contains(c) for c in target['cards']):
                    t.issue('missing_navigation_target');x['tap_action']={'kind':'none'}
                    if 'entity' not in x:x.update(type='notice',heading='Navigation destination is not available in this export.');x.pop('tap_action',None)
            for key in ('cards','card','entities','views'):clean_navigation(x.get(key))
        elif isinstance(x,list):
            for y in x:clean_navigation(y)
    clean_navigation(dashboards)
    report={"schema":SCHEMA_VERSION,"exported_cards":dict(t.counts),"omitted":dict(t.issues),"review_actions":t.review}
    manifest={"schema":SCHEMA_VERSION,"app":{"name":name,"package":package_name(package)},"capabilities":{"music_assistant":bool(music)},"dashboards":dashboards,
              "compatibility":{"exported_cards":dict(t.counts),"omitted":dict(t.issues)}}
    if 'status_lookups' in doc:manifest['status_lookups']=portable_status_lookups(doc['status_lookups'])
    if appearance is not None:manifest["appearance"]=portable_appearance(appearance)
    if lighting_adapter is not None:
        adapter=portable_lighting_adapter(lighting_adapter)
        validate_adapter_targets(adapter,dashboards)
        manifest["lighting_adapter"]=adapter
    if roku_adapter is not None:
        adapter=portable_roku_adapter(roku_adapter)
        validate_roku_targets(adapter,dashboards)
        manifest["roku_adapter"]=adapter
    if not dashboards or not any(v["cards"] for d in dashboards for v in d["views"]):raise ValueError("No compatible cards to export")
    return manifest,report
