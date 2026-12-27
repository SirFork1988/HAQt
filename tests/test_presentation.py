import unittest
from PySide6.QtCore import QRect
from haqt.main import present_desktop

class FakeScreen:
 def __init__(self,w,h):self.geometry=QRect(0,0,w,h)
 def availableGeometry(self):return self.geometry
class FakeWindow:
 def __init__(self,screen):self._screen=screen;self.events=[]
 def screen(self):return self._screen
 def setScreen(self,screen):self.events.append(("screen",screen))
 def showNormal(self):self.events.append("normal")
 def showMaximized(self):self.events.append("maximized")
 def resize(self,w,h):self.events.append(("resize",w,h))

class Presentation(unittest.TestCase):
 def test_conventional_primary_maximized(self):
  primary=FakeScreen(1707,960);aux=FakeScreen(1920,1080);w=FakeWindow(aux)
  present_desktop(w,primary=primary)
  self.assertEqual(w.events,[("screen",primary),"maximized"])
 def test_default_portrait_stays_windowed(self):
  screen=FakeScreen(400,1280);w=FakeWindow(screen);present_desktop(w,primary=screen)
  self.assertEqual(w.events,["normal"])
 def test_explicit_size_stays_windowed(self):
  screen=FakeScreen(1707,960);w=FakeWindow(screen);present_desktop(w,"400x1280",screen)
  self.assertEqual(w.events,["normal",("resize",400,1280)])
