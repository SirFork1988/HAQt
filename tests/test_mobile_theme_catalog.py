import json, unittest
from pathlib import Path
from haqt_android.exporter import export_dashboard
from haqt_android.builder import validate_manifest
ROOT=Path(__file__).resolve().parents[1]
def lum(h):
    v=[int(h[i:i+2],16)/255 for i in (1,3,5)]
    return sum(w*(x/12.92 if x<=.04045 else ((x+.055)/1.055)**2.4) for w,x in zip((.2126,.7152,.0722),v))
def contrast(a,b):
    x,y=sorted((lum(a),lum(b)));return (y+.05)/(x+.05)
class ThemeCatalogTests(unittest.TestCase):
    def test_shared_catalog_and_readability(self):
        themes=json.loads((ROOT/'haqt/theme_presets.json').read_text())
        android=json.loads((ROOT/'android-runtime/app/src/main/assets/haqt-theme-presets.json').read_text())
        self.assertEqual(themes,android)
        self.assertGreaterEqual(len(themes),72)
        self.assertEqual(len(themes),len({p['id'] for p in themes}))
        self.assertGreaterEqual(len({p['category'] for p in themes}),9)
        self.assertIn('lcars-console',{p['id'] for p in themes})
        self.assertIn('crimson-glass',{p['id'] for p in themes})
        self.assertGreaterEqual(sum(not p['dark'] for p in themes),12)
        for p in themes:
            for k in ('text','muted','primary','accent','secondary'):
                for bg in ('background','card','control'):
                    self.assertGreaterEqual(contrast(p[k],p[bg]),4.5,(p['id'],k,bg,p[k],p[bg]))
            self.assertGreaterEqual(max(contrast('#000000',p['primary']),contrast('#FFFFFF',p['primary'])),4.5,p['id'])
    def test_optional_private_default_is_literal(self):
        m,_=export_dashboard({'views':[{'cards':[{'type':'light','entity':'light.demo'}]}]},'Demo','org.example.demo')
        m['app']['default_mobile_theme']='crimson-glass'
        validate_manifest(m)
        m['app']['default_mobile_theme']='https://invalid.test/theme'
        with self.assertRaises(ValueError):validate_manifest(m)
