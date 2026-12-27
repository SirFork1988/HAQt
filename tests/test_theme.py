import unittest
from haqt.theme import normalize_theme, column_count, stylesheet

class AdaptiveTheme(unittest.TestCase):
 def test_valid_ha_palette(self):
  v=normalize_theme({'primary-color':'#1266AA','primary-background-color':'#F5F6F7','primary-text-color':'#111111','card-background-color':'#ffffff','accent-color':'#EE7733'})
  self.assertEqual(v['primary'],'#1266aa')
  self.assertEqual(v['background'],'#f5f6f7')
  self.assertEqual(v['text'],'#111111')
  self.assertEqual(v['card'],'#ffffff')
  self.assertEqual(v['accent'],'#ee7733')
 def test_unsafe_style_rejected(self):
  with self.assertRaises(ValueError):normalize_theme({'primary-color':'red; background:url(https://leak.invalid)'})
 def test_theme_variables_and_fonts(self):
  v=normalize_theme({'primary-color':'var(--brand)','brand':'rgb(12, 34, 56)','ha-font-family':'Noto Sans','modes':{'dark':{'card-background-color':'#202020'}}},mode='dark')
  self.assertEqual(v['primary'],'#0c2238');self.assertEqual(v['font_family'],'Noto Sans')
  self.assertEqual(v['card'],'#202020')
 def test_modes(self):
  theme={'primary-color':'#000000','modes':{'dark':{'primary-color':'#abcdef'}}}
  self.assertEqual(normalize_theme(theme,mode='dark')['primary'],'#abcdef')
 def test_responsive_columns(self):
  for w,n in [(240,1),(320,1),(400,1),(768,3),(1280,5),(2560,10),(3840,16)]:
   self.assertEqual(column_count(w,220), n)
 def test_high_contrast_css_is_safe(self):
  s=stylesheet(normalize_theme({'primary-color':'#ffffff','primary-background-color':'#000000','primary-text-color':'#ffffff'}))
  self.assertIn('#ffffff',s);self.assertNotIn('LCARS',s)
 def test_music_density_local(self):
  t=normalize_theme({'font_size':16})
  normal=stylesheet(t);music=stylesheet(t,media=True)
  self.assertIn('font-size:16px',normal)
  self.assertIn('font-size:12px',music)
  self.assertIn('maPortrait="true"',music);self.assertNotIn('maPortrait="true"',normal)
if __name__=='__main__':unittest.main()
