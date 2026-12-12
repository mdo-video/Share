"""MDO Share v2. TLS on the local network; explicit receiver consent, batch and SHA-256."""
import hashlib
import ipaddress
import json
import os
import re
import shutil
import socket
import ssl
import tempfile
import threading
import time
import uuid
from datetime import datetime, timedelta, timezone
from pathlib import Path
import psutil

UDP_PORT, TCP_PORT = 47474, 47475
CHUNK, MAX_HEADER, MAX_FILES = 256 * 1024, 65536, 100
MAX_TOTAL = 1 << 40
ACTIVE = ("In corso", "Connessione", "Preparazione", "Attesa conferma")
DATA = Path(os.environ.get("LOCALAPPDATA", str(Path.home() / ".local/share"))) / "MDOShare"


def downloads_dir():
    d = Path.home() / "Downloads" / "MDO Share"
    d.mkdir(parents=True, exist_ok=True)
    return str(d)


def safe(name):
    name = re.sub(r'[\\/:*?"<>|\x00-\x1f]', "_", str(name)).strip(" .")
    stem = name.split(".")[0].upper()
    if not name or stem in {"CON", "PRN", "AUX", "NUL", *("COM"+str(i) for i in range(1,10)), *("LPT"+str(i) for i in range(1,10))}:
        name = "_" + (name or "file")
    return name[:160].rstrip(" .") or "file"


def read_line(s, limit=MAX_HEADER):
    b = bytearray()
    while len(b) < limit:
        x = s.recv(1)
        if not x:
            raise EOFError("Connessione interrotta")
        if x == b"\n":
            return b.decode("utf-8")
        b += x
    raise ValueError("Messaggio troppo grande")


def line(s, data):
    if not isinstance(data, str):
        data = json.dumps(data, ensure_ascii=False, separators=(",", ":"))
    b = data.encode("utf-8")
    if len(b) >= MAX_HEADER:
        raise ValueError("Messaggio troppo grande")
    s.sendall(b + b"\n")


def validate_offer(h):
    if h.get("v") != 2 or h.get("kind") != "offer":
        raise ValueError("Aggiorna MDO Share su entrambi i dispositivi")
    raw = h.get("files")
    if not isinstance(raw, list) or not 1 <= len(raw) <= MAX_FILES:
        raise ValueError("Numero file non valido")
    files = []
    for f in raw:
        size = f["size"]
        if type(size) is not int or size < 0 or size > MAX_TOTAL:
            raise ValueError("Dimensione non valida")
        files.append({"name": safe(f["name"]), "size": size})
    if sum(f["size"] for f in files) > MAX_TOTAL:
        raise ValueError("Trasferimento troppo grande")
    return files


def fingerprint(cert):
    return hashlib.sha256(cert).hexdigest()


def code(fp):
    return fp[:8].upper()


def contexts(directory=DATA):
    from cryptography import x509
    from cryptography.hazmat.primitives import hashes, serialization
    from cryptography.hazmat.primitives.asymmetric import rsa
    from cryptography.x509.oid import NameOID
    directory = Path(directory)
    directory.mkdir(parents=True, exist_ok=True)
    key, cert = directory / "tls.key", directory / "tls.crt"
    if not key.exists() or not cert.exists():
        private = rsa.generate_private_key(public_exponent=65537, key_size=2048)
        name = x509.Name([x509.NameAttribute(NameOID.COMMON_NAME, "MDO Share")])
        now = datetime.now(timezone.utc)
        signed = (x509.CertificateBuilder().subject_name(name).issuer_name(name)
                  .public_key(private.public_key()).serial_number(x509.random_serial_number())
                  .not_valid_before(now-timedelta(days=1)).not_valid_after(now+timedelta(days=3650))
                  .sign(private, hashes.SHA256()))
        key.write_bytes(private.private_bytes(serialization.Encoding.PEM, serialization.PrivateFormat.PKCS8, serialization.NoEncryption()))
        cert.write_bytes(signed.public_bytes(serialization.Encoding.PEM))
        try:
            key.chmod(0o600)
        except OSError:
            pass
    server = ssl.SSLContext(ssl.PROTOCOL_TLS_SERVER)
    server.minimum_version = ssl.TLSVersion.TLSv1_2
    server.load_cert_chain(str(cert), str(key))
    client = ssl.SSLContext(ssl.PROTOCOL_TLS_CLIENT)
    client.check_hostname = False
    client.verify_mode = ssl.CERT_NONE  # explicit certificate pin and out-of-band code below
    client.minimum_version = ssl.TLSVersion.TLSv1_2
    fp = fingerprint(ssl.PEM_cert_to_DER_cert(cert.read_text()))
    return server, client, fp


