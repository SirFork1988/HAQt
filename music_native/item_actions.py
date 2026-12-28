"""Native catalog actions. Requests use captured media identity and player, never current row."""
from PySide6.QtCore import Qt
from PySide6.QtGui import QCursor
from PySide6.QtWidgets import QMenu,QMessageBox,QInputDialog,QApplication
SEEDS={"track","album","artist","playlist","genre"}
LIBRARY_TYPES=SEEDS|{"radio","podcast","audiobook"}
def title(x):
    return str(x.get("name") or x.get("title") or "Selected media")
def domain_set(providers):
    return {p["domain"] for p in providers or [] if isinstance(p,dict) and p.get("domain") and p.get("available",True)}
class ItemActions:
    def load_action_providers(self):
        self.action_providers=set()
        self.call("providers",{},lambda result:setattr(self,"action_providers",domain_set(result)),quiet=True)
    def show_item_actions(self,parent=None,point=None,item=None):
        parent=parent or self
        x=dict(item if item is not None else self.selected())
        if not x:return
        menu=self.item_actions_menu(x,parent)
        menu.exec(point or QCursor.pos())
    def item_context(self,point,view=None,parent=None):
        view=view or self.library
        index=view.indexAt(point)
        if not index.isValid():return
        self.show_item_actions(parent or self,view.viewport().mapToGlobal(point),self.library_model.at(index.row()))
    def item_actions_menu(self,x,parent):
        x=dict(x);uri=x.get("uri");kind=x.get("media_type");name=title(x);pid=self.player_id
        session=getattr(self.api,"server",None)
        enabled=bool(self.api.authenticated and uri)
        can_play=enabled and bool(self.current_player().get("available")) and bool(pid) and x.get("is_playable",True)
        saved=x.get("provider")=="library" or str(uri).startswith("library://")
        seed=kind in SEEDS and not x.get("is_dynamic",False) and not str(uri).startswith("radio_playlist://")
        lib=enabled and kind in LIBRARY_TYPES
        providers=getattr(self,"action_providers",set())
        def valid(player=False):
            return self.api.authenticated and getattr(self.api,"server",None)==session and (not player or (self.player_id==pid and self.current_player().get("available")))
        def confirmed(prompt):
            return QMessageBox.question(parent,"Confirm Music Assistant action",prompt,QMessageBox.StandardButton.Yes|QMessageBox.StandardButton.Cancel,QMessageBox.StandardButton.Cancel)==QMessageBox.StandardButton.Yes
        def dispatch(command,args,prompt=None,player=False,after=None):
            if not valid(player):return self.note("Server or player changed; reopen the item menu.")
            if prompt and not confirmed(prompt):return
            if not valid(player):return self.note("Server or player changed; reopen the item menu.")
            self.mutate(command,args,after=after)
        menu=QMenu(parent);menu.setToolTipsVisible(True)
        heading=menu.addAction(name);heading.setEnabled(False)
        def add(label,allowed,handler,why=""):
            a=menu.addAction(label);a.setEnabled(bool(allowed));a.triggered.connect(lambda _=False:handler())
            if why:a.setToolTip(why)
            return a
        player_name=self.current_player().get("name","selected player")
        def play(media,option,shuffle=None):
            args={"queue_id":pid,"media":media,"option":option}
            if shuffle is not None:args["shuffle"]=shuffle
            dispatch("player_queues/play_media",args,(f"Replace the queue on {player_name} with {name}?" if option=="replace" else None),True,self.load_queue)
        add("Play now",can_play and kind!="genre",lambda:play(uri,"play"))
        add("Shuffle + play",can_play and kind!="genre",lambda:play(uri,"replace",True))
        add("Play next",can_play and kind!="genre",lambda:play(uri,"next"))
        add("Add to queue",can_play and kind!="genre",lambda:play(uri,"add"))
        add(f"Play {name} Endless Mix",can_play and seed and "radio_playlist" in providers,lambda:play("radio_playlist://playlist/"+uri,"replace"),"Requires a supported seed and the Endless Mix provider.")
        menu.addSeparator()
        starred=x.get("favorite") is True
        add("★ Remove star" if starred else "☆ Star and add to library",lib,lambda:dispatch("music/favorites/set_item",{"item":uri,"favorite":None if starred else True},after=self.load_library))
        add("Add to library",lib and not saved,lambda:dispatch("music/library/add_item",{"item":uri},f"Add {name} to your library?",after=self.load_library),"Already represented in library." if saved else "")
        add("Copy item URI",enabled,lambda:QApplication.clipboard().setText(uri))
        menu.addSeparator()
        def station():
            if not valid(True):return self.note("Player changed; reopen the item menu.")
            hosts={str(k):v for k,v in self.hosts.items() if k}
            choices=list(hosts)
            labels=[str(hosts[k].get("name",k))+" ["+k+"]" for k in choices]
            selected,ok=QInputDialog.getItem(parent,"AI Radio host","Choose a configured host:",labels,0,False)
            if not ok or selected not in labels:return
            station_name,ok=QInputDialog.getText(parent,"Create AI Radio Station","Station name:",text=name+" Radio")
            if not ok or not station_name.strip():return
            payload={"name":station_name.strip(),"source_playlist_id":str(x["item_id"]),"source_playlist_provider":str(x["provider"]),"host_id":choices[labels.index(selected)],"default_player_id":pid,"max_duration_minutes":0,"shuffle_source_tracks":True}
            if not valid(True) or not confirmed(f"Save AI Radio Station {station_name} using {name}? It will not start playback. Future playback may use configured AI services."):return
            if not valid(True):return self.note("Player changed; reopen the item menu.")
            self.mutate("ai_radio/stations/save",{"station":payload},after=lambda:self.note("AI Radio Station saved. Open AI Radio to find it."))
        add("Create AI Radio Station",enabled and kind=="playlist" and bool(x.get("item_id") and x.get("provider") and self.hosts) and can_play and "ai_radio" in providers,station,"Requires a playlist, configured AI host and available player.")
        def quiz():
            # Read-only capability probes. Creation alone does not start a game.
            if not valid():return self.note("Server changed; reopen the item menu.")
            def types_got(types):
                types=[t for t in types or [] if isinstance(t,str)] if isinstance(types,list) else []
                if not valid() or not types:return self.note("No quiz types available on this server.")
                def options_got(options):
                    if not valid() or not isinstance(options,dict):return self.note("Quiz playback options unavailable.")
                    venues=options.get("venue_players") or []
                    has_venue=options.get("venue_available") and valid(True) and any(v.get("player_id")==pid for v in venues if isinstance(v,dict))
                    modes=(["Venue: "+player_name] if has_venue else [])+(["Remote players"] if options.get("remote_available") else [])
                    if not modes:return self.note("No compatible quiz playback mode for this selection.")
                    chosen,ok=QInputDialog.getItem(parent,"Quiz type","Choose quiz type:",types,0,False)
                    if not ok or chosen not in types:return
                    mode,ok=QInputDialog.getItem(parent,"Quiz playback","Choose playback mode:",modes,0,False)
                    if not ok or mode not in modes:return
                    rounds,ok=QInputDialog.getInt(parent,"Quiz rounds","Number of rounds:",5,1,20,1)
                    if not ok:return
                    venue=mode.startswith("Venue:")
                    if not valid(venue) or not confirmed(f"Create a {rounds}-round {chosen.replace('_',' ')} quiz from {name}? This may replace an existing quiz lobby and use configured AI services. It will not start the game."):return
                    if not valid(venue):return self.note("Player changed; reopen the item menu.")
                    args={"quiz_type":chosen,"round_count":rounds,"source_uris":[uri],"name":name+" Quiz","playback_mode":"venue" if venue else "remote"}
                    if venue:args["venue_player_id"]=pid
                    def created(result):
                        details=result if isinstance(result,dict) else {}
                        join=details.get("join_url")
                        if not join and isinstance(details.get("game"),dict):join=details["game"].get("join_url")
                        QMessageBox.information(parent,"Quiz created","Quiz lobby created. Playback has not started."+("\nJoin URL: "+str(join) if join else "\nUse Music Assistant's quiz host controls to start the lobby."))
                    self.call("music_quiz/create",args,created)
                self.call("music_quiz/playback_options",{},options_got)
            self.call("music_quiz/available_quiz_types",{},types_got)
        add("Create Quiz",enabled and seed and "music_quiz" in providers,quiz,"Requires a compatible media seed and Music Quiz provider.")
        return menu
