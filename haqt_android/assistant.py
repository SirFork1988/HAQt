"""Reviewed, bounded assistant controls; no executable templates or arbitrary target data."""
import re
HOME_TOOLS={'/history':'history','/logbook':'logbook','/energy':'energy','/map':'map','/media-browser':'media','/todo':'todo'}
WEB_PAGES=frozenset({'/config',*HOME_TOOLS}) # legacy manifests remain readable; runtime redirects these locally
MUTABLE_TOOLS=frozenset({'media','todo'})
FIELD=re.compile(r'^[a-z][a-z0-9_]{0,63}$')
BLOCKED=frozenset({'entity_id','target','device_id','area_id','service','service_data','url','command','script','domain','action','api_key','token','password','secret','access_token','shell','file','path'})
def field_name(k):return isinstance(k,str) and bool(FIELD.fullmatch(k)) and k not in BLOCKED and not re.search(r'(?i)(?:secret|password|token|api_key)',k)
def safe_text(v,limit=500):
    return isinstance(v,str) and len(v)<=limit and not any(ord(c)<32 for c in v) and not any(x in v for x in ('{{','{%','}}','%}','[[[','<script')) and not re.search(r'(?i)(?:https?://|bearer\s|password\s*=|access_token\s*=)',v)
def scalar(v):return type(v) is bool or type(v) is int and -1000000<=v<=1000000 or safe_text(v)
def data_ok(v):return isinstance(v,dict) and 1<=len(v)<=12 and all(field_name(k) and scalar(x) for k,x in v.items())
def fields_ok(seq):
    if not isinstance(seq,list) or not 1<=len(seq)<=12:return False
    names=set()
    for f in seq:
        if not isinstance(f,dict) or not field_name(f.get('name')) or f['name'] in names or not safe_text(f.get('label'),80) or type(f.get('required')) is not bool:return False
        names.add(f['name']);kind=f.get('kind');expected={'name','label','kind','required','default'}|({'choices'} if kind=='select' else set())
        if set(f)!=expected:return False
        v=f['default']
        if kind=='boolean':ok=type(v) is bool
        elif kind=='text':ok=safe_text(v)
        elif kind=='select':
            c=f['choices'];ok=isinstance(c,list) and 1<=len(c)<=32 and all(safe_text(x,80) and x for x in c) and len(set(c))==len(c) and v in c
        else:ok=False
        if not ok:return False
    return True
def pipeline_ok(p):return isinstance(p,str) and bool(re.fullmatch(r'[A-Za-z0-9_-]{1,128}',p))
def action_record(a):
    # Import lazily to avoid a module cycle in exporter.
    from .exporter import direct_script
    kind=a.get('action');service=a.get('perform_action') or a.get('service')
    if kind in ('perform-action','call-service') and direct_script(service):
        data=a.get('data',a.get('service_data'))
        if a.get('target') in (None,{}) and ('data' not in a or 'service_data' not in a or a['data']==a['service_data']) and data_ok(data):return {'kind':'script-args','service':service,'data':data,'confirmation':True}
    if kind=='haqt-script-form' and direct_script(service) and set(a)=={'action','service','fields'} and fields_ok(a['fields']):return {'kind':'script-form','service':service,'fields':a['fields'],'confirmation':True}
    if kind=='assist' and set(a)<={'action','pipeline_id','start_listening'} and pipeline_ok(a.get('pipeline_id')) and type(a.get('start_listening')) is bool:return {'kind':'assist','pipeline':a['pipeline_id'],'voice':a['start_listening'],'confirmation':True}
    if kind=='navigate' and a.get('navigation_path') in HOME_TOOLS:
        tool=HOME_TOOLS[a['navigation_path']];return {'kind':'home-tool','tool':tool,**({'confirmation':True} if tool in MUTABLE_TOOLS else {})}
    if kind=='navigate' and a.get('navigation_path')=='/config':return {'kind':'web-page','path':'/config'}
    return None
def insights_record(c):
    from .exporter import entity,literal_label
    e=c.get('task_entity');rows=c.get('entities');name=literal_label(c.get('name'))
    if not name or not entity(e) or not e.startswith('ai_task.') or not isinstance(rows,list) or not 1<=len(rows)<=64 or any(not isinstance(r,dict) or set(r)!={'entity','name'} or not entity(r['entity']) or r['entity'].split('.')[0] not in ('light','switch','input_boolean','media_player','sensor','binary_sensor') or not literal_label(r['name']) for r in rows):return None
    if len({r['entity'] for r in rows})!=len(rows):return None
    return {'type':'assistant-insights','name':name,'task_entity':e,'entities':rows,'confirmation':True}
def verify(a):
    from .exporter import digest
    if a.get('kind')=='home-tool':
        tool=a.get('tool')
        if tool not in HOME_TOOLS.values():return False
        if tool not in MUTABLE_TOOLS:return set(a)=={'kind','tool'}
        return set(a)=={'kind','tool','confirmation','enabled','review_id'} and a.get('confirmation') is True and type(a.get('enabled')) is bool and digest({'kind':'home-tool','tool':tool,'confirmation':True})==a.get('review_id')
    if a.get('kind')=='web-page':return set(a)=={'kind','path'} and a.get('path') in WEB_PAGES
    if type(a.get('enabled')) is not bool or a.get('confirmation') is not True:return False
    base={k:v for k,v in a.items() if k not in ('review_id','enabled')}
    if a.get('kind')=='script-args':rebuilt=action_record({'action':'perform-action','service':a.get('service'),'data':a.get('data')})
    elif a.get('kind')=='script-form':rebuilt=action_record({'action':'haqt-script-form','service':a.get('service'),'fields':a.get('fields')})
    elif a.get('kind')=='assist':rebuilt=action_record({'action':'assist','pipeline_id':a.get('pipeline'),'start_listening':a.get('voice')})
    elif a.get('type')=='assistant-insights':rebuilt=insights_record(a)
    else:return False
    return rebuilt==base and digest(base)==a.get('review_id')
