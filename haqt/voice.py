"""Opt-in push-to-talk Home Assistant Assist. No always-listening process or file recording."""
import threading,urllib.parse
import requests
from PySide6.QtCore import QObject,Signal,QTimer,QByteArray,QBuffer,QIODevice,QUrl
from PySide6.QtWidgets import QDialog,QVBoxLayout,QLabel,QPushButton
from PySide6.QtMultimedia import QMediaDevices,QAudioFormat,QAudioSource,QMediaPlayer,QAudioOutput

class VoiceDialog(QDialog):
 downloaded=Signal(object)
 def __init__(self,parent,client,pipeline):
  super().__init__(parent);self.client=client;self.pipeline=pipeline;self.handler=None;self.subscription=None;self.source=None;self.device=None;self.sent_end=False;self.run_id=None;self.closed=False
  self.setWindowTitle('LCARS • Voice Assist');self.resize(360,270);self.setModal(True)
  l=QVBoxLayout(self);self.status=QLabel('Microphone activates only when you press START.');self.status.setWordWrap(True);l.addWidget(self.status)
  self.transcript=QLabel('');self.transcript.setWordWrap(True);self.transcript.setTextFormat(__import__('PySide6').QtCore.Qt.TextFormat.PlainText);l.addWidget(self.transcript)
  self.start_btn=QPushButton('START MICROPHONE');self.end_btn=QPushButton('FINISH SPEAKING');self.end_btn.setEnabled(False)
  self.close_btn=QPushButton('CLOSE')
  for b in (self.start_btn,self.end_btn,self.close_btn):b.setMinimumHeight(52);l.addWidget(b)
  self.start_btn.clicked.connect(self.start);self.end_btn.clicked.connect(self.stop_recording);self.close_btn.clicked.connect(self.reject)
  self.timer=QTimer(self);self.timer.setSingleShot(True);self.timer.timeout.connect(self.stop_recording)
  self.client.connection.connect(self.connection);self.downloaded.connect(self.play_response)
 def start(self):
  if not self.client.ready:return
  device=QMediaDevices.defaultAudioInput();format=QAudioFormat();format.setChannelCount(1);format.setSampleFormat(QAudioFormat.SampleFormat.Int16)
  for rate in (16000,48000,44100,32000):
   format.setSampleRate(rate)
   if device.isFormatSupported(format):break
  else:self.status.setText('Default communications mic does not support a supported mono PCM format. Use text Assist or web voice.');return
  self.format=format;self.audio_device=device;self.sent_end=False;self.start_btn.setEnabled(False);self.status.setText('Starting your configured voice assistant…')
  self.subscription=self.client.request({'type':'assist_pipeline/run','pipeline':self.pipeline,'start_stage':'stt','end_stage':'tts','input':{'sample_rate':format.sampleRate()},'timeout':60},self.accepted,stream=self.event)
 def accepted(self,res,err):
  if err:self.status.setText('Assist: '+err);self.start_btn.setEnabled(True)
 def event(self,m):
  if self.closed:return
  e=m.get('event',{});typ=e.get('type');d=e.get('data',{})
  if typ=='run-start':
   h=d.get('runner_data',{}).get('stt_binary_handler_id')
   if type(h) is not int or not 0<=h<=255:self.status.setText('Pipeline did not provide a microphone stream.');return
   self.handler=h
   self.source=QAudioSource(self.audio_device,self.format,self);self.device=self.source.start()
   if not self.device:self.status.setText('Could not open default microphone.');self.stop_recording();return
   self.device.readyRead.connect(self.send_audio);self.end_btn.setEnabled(True);self.status.setText('LISTENING • speak now, then tap Finish.');self.timer.start(15000)
  elif typ=='stt-vad-end':self.stop_recording()
  elif typ=='stt-end':
   self.stop_recording();self.transcript.setText(str(d.get('stt_output',{}).get('text','')));self.status.setText('Processing…')
  elif typ=='intent-end':
   text=d.get('intent_output',{}).get('response',{}).get('speech',{}).get('plain',{}).get('speech')
   if text:self.transcript.setText(str(text));self.status.setText('Response received')
  elif typ=='tts-end':
   url=d.get('tts_output',{}).get('url')
   if isinstance(url,str):self.get_audio(url)
  elif typ=='error':
   self.stop_recording();self.status.setText(str(d.get('message','Pipeline error')));self.start_btn.setEnabled(True)
  elif typ=='run-end':
   self.stop_recording();self.start_btn.setEnabled(True)
 def send_audio(self):
  if self.closed or self.sent_end or self.handler is None or not self.client.ready or self.device is None:return
  raw=bytes(self.device.readAll())
  if raw:self.client.ws.sendBinaryMessage(QByteArray(bytes([self.handler])+raw))
 def stop_recording(self):
  self.timer.stop();self.end_btn.setEnabled(False)
  if self.source:
   self.source.stop();self.source.deleteLater();self.source=None;self.device=None
  if self.handler is not None and not self.sent_end and self.client.ready:
   self.client.ws.sendBinaryMessage(QByteArray(bytes([self.handler])))
  self.sent_end=True;self.handler=None
 def connection(self,ready,text):
  if not ready:self.stop_recording();self.status.setText('Disconnected. Microphone stopped.')
 def get_audio(self,url):
  base=self.client.base;absolute=urllib.parse.urljoin(base+'/',url);a=urllib.parse.urlsplit(absolute);b=urllib.parse.urlsplit(base)
  if (a.scheme,a.netloc)!=(b.scheme,b.netloc):self.status.setText('Audio from a different origin was not played.');return
  token=self.client.access
  def job():
   try:
    with requests.get(absolute,headers={'Authorization':'Bearer '+token},timeout=20,stream=True,allow_redirects=False) as r:
     r.raise_for_status();buf=bytearray()
     for chunk in r.iter_content(65536):
      buf.extend(chunk)
      if len(buf)>5_000_000:raise ValueError('Audio response exceeds limit')
    self.downloaded.emit(bytes(buf))
   except Exception:self.downloaded.emit(None)
  threading.Thread(target=job,daemon=True).start()
 def play_response(self,data):
  if self.closed:return
  if not data:self.status.setText('Text response available; TTS audio unavailable.');return
  self.buf=QBuffer(self);self.buf.setData(QByteArray(data));self.buf.open(QIODevice.OpenModeFlag.ReadOnly)
  self.player=QMediaPlayer(self);self.out=QAudioOutput(self);self.player.setAudioOutput(self.out);self.player.setSourceDevice(self.buf,QUrl('file:///response.mp3'));self.player.play()
 def done(self,result):
  self.closed=True;self.stop_recording()
  if hasattr(self,'player'):self.player.stop()
  if self.subscription is not None:self.client.unsubscribe(self.subscription)
  super().done(result)