def addresses():
    result = []
    for name, entries in psutil.net_if_addrs().items():
        if not psutil.net_if_stats().get(name) or not psutil.net_if_stats()[name].isup:
            continue
        for a in entries:
            if a.family == socket.AF_INET and not a.address.startswith(("127.", "169.254.")):
                try:
                    network = ipaddress.IPv4Interface(f"{a.address}/{a.netmask}").network
                    result.append((a.address, str(network.broadcast_address)))
                except (ValueError, TypeError):
                    pass
    return result


def publish(part, directory, name):
    """Reserve a new name exclusively, then atomically replace our empty reservation."""
    stem, ext = os.path.splitext(safe(name))
    for n in range(10000):
        dst = Path(directory) / (stem + (f" ({n})" if n else "") + ext)
        try:
            fd = os.open(dst, os.O_CREAT | os.O_EXCL | os.O_WRONLY, 0o600)
        except FileExistsError:
            continue
        os.close(fd)
        try:
            os.replace(part, dst)
            return str(dst)
        except Exception:
            dst.unlink(missing_ok=True)
            raise
    raise OSError("Troppi file con lo stesso nome")


def receive_file(s, directory, f, progress=lambda n: None):
    fd, part = tempfile.mkstemp(prefix=".mdo-", suffix=".part", dir=directory)
    try:
        h = hashlib.sha256()
        done = 0
        with os.fdopen(fd, "wb") as out:
            while done < f["size"]:
                chunk = s.recv(min(CHUNK, f["size"]-done))
                if not chunk:
                    raise EOFError("File incompleto")
                out.write(chunk)
                h.update(chunk)
                done += len(chunk)
                progress(done)
            out.flush()
        if read_line(s, 100) != h.hexdigest():
            raise ValueError("Verifica SHA-256 non riuscita")
        return publish(part, directory, f["name"])
    finally:
        if os.path.exists(part):
            os.unlink(part)


def send_file(s, path, size, progress=lambda n: None):
    h = hashlib.sha256()
    done = 0
    with open(path, "rb") as f:
        while done < size:
            chunk = f.read(min(CHUNK, size-done))
            if not chunk:
                raise EOFError("Il file è cambiato durante l'invio")
            s.sendall(chunk)
            h.update(chunk)
            done += len(chunk)
            progress(done)
        if f.read(1):
            raise ValueError("Il file è cambiato durante l'invio")
    line(s, h.hexdigest())
    if read_line(s, 100) != "DONE":
        raise IOError("Il destinatario non ha confermato il file")


