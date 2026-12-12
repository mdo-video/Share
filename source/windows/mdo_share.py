import os
import queue
import threading
import time
from tkinter import filedialog, messagebox
import customtkinter as ctk
from tkinterdnd2 import DND_FILES, TkinterDnD
import _version
import updater
from netshare import Engine, addresses, downloads_dir, ACTIVE

BG,SURF,SURF2,LINE="#101722","#1A2434","#25364B","#37485F"
TEXT,MUTED,ACC,INK="#EDF2FC","#B4C0D4","#AFC7FF","#142C56"


def fmt(b):
    for n,label in [(1<<30,"GB"),(1<<20,"MB"),(1<<10,"KB")]:
        if b>=n:
            return f"{b/n:.1f} {label}".replace(".",",")
    return f"{b} B"


class App(ctk.CTk,TkinterDnD.DnDWrapper):
    def __init__(self):
        super().__init__()
        ctk.set_appearance_mode("dark")
        self.title("MDO Share")
        self.geometry("1080x700")
        self.minsize(720,520)
        self.configure(fg_color=BG)
        self.events=queue.Queue()
        self.pending=[]
        self.page="Home"
        self.last_peers=None
        self.last_transfers=None
        self.info=None
        self.cards={}
        self.engine=Engine(lambda:self.events.put(("refresh",None)),self.ask_accept)
        self.grid_columnconfigure(1,weight=1)
        self.grid_rowconfigure(0,weight=1)
        side=ctk.CTkFrame(self,fg_color=SURF,corner_radius=0,width=190)
        side.grid(row=0,column=0,sticky="nsew")
        side.grid_propagate(False)
        self.label(side,"MDO Share",22,True).pack(anchor="w",padx=20,pady=(24,4))
        self.label(side,"Condivisione locale",12,muted=True).pack(anchor="w",padx=20,pady=(0,22))
        self.nav={}
        for name in ("Home","Cronologia","Impostazioni"):
            b=self.button(side,name,lambda n=name:self.show(n),secondary=True)
            b.configure(anchor="w")
            b.pack(fill="x",padx=12,pady=4)
            self.nav[name]=b
        self.label(side,_version.VERSION,12,muted=True).pack(side="bottom",anchor="w",padx=20,pady=20)
        self.body=ctk.CTkFrame(self,fg_color=BG)
        self.body.grid(row=0,column=1,sticky="nsew",padx=20,pady=16)
        self.body.grid_columnconfigure(0,weight=1)
        self.body.grid_rowconfigure(2,weight=1)
        self.head=self.label(self.body,"Share",30,True)
        self.head.grid(row=0,column=0,sticky="w")
        self.notice=self.label(self.body,"",13,muted=True,wrap=580)
        self.notice.grid(row=1,column=0,sticky="ew",pady=(4,8))
        self.pages={}
        for name in self.nav:
            page=ctk.CTkScrollableFrame(self.body,fg_color=BG,corner_radius=0)
            page.grid(row=2,column=0,sticky="nsew")
            self.pages[name]=page
        self.build_home()
        self.build_history()
        self.build_settings()
        self.show("Home")
        try:
            self.TkdndVersion=TkinterDnD._require(self)
            self.drop_target_register(DND_FILES)
            self.dnd_bind("<<Drop>>",self.drop_files)
        except Exception:
            pass
        self.engine.start()
        self.after(120,self.tick)
        self.check_update(True)

    def label(self,parent,text,size=14,bold=False,muted=False,wrap=0):
        return ctk.CTkLabel(parent,text=text,text_color=MUTED if muted else TEXT,
                            font=ctk.CTkFont(size=size,weight="bold" if bold else "normal"),
                            justify="left",wraplength=wrap,anchor="w")
    def button(self,parent,text,command,secondary=False,**kw):
        return ctk.CTkButton(parent,text=text,command=command,height=42,corner_radius=16,
                             fg_color=SURF2 if secondary else ACC,text_color=TEXT if secondary else INK,
                             hover_color=LINE if secondary else "#91B1F7",**kw)
    def panel(self,parent):
        f=ctk.CTkFrame(parent,fg_color=SURF,border_color=LINE,border_width=1,corner_radius=22)
        f.pack(fill="x",pady=6,padx=2)
        return f
    def title_section(self,parent,text):
        self.label(parent,text,18,True).pack(anchor="w",padx=4,pady=(16,5))

    def build_home(self):
        p=self.pages["Home"]
        card=self.panel(p)
        top=ctk.CTkFrame(card,fg_color="transparent")
        top.pack(fill="x",padx=16,pady=(14,4))
        top.grid_columnconfigure(0,weight=1)
        self.device=self.label(top,self.engine.name,22,True)
        self.device.grid(row=0,column=0,sticky="w")
        self.visible=ctk.BooleanVar(value=self.engine.visible)
        ctk.CTkSwitch(top,text="Visibile",variable=self.visible,progress_color=ACC,
                      command=lambda:self.engine.set_visible(self.visible.get())).grid(row=0,column=1,sticky="e")
        self.ip_label=self.label(card,"",13,muted=True)
        self.ip_label.pack(anchor="w",padx=16,pady=(0,12))
        actions=ctk.CTkFrame(card,fg_color="transparent")
        actions.pack(fill="x",padx=16,pady=(0,14))
        actions.grid_columnconfigure((0,1),weight=1)
        self.button(actions,"Seleziona file",self.pick).grid(row=0,column=0,sticky="ew",padx=(0,5))
        self.button(actions,"Connetti via IP",self.manual,secondary=True).grid(row=0,column=1,sticky="ew",padx=(5,0))
        self.pending_label=self.label(card,"Trascina file qui oppure selezionali",13,muted=True,wrap=500)
        self.pending_label.pack(anchor="w",padx=16,pady=(0,10))
        self.clear=self.button(card,"Svuota selezione",self.clear_pending,True)
        self.title_section(p,"Dispositivi vicini")
        self.peerbox=ctk.CTkFrame(p,fg_color="transparent")
        self.peerbox.pack(fill="x")
        self.title_section(p,"Trasferimenti recenti")
        self.recent=ctk.CTkFrame(p,fg_color="transparent")
        self.recent.pack(fill="x")

    def build_history(self):
        p=self.pages["Cronologia"]
        self.button(p,"Apri cartella ricevuti",lambda:os.startfile(downloads_dir()),True).pack(anchor="w",pady=6)
        self.history=ctk.CTkFrame(p,fg_color="transparent")
        self.history.pack(fill="x")

    def build_settings(self):
        p=self.pages["Impostazioni"]
        card=self.panel(p)
        self.label(card,"Identità dispositivo",18,True).pack(anchor="w",padx=16,pady=(14,6))
        self.name=ctk.CTkEntry(card,height=42,corner_radius=14)
        self.name.insert(0,self.engine.name)
        self.name.pack(fill="x",padx=16,pady=4)
        self.button(card,"Salva nome",lambda:self.engine.set_name(self.name.get())).pack(anchor="w",padx=16,pady=(4,16))
        card=self.panel(p)
        self.label(card,"Ricezione e privacy",18,True).pack(anchor="w",padx=16,pady=(14,4))
        self.label(card,"I file viaggiano nella rete locale via TLS. Prima di accettare, confronta il codice sui due dispositivi. Nessun server cloud.",13,muted=True,wrap=480).pack(fill="x",padx=16,pady=4)
        self.label(card,"Per ricevere, tieni Share aperto e visibile. Se i dispositivi non si trovano, usa l'IP e verifica il firewall di Windows sulla rete privata.",13,muted=True,wrap=480).pack(fill="x",padx=16,pady=(4,16))
        card=self.panel(p)
        self.label(card,"Aggiornamenti",18,True).pack(anchor="w",padx=16,pady=(14,4))
        self.label(card,"Versione "+_version.VERSION,13,muted=True).pack(anchor="w",padx=16)
        self.status=self.label(card,"",13,muted=True)
        self.status.pack(anchor="w",padx=16)
        self.button(card,"Controlla aggiornamenti",lambda:self.check_update(False),True).pack(anchor="w",padx=16,pady=10)
        self.update_button=self.button(card,"Installa aggiornamento",self.do_update)
        self.update_bar=ctk.CTkProgressBar(card,progress_color=ACC,fg_color=SURF2)
        self.update_bar.set(0)

    def show(self,name):
        self.page=name
        self.pages[name].tkraise()
        self.head.configure(text="Share" if name=="Home" else name)
        for n,b in self.nav.items():
            b.configure(fg_color=ACC if n==name else SURF2,text_color=INK if n==name else TEXT)

    def pick(self,peer=None):
        paths=filedialog.askopenfilenames(title="Seleziona file da condividere")
        if not paths:
            return
        if peer is not None:
            self.engine.send_many(peer,paths)
        else:
            self.select_files(paths)
    def drop_files(self,event):
        self.select_files([p for p in self.tk.splitlist(event.data) if os.path.isfile(p)])
    def select_files(self,paths):
        self.pending=list(dict.fromkeys(paths))
        self.pending_label.configure(text=f"{len(self.pending)} file pronti · scegli il destinatario")
        self.clear.pack(anchor="w",padx=16,pady=(0,12))
        self.show("Home")
    def clear_pending(self):
        self.pending=[]
        self.clear.pack_forget()
        self.pending_label.configure(text="Trascina file qui oppure selezionali")
    def send_to(self,peer):
        if self.pending:
            self.engine.send_many(peer,self.pending)
            self.clear_pending()
        else:
            self.pick(peer)
    def manual(self):
        dialog=ctk.CTkInputDialog(text="Indirizzo IPv4 mostrato sull'altro dispositivo",title="Connetti via IP")
        ip=dialog.get_input()
        if ip:
            self.notice.configure(text="Connessione in corso…")
            self.engine.connect(ip)

    def render_peers(self):
        peers=self.engine.peer_list()
        key=[(p["id"],p["name"],p["ip"],p["type"]) for p in peers]
        if key==self.last_peers:
            return
        self.last_peers=key
        for child in self.peerbox.winfo_children():
            child.destroy()
        if not peers:
            card=self.panel(self.peerbox)
            self.label(card,"Nessun dispositivo rilevato",15,True).pack(anchor="w",padx=16,pady=(12,4))
            self.label(card,"Apri Share aggiornato sull'altro dispositivo. Usa la stessa rete Wi-Fi o hotspot; prova l'IP se necessario.",13,muted=True,wrap=480).pack(fill="x",padx=16,pady=(0,14))
        for p in peers:
            card=self.panel(self.peerbox)
            row=ctk.CTkFrame(card,fg_color="transparent")
            row.pack(fill="x",padx=14,pady=12)
            row.grid_columnconfigure(0,weight=1)
            self.label(row,p["name"],16,True).grid(row=0,column=0,sticky="w")
            self.label(row,p["ip"]+" · "+("Computer" if p["type"]=="pc" else "Android"),12,muted=True).grid(row=1,column=0,sticky="w")
            self.button(row,"Invia",lambda peer=p:self.send_to(peer),width=90).grid(row=0,column=1,rowspan=2,padx=(12,0))

    def make_card(self,parent,t):
        card=self.panel(parent)
        row=ctk.CTkFrame(card,fg_color="transparent")
        row.pack(fill="x",padx=14,pady=(12,2))
        row.grid_columnconfigure(0,weight=1)
        name=self.label(row,t["name"],16,True,wrap=380)
        name.grid(row=0,column=0,sticky="w")
        cancel=self.button(row,"Annulla",lambda:self.engine.cancel(t["id"]),True,width=80)
        info=self.label(card,"",13,muted=True,wrap=460)
        info.pack(fill="x",padx=14,pady=2)
        detail=self.label(card,"",13,muted=True,wrap=460)
        detail.pack(fill="x",padx=14,pady=2)
        bar=ctk.CTkProgressBar(card,progress_color=ACC,fg_color=SURF2,height=7)
        bar.pack(fill="x",padx=14,pady=(6,12))
        openbtn=self.button(card,"Apri file ricevuto",lambda:None,True)
        return card,cancel,info,detail,bar,openbtn

    def render_transfers(self):
        entries=self.engine.snapshot()
        for parent,seq in [(self.recent,entries[:8]),(self.history,entries)]:
            k=str(parent)
            cards=self.cards.setdefault(k,{})
            order=[t["id"] for t in seq]
            if list(cards)!=order:
                for child in parent.winfo_children():
                    child.destroy()
                cards.clear()
                if not seq:
                    self.label(parent,"Nessun trasferimento",13,muted=True).pack(anchor="w",pady=6)
                for t in seq:
                    cards[t["id"]]=self.make_card(parent,t)
            for t in seq:
                card,cancel,info,detail,bar,openbtn=cards[t["id"]]
                p=1 if t["state"]=="Completato" else min(1,t["done"]/max(1,t["size"]))
                info.configure(text=f"{'Da' if t['incoming'] else 'A'} {t['peer']} · {fmt(t['size'])} · {t['state']}"+(f" · {int(p*100)}%" if t["state"]=="In corso" else ""))
                detail.configure(text=("Confronta il codice: "+t.get("code","") if t["state"]=="Attesa conferma" else t.get("error","")))
                bar.set(p)
                if t["state"] in ACTIVE:
                    cancel.grid(row=0,column=1,padx=(8,0))
                else:
                    cancel.grid_forget()
                paths=t.get("paths",[])
                if paths:
                    openbtn.configure(text="Apri file ricevuto" if len(paths)==1 else "Apri cartella ricevuti",
                                      command=lambda paths=paths:os.startfile(paths[0] if len(paths)==1 and os.path.exists(paths[0]) else downloads_dir()))
                    if not openbtn.winfo_manager():
                        openbtn.pack(anchor="w",padx=14,pady=(0,12))
                else:
                    openbtn.pack_forget()

    def ask_accept(self,frm,name,size,files,code):
        ev,res=threading.Event(),[False]
        self.events.put(("offer",(frm,name,size,files,code,ev,res)))
        ev.wait(60)
        return res[0]
    def offer(self,data):
        frm,name,size,files,code,ev,res=data
        if ev.is_set():
            return
        w=ctk.CTkToplevel(self)
        w.title("Richiesta di ricezione")
        w.configure(fg_color=BG)
        w.geometry("460x430")
        w.transient(self)
        w.attributes("-topmost",True)
        self.label(w,frm+" vuole inviarti file",20,True,wrap=410).pack(fill="x",padx=20,pady=(20,4))
        self.label(w,f"{len(files)} file · {fmt(size)}",14,muted=True).pack(anchor="w",padx=20)
        self.label(w,"Codice destinatario: "+code,23,True).pack(anchor="w",padx=20,pady=(12,4))
        self.label(w,"Accetta solo se il codice coincide con quello mostrato al mittente.",13,muted=True,wrap=410).pack(fill="x",padx=20)
        listing=ctk.CTkScrollableFrame(w,fg_color=SURF,corner_radius=14)
        listing.pack(fill="both",expand=True,padx=20,pady=12)
        for f in files:
            self.label(listing,f["name"]+" · "+fmt(f["size"]),13,wrap=360).pack(anchor="w")
        buttons=ctk.CTkFrame(w,fg_color="transparent")
        buttons.pack(fill="x",padx=20,pady=(0,18))
        def done(v):
            if not ev.is_set():
                res[0]=v
                ev.set()
            w.destroy()
        self.button(buttons,"Rifiuta",lambda:done(False),True).pack(side="left",fill="x",expand=True,padx=(0,5))
        self.button(buttons,"Accetta",lambda:done(True)).pack(side="left",fill="x",expand=True,padx=(5,0))
        w.protocol("WM_DELETE_WINDOW",lambda:done(False))
        w.after(59000,lambda:done(False) if w.winfo_exists() else None)

    def tick(self):
        dirty=False
        for _ in range(300):
            try:
                typ,data=self.events.get_nowait()
            except queue.Empty:
                break
            if typ=="refresh":
                dirty=True
            elif typ=="offer":
                self.offer(data)
            elif typ=="update":
                self._checked(*data)
            elif typ=="progress":
                self.update_bar.set(data)
            elif typ=="update_error":
                self.status.configure(text=data)
                self.update_button.configure(state="normal")
            elif typ=="close":
                self.destroy()
                return
        if dirty or self.last_peers is None:
            self.render_peers()
            self.render_transfers()
        self.device.configure(text=self.engine.name)
        self.ip_label.configure(text="IP · "+(" · ".join(a for a,_ in addresses()) or "Nessuna rete IPv4"))
        if self.engine.error:
            self.notice.configure(text=self.engine.error)
        elif self.engine.peer_list():
            self.notice.configure(text="Connesso alla rete locale")
        else:
            self.notice.configure(text="Apri Share sugli altri dispositivi")
        self.after(250,self.tick)

    def check_update(self,silent):
        if not silent:
            self.status.configure(text="Controllo in corso…")
        threading.Thread(target=lambda:self.events.put(("update",(updater.check(),silent))),daemon=True).start()
    def _checked(self,info,silent):
        self.info=info
        if info:
            self.status.configure(text="Disponibile "+info["version"])
            self.update_button.pack(anchor="w",padx=16,pady=(0,16))
        elif not silent:
            self.status.configure(text="Nessun aggiornamento rilevato")
    def do_update(self):
        self.update_button.configure(state="disabled")
        self.update_bar.pack(fill="x",padx=16,pady=12)
        def work():
            try:
                p=updater.download(self.info,lambda v:self.events.put(("progress",v)))
                if updater.apply_and_restart(p):
                    self.events.put(("close",None))
                else:
                    self.events.put(("update_error","Scaricato; installa manualmente."))
            except Exception:
                self.events.put(("update_error","Download non riuscito"))
        threading.Thread(target=work,daemon=True).start()


if __name__=="__main__":
    App().mainloop()
