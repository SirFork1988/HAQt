"""Bounded, non-executing static inspection of user-selected custom card sources."""
import hashlib,re
from urllib.parse import urljoin,urlsplit
import requests
from .model import normalize_url,accessible_entity
MAX_SOURCE=4_000_000
ENTITY=r"[a-z][a-z0-9_]*\.[a-z0-9_]+"
SERVICE=r"[a-z][a-z0-9_]*"
# Only extract explicit string literals; no eval, JS execution, or inferred targets.
def inspect_card_source(source,card_type='custom:unknown'):
 if not isinstance(source,str) or len(source)>MAX_SOURCE:raise ValueError('Custom resource exceeds inspection limit')
 if not isinstance(card_type,str) or not card_type.startswith('custom:'):raise ValueError('Expected a custom card type')
 definitions=set(re.findall(r"""customElements\s*\.\s*define\s*\(\s*["']([a-zA-Z0-9_-]+)["']""",source))
 entities=set(re.findall(r"""(?:\b(?:states|entity_id|entityId)\s*(?:\[\s*|:\s*|=\s*))["']("""+ENTITY+r""")["']""",source))
 services=set(re.findall(r"""\bcallService\s*\(\s*["']("""+SERVICE+r""")["']\s*,\s*["']("""+SERVICE+r""")["']""",source))
 for match in re.finditer(r"""\btype\s*:\s*["']call_service["']""",source):
  # Look only in a bounded nearby literal object; missing fields are not inferred.
  window=source[match.start():match.start()+500]
  d=re.search(r"""\bdomain\s*:\s*["']("""+SERVICE+r""")["']""",window)
  s=re.search(r"""\bservice\s*:\s*["']("""+SERVICE+r""")["']""",window)
  if d and s:services.add((d[1],s[1]))
 total=len(re.findall(r'\bcallService\s*\(',source))
 literal_count=len(re.findall(r"""\bcallService\s*\(\s*["']""",source))
 labels=set(re.findall(r"""(?:aria-label\s*=|\blabel\s*:|\btitle\s*:)\s*["']([A-Za-z0-9][A-Za-z0-9 \-_:•/]{0,80})["']""",source))
 # Restrict results, never return source excerpts or arbitrary attribute values.
 return {'card_type':card_type,'source_sha256':hashlib.sha256(source.encode()).hexdigest(),
         'definitions':sorted(definitions)[:100],'entities':sorted(e for e in entities if accessible_entity(e))[:300],
         'services':[{'domain':d,'service':s} for d,s in sorted(services)][:100],
         'labels':sorted(labels)[:100],'dynamic_service_calls':total>literal_count or bool(re.search(r'\bcallWS\s*\(\s*[^\{]',source)),
         'confidence':'literal evidence only','review_required':True}
def draft_adapter(report):
 return {'schema':1,'card_type':report['card_type'],'source_sha256':report['source_sha256'],'approved':False,
         'entities':[{'entity_id':e,'mode':'read_only'} for e in report['entities']],
         'actions':[{'domain':a['domain'],'service':a['service'],'enabled':False,'target':None,'data':{},'review_required':True} for a in report['services']],
         'notes':['Inferred literals are not proof of complete behavior. Review targets, data, permissions and conditional behavior. No action is enabled by this draft.']}
def resolve_same_origin(base,resource):
 base=normalize_url(base);url=urljoin(base+'/',resource);b=urlsplit(base);u=urlsplit(url)
 if (u.scheme,u.netloc)!=(b.scheme,b.netloc) or u.username or u.password or u.fragment:
  raise ValueError('Only resources on your configured Home Assistant instance may be inspected')
 if not u.path.lower().endswith(('.js','.mjs')):raise ValueError('Choose a JavaScript resource')
 return url
def fetch_resource(base,resource,access):
 if not isinstance(access,str) or not access:raise ValueError('Sign in before reading resources')
 url=resolve_same_origin(base,resource)
 with requests.get(url,headers={'Authorization':'Bearer '+access},timeout=15,stream=True,allow_redirects=False) as r:
  if r.status_code!=200:raise ValueError('Resource could not be read')
  data=bytearray()
  for block in r.iter_content(65536):
   data.extend(block)
   if len(data)>MAX_SOURCE:raise ValueError('Custom resource exceeds inspection limit')
 return bytes(data).decode('utf-8',errors='replace')
