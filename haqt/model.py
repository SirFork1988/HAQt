"""Pure dashboard normalization and deterministic action translation."""
from urllib.parse import urlsplit,urlunsplit
from collections import Counter
import re
CARD_TYPES=frozenset({'button','tile','entity','entities','sensor','gauge','glance','light','media-control','markdown','heading','grid','vertical-stack','horizontal-stack','conditional','thermostat','empty'})
# Features that can be mapped without executing web components.
FEATURE_TYPES=frozenset({'light-brightness','light-color-temp','select-options','toggle','cover-open-close'})
def normalize_url(raw):
 if not isinstance(raw,str):raise ValueError("Enter the server URL")
 p=urlsplit(raw.strip())
 if p.scheme not in ('http','https') or not p.hostname or p.username or p.password or p.query or p.fragment or p.path not in ('','/'):
  raise ValueError("Enter an HTTP(S) server origin, without credentials, paths or query parameters")
 try:port=p.port
 except ValueError as e:raise ValueError('Invalid port') from e
 return urlunsplit((p.scheme,p.netloc,'','',''))
def action_kind(a):
 k=(a or {}).get('action','default')
 return {'perform-action':'service','call-service':'service','toggle':'toggle','more-info':'details','navigate':'navigate','url':'url','assist':'assist','none':'none','default':'default'}.get(k,'unsupported')
def service_action(a):
 if action_kind(a)!='service':raise ValueError('Not a service action')
 svc=a.get('perform_action') or a.get('service')
 if not isinstance(svc,str) or not re.fullmatch(r'[a-z0-9_]+\.[a-z0-9_]+',svc):raise ValueError('Invalid service')
 domain,name=svc.split('.',1)
 data=a.get('data',a.get('service_data',{})) or {}
 if not isinstance(data,dict):raise ValueError('Invalid data')
 data=dict(data)
 target=a.get('target',{}) or {}
 if not isinstance(target,dict):raise ValueError('Invalid target')
 for k,v in target.items():
  if k in ('entity_id','device_id','area_id','floor_id','label_id'):data[k]=v
 return domain,name,data
def iter_view_cards(view):
 if isinstance(view.get('sections'),list):
  return [{'type':'vertical-stack','title':s.get('title'),'cards':s.get('cards',[])} for s in view['sections'] if isinstance(s,dict)]
 return view.get('cards',[]) if isinstance(view.get('cards'),list) else []
def card_report(config):
 supported=Counter();unsupported=Counter();features=Counter();unsupported_features=Counter();actions=Counter();strategies=Counter()
 def card(c):
  if not isinstance(c,dict):return
  t=c.get('type','unknown')
  (supported if t in CARD_TYPES else unsupported)[str(t)]+=1
  for f in c.get('features',[]) or []:
   if isinstance(f,dict):
    t=f.get('type','unknown')
    (features if t in FEATURE_TYPES else unsupported_features)[str(t)]+=1
  for key in ('hold_action','double_tap_action'):
   if c.get(key):actions[key]+=1
  children=c.get('cards',[]) or []
  for ch in children:card(ch)
  if isinstance(c.get('card'),dict):card(c['card'])
 if isinstance(config.get('strategy'),dict):strategies[str(config['strategy'].get('type','unknown'))]+=1
 for v in config.get('views',[]):
  if isinstance(v.get('strategy'),dict):strategies[str(v['strategy'].get('type','unknown'))]+=1
  for c in iter_view_cards(v):card(c)
 return {k:dict(v) for k,v in [('supported',supported),('unsupported',unsupported),('features',features),('unsupported_features',unsupported_features),('alternate_actions',actions),('frontend_strategies',strategies)]}
def aggregate_reports(configs):
 out={k:Counter() for k in ('supported','unsupported','features','unsupported_features','alternate_actions','frontend_strategies')}
 for config in configs.values():
  for k,v in card_report(config).items():out[k].update(v)
 return {k:dict(v) for k,v in out.items()}
def state_of(states,e):return states.get(e,{}).get('state','unknown')
def condition_true(c,states):
 if not isinstance(c,dict):return False
 kind=c.get('condition','state');s=state_of(states,c.get('entity',''))
 if kind=='state':
  if 'state' in c:
   a=c['state'];return s in a if isinstance(a,list) else s==a
  if 'state_not' in c:
   a=c['state_not'];return s not in a if isinstance(a,list) else s!=a
  return False
 if kind=='numeric_state':
  try:return float(s)>float(c.get('above',float('-inf'))) and float(s)<float(c.get('below',float('inf')))
  except (ValueError,TypeError):return False
 if kind in ('and','or'):
  vals=[condition_true(x,states) for x in c.get('conditions',[])]
  return (all(vals) if kind=='and' else any(vals)) if vals else False
 if kind=='not':return not any(condition_true(x,states) for x in c.get('conditions',[]))
 return False
def accessible_entity(e):
 return isinstance(e,str) and re.fullmatch(r'[a-z0-9_]+\.[a-z0-9_]+',e) is not None
