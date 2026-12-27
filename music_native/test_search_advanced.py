import os
os.environ.setdefault('QT_QPA_PLATFORM','offscreen')
import unittest
from PySide6.QtWidgets import QApplication
from .main import Main
from .test_ui import FakeApi
from .big_picture import open_big_picture
from .ma_api import search_query_args,collection_query

class SearchApi(FakeApi):
 def call(self,cmd,args=None,done=None,failed=None):
  if cmd=='music/search':
   self.commands.append((cmd,args));media=args['media_types'];rows={}
   for typ,key in [('artist','artists'),('album','albums'),('track','tracks'),('playlist','playlists'),('genre','genres'),('radio','radio')]:
    if typ in media:
     provider='library' if typ in ('genre','radio') or args.get('providers')==['library'] else 'spotify'
     rows[key]=[{'name':'Test '+typ,'media_type':typ,'item_id':'7','provider':provider,'uri':f'{provider}://{typ}/7'}]
   if done:done(rows)
   return 'mock'
  if cmd=='music/genres/tracks':
   self.commands.append((cmd,args));
   if done:done([{'name':'Test track','media_type':'track','provider':'library','item_id':'8','uri':'library://track/8'}])
   return 'mock'
  return super().call(cmd,args,done,failed)

class AdvancedSearch(unittest.TestCase):
 @classmethod
 def setUpClass(cls):cls.app=QApplication.instance() or QApplication([])
 def setUp(self):
  self.api=SearchApi();self.owner=Main(self.api,auto_connect=False);self.owner.show();self.owner.on_ready({'server_version':'test'});self.app.processEvents();self.w=open_big_picture(self.owner,fullscreen=False);self.app.processEvents()
 def tearDown(self):
  self.w.close();self.owner.close();self.app.processEvents()
 def test_api_filters(self):
  self.assertEqual(search_query_args('Test','Spotify','Albums')['providers'],['spotify']);self.assertEqual(search_query_args('Test','Spotify','Albums')['media_types'],['album'])
  self.assertEqual(search_query_args('Test','Library + Spotify','All media')['providers'],['library','spotify'])
  self.assertEqual(search_query_args('Test','Spotify','Genres')['providers'],['library'])
  self.assertEqual(collection_query({'media_type':'genre','item_id':'7','provider':'library'},100),('music/genres/tracks',{'item_id':'7','limit':100,'offset':100}))
 def test_hamc_search_and_back(self):
  self.w.nav_buttons['Search'].click();self.app.processEvents();self.assertTrue(self.w.search_source.isVisible())
  self.w.search_source.setCurrentText('Spotify');self.w.search_type.setCurrentText('Albums');self.w.library_search.setText('Test');self.w.search_button.click();self.app.processEvents()
  self.assertIn(('music/search',{'search_query':'Test','media_types':['album'],'limit':35,'providers':['spotify']}),self.api.commands)
  self.assertEqual(self.owner.library_model.rowCount(),1);self.w.library_grid.setCurrentIndex(self.owner.library_model.index(0,0));self.w.library_actions['openitem'].click();self.app.processEvents();self.w.library_back.click();self.app.processEvents()
  self.assertEqual(self.w.search_source.currentText(),'Spotify');self.assertEqual(self.w.search_type.currentText(),'Albums');self.assertEqual(self.w.library_search.text(),'Test');self.assertEqual(self.owner.library_model.rowCount(),1)
  self.assertFalse(any(c.startswith('players/cmd/') or c.endswith('play_media') for c,a in self.api.commands))
 def test_genre_and_sizes(self):
  self.w.nav_buttons['Search'].click();self.w.search_source.setCurrentText('Spotify');self.w.search_type.setCurrentText('Genres');self.assertEqual(self.w.search_source.currentText(),'Library');self.w.library_search.setText('Test');self.w.search_button.click();self.w.library_grid.setCurrentIndex(self.owner.library_model.index(0,0));self.app.processEvents()
  self.assertFalse(self.w.library_actions['playitem'].isEnabled());self.assertTrue(self.w.library_actions['openitem'].isEnabled());self.w.library_actions['openitem'].click();self.assertIn(('music/genres/tracks',{'item_id':'7','limit':100,'offset':0}),self.api.commands);self.w.library_back.click()
  for sz in ((1280,720),(1707,960),(400,1280),(320,1024)):
   self.w.resize(*sz);self.app.processEvents();self.assertEqual((self.w.width(),self.w.height()),sz);self.assertTrue(self.w.search_source.isVisible());self.assertGreater(self.w.library_grid.viewport().height(),90)
