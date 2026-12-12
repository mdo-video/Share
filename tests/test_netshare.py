import hashlib
import json
import socket
import tempfile
import threading
import unittest
from pathlib import Path
import sys
sys.path.insert(0,str(Path(__file__).resolve().parents[1]/"source/windows"))
import netshare as n


class ProtocolTest(unittest.TestCase):
    def setUp(self):
        self.temp=tempfile.TemporaryDirectory()
        self.root=Path(self.temp.name)
        self.server,self.client,self.fp=n.contexts(self.root/"cert")

    def tearDown(self):
        self.temp.cleanup()

    def pair(self,server_fn,client_fn):
        listener=socket.socket()
        listener.bind(("127.0.0.1",0))
        listener.listen(1)
        errors=[]
        def serve():
            try:
                raw,_=listener.accept()
                with raw:
                    raw.settimeout(8)
                    with self.server.wrap_socket(raw,server_side=True) as s:
                        n.line(s,"READY")
                        server_fn(s)
            except BaseException as e:
                errors.append(e)
            finally:
                listener.close()
        t=threading.Thread(target=serve,daemon=True)
        t.start()
        try:
            with socket.create_connection(listener.getsockname(),timeout=8) as raw:
                raw.settimeout(8)
                with self.client.wrap_socket(raw,server_hostname=None) as s:
                    self.assertEqual(n.fingerprint(s.getpeercert(binary_form=True)),self.fp)
                    self.assertEqual(n.read_line(s,100),"READY")
                    client_fn(s)
        finally:
            t.join(12)
        self.assertFalse(t.is_alive(),"receiver did not exit")
        if errors:
            raise errors[0]

    def test_batch_tls_integrity_zero_and_duplicate(self):
        directory=self.root/"received"
        directory.mkdir()
        (directory/"foto.bin").write_bytes(b"existing")
        files=[("foto.bin",b"\x00\x01"+b"abc"*300000),("vuoto.txt",b""),("caffè.txt","caffè".encode())]
        offer={"v":2,"kind":"offer","from":"Android","files":[{"name":name,"size":len(data)} for name,data in files]}
        sent=[]
        for i,(name,data) in enumerate(files):
            p=self.root/f"source-{i}"
            p.write_bytes(data)
            sent.append(p)
        received=[]
        def server(s):
            fs=n.validate_offer(json.loads(n.read_line(s)))
            self.assertEqual(len(fs),3)
            n.line(s,"OK")
            for f in fs:
                received.append(n.receive_file(s,directory,f))
                n.line(s,"DONE")
        def client(s):
            n.line(s,offer)
            self.assertEqual(n.read_line(s),"OK")
            for p,f in zip(sent,offer["files"]):
                n.send_file(s,p,f["size"])
        self.pair(server,client)
        self.assertEqual((directory/"foto.bin").read_bytes(),b"existing")
        self.assertEqual(Path(received[0]).name,"foto (1).bin")
        for p,(_,data) in zip(received,files):
            self.assertEqual(Path(p).read_bytes(),data)
        self.assertFalse(list(directory.glob("*.part")))

    def test_corrupt_hash_cleans_partial(self):
        directory=self.root/"received"
        directory.mkdir()
        def server(s):
            with self.assertRaises(ValueError):
                n.receive_file(s,directory,{"name":"bad.txt","size":3})
            n.line(s,"REJECTED")
        def client(s):
            s.sendall(b"bad")
            n.line(s,"0"*64)
            self.assertEqual(n.read_line(s,100),"REJECTED")
        self.pair(server,client)
        self.assertEqual(list(directory.iterdir()),[])

    def test_truncated_cleans_partial(self):
        directory=self.root/"received"
        directory.mkdir()
        received = threading.Event()
        def server(s):
            with self.assertRaises((EOFError, OSError)):
                n.receive_file(s,directory,{"name":"bad.txt","size":20},lambda done: received.set() if done==3 else None)
        def client(s):
            s.sendall(b"abc")
            self.assertTrue(received.wait(5),"Receiver must read partial payload before disconnect")
            s.shutdown(socket.SHUT_WR)
        self.pair(server,client)
        self.assertEqual(list(directory.iterdir()),[])

    def test_reject_does_not_send_file(self):
        def server(s):
            n.validate_offer(json.loads(n.read_line(s)))
            n.line(s,"NO")
        def client(s):
            n.line(s,{"v":2,"kind":"offer","files":[{"name":"x","size":2}]})
            self.assertEqual(n.read_line(s),"NO")
        self.pair(server,client)

    def test_invalid_offer_and_names(self):
        for size in [-1,1.2,True,1<<41]:
            with self.assertRaises(ValueError):
                n.validate_offer({"v":2,"kind":"offer","files":[{"name":"x","size":size}]})
        self.assertNotIn("/",n.safe("../../bad"))
        self.assertNotIn("\\",n.safe(r"..\bad"))
        self.assertEqual(n.safe("CON.txt"),"_CON.txt")
        self.assertEqual(n.safe("..."),"_file")
        self.assertEqual(len(n.code(self.fp)),8)


if __name__=="__main__":
    unittest.main()