class Engine:
    def __init__(self, on_change, ask_accept):
        self.lock = threading.RLock()
        self.on_change, self.ask_accept = on_change, ask_accept
        DATA.mkdir(parents=True, exist_ok=True)
        self.settings_path = DATA / "settings.json"
        self.history_path = DATA / "history.json"
        try:
            cfg = json.loads(self.settings_path.read_text(encoding="utf-8"))
        except Exception:
            cfg = {}
        self.id = cfg.get("id") or str(uuid.uuid4())
        self.name = cfg.get("name") or socket.gethostname()
        self.visible = bool(cfg.get("visible", True))
        self.server_ctx, self.client_ctx, self.fp = contexts()
        self.peers, self.transfers, self.sockets, self.cancelled = {}, [], {}, set()
        self.error = ""
        self.started = False
        self.last = {}
        self.incoming_gate = threading.BoundedSemaphore(1)
        try:
            self.transfers = json.loads(self.history_path.read_text(encoding="utf-8"))[:100]
        except Exception:
            pass
        self.save_settings()

    def save_settings(self):
        try:
            tmp = self.settings_path.with_suffix(".tmp")
            tmp.write_text(json.dumps({"id": self.id, "name": self.name, "visible": self.visible}), encoding="utf-8")
            os.replace(tmp, self.settings_path)
        except OSError:
            pass

    def set_name(self, name):
        self.name = str(name).strip()[:60] or socket.gethostname()
        self.save_settings()
        self.on_change()

    def set_visible(self, visible):
        self.visible = bool(visible)
        self.save_settings()
        self.on_change()

    def start(self):
        if self.started:
            return
        self.started = True
        for fn in (self._announce, self._listen, self._serve, self._expire):
            threading.Thread(target=fn, daemon=True).start()

    def _problem(self, text):
        self.error = text
        self.on_change()

    def _hello(self):
        return {"v": 2, "id": self.id, "name": self.name, "type": "pc", "port": TCP_PORT, "fp": self.fp}

    def _announce(self):
        with socket.socket(socket.AF_INET, socket.SOCK_DGRAM) as s:
            s.setsockopt(socket.SOL_SOCKET, socket.SO_BROADCAST, 1)
            while True:
                if self.visible:
                    msg = json.dumps(self._hello()).encode()
                    for a in {"255.255.255.255", *(b for _, b in addresses())}:
                        try:
                            s.sendto(msg, (a, UDP_PORT))
                        except OSError:
                            pass
                time.sleep(2)

    def _listen(self):
        while True:
            try:
                with socket.socket(socket.AF_INET, socket.SOCK_DGRAM) as s:
                    s.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1)
                    s.bind(("", UDP_PORT))
                    while True:
                        data, addr = s.recvfrom(4096)
                        try:
                            self._peer(json.loads(data.decode()), addr[0])
                        except (ValueError, KeyError, TypeError):
                            pass
            except OSError:
                self._problem("Scoperta non disponibile: verifica firewall e rete.")
                time.sleep(3)

    def _peer(self, j, ip, manual=False):
        if j.get("v") != 2 or j.get("id") == self.id or j.get("port") != TCP_PORT:
            return
        fp = str(j.get("fp", "")).lower()
        if not re.fullmatch(r"[0-9a-f]{64}", fp):
            return
        p = {"id": str(j["id"])[:100], "name": str(j["name"])[:60], "type": str(j.get("type","")),
             "ip": ip, "port": TCP_PORT, "fp": fp, "seen": time.time(), "manual": manual}
        with self.lock:
            self.peers[p["id"]] = p
        self.on_change()

    def connect(self, ip):
        def work():
            try:
                ipstr = str(ipaddress.IPv4Address(ip.strip()))
                with self._connect({"ip": ipstr, "port": TCP_PORT}, None) as s:
                    line(s, {"v": 2, "kind": "probe"})
                    j = json.loads(read_line(s))
                    actual = fingerprint(s.getpeercert(binary_form=True))
                    if j.get("fp") != actual:
                        raise ValueError("Identità del dispositivo non valida")
                    self._peer(j, ipstr, True)
                self.error = ""
            except Exception:
                self._problem("Connessione non riuscita. Apri MDO Share sul destinatario, rendilo visibile e verifica IP e firewall.")
        threading.Thread(target=work, daemon=True).start()

    def _expire(self):
        while True:
            time.sleep(2)
            with self.lock:
                old = [k for k,p in self.peers.items() if time.time()-p["seen"] > (120 if p.get("manual") else 12)]
                for k in old:
                    del self.peers[k]
            if old:
                self.on_change()

    def peer_list(self):
        with self.lock:
            return sorted((dict(p) for p in self.peers.values()), key=lambda p:p["name"].lower())

    def snapshot(self):
        with self.lock:
            return [dict(t) for t in self.transfers]

    def _serve(self):
        while True:
            try:
                with socket.socket(socket.AF_INET, socket.SOCK_STREAM) as ss:
                    ss.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1)
                    ss.bind(("", TCP_PORT))
                    ss.listen(8)
                    while True:
                        c, _ = ss.accept()
                        threading.Thread(target=self._receive, args=(c,), daemon=True).start()
            except OSError:
                self._problem("Ricezione non disponibile: porta TCP 47475 occupata o bloccata.")
                time.sleep(3)

    def _receive(self, raw):
        if not self.visible or not self.incoming_gate.acquire(blocking=False):
            raw.close()
            return
        t = None
        try:
            with raw:
                raw.settimeout(10)
                with self.server_ctx.wrap_socket(raw, server_side=True) as s:
                    h = json.loads(read_line(s))
                    if h.get("v") == 2 and h.get("kind") == "probe":
                        line(s, self._hello())
                        return
                    files = validate_offer(h)
                    frm = str(h.get("from", "Dispositivo"))[:60]
                    size = sum(f["size"] for f in files)
                    name = files[0]["name"] if len(files)==1 else f"{len(files)} file"
                    if shutil.disk_usage(downloads_dir()).free < size:
                        line(s, "SPACE")
                        return
                    s.settimeout(90)
                    if not self.ask_accept(frm, name, size, files, code(self.fp)) or not self.visible:
                        line(s, "NO")
                        return
                    line(s, "OK")
                    s.settimeout(45)
                    t = self._new(name, size, True, frm, len(files))
                    self._socket(t,s)
                    done = 0
                    for f in files:
                        dest = receive_file(s, downloads_dir(), f, lambda n: self._prog(t,done+n))
                        done += f["size"]
                        t["paths"].append(dest)
                        self._prog(t,done)
                        line(s, "DONE")
                    self._fin(t, "Completato")
        except Exception as e:
            if t:
                self._fin(t, "Annullato" if t["id"] in self.cancelled else "Errore", str(e))
        finally:
            self.incoming_gate.release()

    def _connect(self, peer, t):
        raw = socket.create_connection((peer["ip"], TCP_PORT), timeout=7)
        try:
            if t:
                self._socket(t,raw)
            raw.settimeout(12)
            s = self.client_ctx.wrap_socket(raw, server_hostname=None)
            fp = fingerprint(s.getpeercert(binary_form=True))
            if peer.get("fp") and peer["fp"] != fp:
                s.close()
                raise ValueError("Identità cambiata: seleziona di nuovo il dispositivo")
            if t:
                self._socket(t,s)
            return s
        except Exception:
            raw.close()
            raise

    def send(self, peer, path):
        self.send_many(peer, [path])

    def send_many(self, peer, paths):
        if paths:
            threading.Thread(target=self._send_many, args=(dict(peer),list(paths)), daemon=True).start()

    def _send_many(self, peer, paths):
        t = self._new(os.path.basename(paths[0]) if len(paths)==1 else f"{len(paths)} file",0,False,peer["name"],len(paths))
        try:
            files = [{"name":safe(os.path.basename(p)), "size":os.path.getsize(p)} for p in paths]
            validate_offer({"v":2,"kind":"offer","files":files})
            t["size"] = sum(f["size"] for f in files)
            self._state(t,"Connessione")
            with self._connect(peer,t) as s:
                s.settimeout(95)
                t["code"] = code(fingerprint(s.getpeercert(binary_form=True)))
                self._state(t,"Attesa conferma")
                line(s, {"v":2,"kind":"offer","from":self.name,"files":files})
                response = read_line(s,100)
                if response == "NO":
                    self._fin(t,"Rifiutato")
                    return
                if response == "SPACE":
                    raise IOError("Spazio insufficiente sul destinatario")
                if response != "OK":
                    raise IOError("Il destinatario non è disponibile")
                self._state(t,"In corso")
                s.settimeout(45)
                done = 0
                for path,f in zip(paths,files):
                    send_file(s,path,f["size"],lambda n:self._prog(t,done+n))
                    done += f["size"]
                    self._prog(t,done)
                self._fin(t,"Completato")
        except Exception as e:
            self._fin(t,"Annullato" if t["id"] in self.cancelled else "Errore",str(e))

    def _new(self, name, size, incoming, peer, count):
        t = {"id":str(uuid.uuid4()),"name":name,"size":size,"done":0,"incoming":incoming,"peer":peer,
             "state":"Preparazione","count":count,"code":"","error":"","paths":[]}
        with self.lock:
            self.transfers.insert(0,t)
        self.on_change()
        return t

    def _state(self,t,state):
        with self.lock:
            t["state"]=state
        self.on_change()

    def _socket(self,t,s):
        with self.lock:
            if t["id"] in self.cancelled:
                s.close()
                raise IOError("Annullato")
            self.sockets[t["id"]]=s

    def cancel(self, ident):
        with self.lock:
            self.cancelled.add(ident)
            s=self.sockets.get(ident)
        if s:
            try:
                s.shutdown(socket.SHUT_RDWR)
            except OSError:
                pass
            s.close()

    def _prog(self,t,done):
        with self.lock:
            t["done"]=done
            now=time.monotonic()
            update=now-self.last.get(t["id"],0)>.15 or done>=t["size"]
            if update:
                self.last[t["id"]]=now
        if update:
            self.on_change()

    def _fin(self,t,state,error=""):
        with self.lock:
            t["state"]=state
            t["error"]=error[:240]
            self.sockets.pop(t["id"],None)
            self.cancelled.discard(t["id"])
            self.last.pop(t["id"],None)
            finished=[x for x in self.transfers if x["state"] not in ACTIVE][:100]
            self.transfers=[x for x in self.transfers if x["state"] in ACTIVE]+finished
            try:
                tmp=self.history_path.with_suffix(".tmp")
                tmp.write_text(json.dumps(finished,ensure_ascii=False),encoding="utf-8")
                os.replace(tmp,self.history_path)
            except OSError:
                pass
        self.on_change()
