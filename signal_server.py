#!/usr/bin/env python3
"""Local Lab rendezvous service. Python 3.9+ standard library, optional authenticated ciphertext relay."""
import argparse, base64, http.server, re, socket, ssl, struct, threading, time
import secrets, hmac, os, subprocess, shutil
import hashlib, urllib.request
from pathlib import Path

def identity(port,home=None):
    directory=(home or Path.home())/".local-lab"
    directory.mkdir(mode=0o700,exist_ok=True)
    path=directory/("relay-%d.key"%port)
    try:
        with os.fdopen(os.open(path,os.O_CREAT|os.O_EXCL|os.O_WRONLY,0o600),"w") as out:
            out.write(secrets.token_urlsafe(24))
    except FileExistsError:
        pass
    seed=path.read_text().strip()
    if not re.fullmatch("[A-Za-z0-9_-]{32}",seed):raise ValueError("Invalid relay identity; restore "+str(path))
    return seed

def announcement(seed,url,access):
    from cryptography.hazmat.primitives.ciphers.aead import AESGCM
    def derive(label):return hashlib.sha256(("lab42/"+label+"/"+seed).encode()).digest()
    topic="lab42-"+derive("topic").hex()[:40]
    nonce=secrets.token_bytes(12)
    plain=("%d %s %s"%(time.time_ns()//1000000,url,access)).encode()
    enc=AESGCM(derive("record")).encrypt(nonce,plain,topic.encode())
    return topic,base64.urlsafe_b64encode(nonce+enc)

def advertise(seed,url,access):
    backoff=10
    while True:
        try:
            topic,body=announcement(seed,url,access)
            req=urllib.request.Request("https://ntfy.sh/"+topic,data=body,headers={"Content-Type":"text/plain"})
            with urllib.request.urlopen(req,timeout=12) as resp:
                if resp.status!=200:raise OSError("status")
            print("自動検索の登録完了。新規作成・旧トークの移行用（秘密）\nLAB42-"+seed,flush=True)
            backoff=10
            time.sleep(3600)
        except Exception as exc:
            print("自動検索の登録を再試行します",type(exc).__name__,getattr(exc,"code",""),flush=True)
            time.sleep(backoff)
            backoff=min(backoff*2,300)

LIMIT = 65536
TTL = 180
lock = threading.Lock()
slots = {}
frames = {}
rates = {}
def allowed(ip, kind, cap):
    now = time.monotonic()
    with lock:
        if len(rates) > 4096:
            for key in list(rates):
                if now-rates[key][0] > 10: del rates[key]
            if len(rates)>4096: return False
        t,count = rates.get((ip,kind),(now,0))
        if now-t > 10: t,count=now,0
        if count>=cap:return False
        rates[ip,kind]=t,count+1
        return True

def clean():
    with lock:
        for key in list(slots):
            if time.monotonic()-slots[key][0]>=TTL: del slots[key]

        for key in list(frames):
            if time.monotonic()-frames[key][0]>=30: del frames[key]

class Rendezvous(http.server.BaseHTTPRequestHandler):
    server_version="LocalLab/1"
    sys_version=""
    def log_message(self,*a): pass
    def setup(self):
        self.request.settimeout(7)
        super().setup()
    def send(self,code,body=b""):
        self.send_response(code)
        self.send_header("Content-Type","application/octet-stream" if self.command=="POST" else "text/plain; charset=utf-8")
        self.send_header("Cache-Control","no-store")
        self.send_header("Content-Length",str(len(body)))
        self.end_headers()
        self.wfile.write(body)
    def dispatch(self,put):
        if not allowed(self.client_address[0],"http",250):return self.send(429)
        if not put and self.path=="/health":return self.send(200,b"Local Lab OK\n")
        if self.server.access:return self.send(404)
        if not re.fullmatch(r"/v1/[a-f0-9]{64}/[ab]",self.path): return self.send(404)
        if put:
            try: length=int(self.headers.get("Content-Length","-1"))
            except ValueError: return self.send(400)
            if not 40<=length<=LIMIT:return self.send(413)
            data=self.rfile.read(length)
            if len(data)!=length or not re.fullmatch(rb"[A-Za-z0-9_-]+",data):return self.send(400)
        with lock:
            if put:
                if self.path not in slots and len(slots)>=1024:code,data=503,b""
                else:slots[self.path]=(time.monotonic(),data);code,data=204,b""
            else:
                stamp,data=slots.get(self.path,(0,b""))
                if time.monotonic()-stamp>=TTL:data=b""
                code=200 if data else 204
        self.send(code,data)
    def do_POST(self):
        if not self.server.access or not re.fullmatch(r"/v2/[a-f0-9]{64}/[ab]",self.path):
            return self.send(404)
        if not allowed(self.client_address[0],"relay",600):return self.send(429)
        if not hmac.compare_digest(self.headers.get("Authorization","").encode("utf8"),
                                   ("Bearer "+self.server.access).encode("ascii")):
            return self.send(403)
        try:length=int(self.headers.get("Content-Length","-1"))
        except ValueError:return self.send(400)
        if not 28<=length<=24832:return self.send(413)
        data=self.rfile.read(length)
        if len(data)!=length:return self.send(400)
        other=self.path[:-1]+("b" if self.path.endswith("a") else "a")
        with lock:
            now=time.monotonic()
            if self.path not in frames and len(frames)>=512:code,result=503,b""
            else:
                frames[self.path]=(now,data)
                stamp,result=frames.get(other,(0,b""))
                if now-stamp>=30:result=b""
                code=200 if result else 204
        self.send(code,result)
    def do_GET(self):self.dispatch(False)
    def do_PUT(self):self.dispatch(True)

class Server(http.server.ThreadingHTTPServer):
    access=None
    request_queue_size=32
    max_threads=threading.BoundedSemaphore(48)
    def process_request(self,request,client):
        if not self.max_threads.acquire(False):return request.close()
        super().process_request(request,client)
    def process_request_thread(self,*args):
        try:super().process_request_thread(*args)
        finally:self.max_threads.release()
    def service_actions(self):clean()
    def handle_error(self,*args):pass

# IPv4 Binding response only, RFC 8489. No TURN allocation or media relay.
def binding(data,peer):
    if len(data)<20 or data[:2]!=b"\0\1" or data[4:8]!=b"\x21\x12\xa4\x42":return
    if len(data)!=20+int.from_bytes(data[2:4],"big") or len(data)%4:return
    ip,port=peer
    mapped=struct.pack("!HHHHI",32,8,1,port^0x2112,int.from_bytes(socket.inet_aton(ip),"big")^0x2112a442)
    return struct.pack("!HH",257,len(mapped))+data[4:20]+mapped

def udp_loop(sock):
    while True:
        try:
            data,peer=sock.recvfrom(2048)
            msg=binding(data,peer)
            if msg and allowed(peer[0],"udp",120):sock.sendto(msg,peer)
        except OSError:continue

def tunnel_url(line):
    match=re.search(r"https://[a-z0-9-]+[.]trycloudflare[.]com(?=[ /|\r\n]|$)",line)
    return match.group() if match else None

def tunnel_output(child,access,httpd,seed=None):
    advertised=False
    for line in child.stdout:
        url=tunnel_url(line)
        if url and seed:
            if not advertised:
                advertised=True
                threading.Thread(target=advertise,args=(seed,url,access),daemon=True).start()
        elif url:print("\n新規トークに貼り付ける文字列\n"+url+"#"+access+"\n",flush=True)
        elif "ERR" in line:print(line.rstrip(),flush=True)
    print("トンネルが終了しました。回線と cloudflared の設定を確認してください。",flush=True)
    httpd.shutdown()

if __name__=="__main__":
    p=argparse.ArgumentParser()
    p.add_argument("--bind")
    p.add_argument("--internet",action="store_true",help="HTTPS tunnel mode on loopback, no UDP")
    p.add_argument("--port",type=int,default=8787)
    p.add_argument("--cert");p.add_argument("--key")
    p.add_argument("--tunnel",action="store_true",help="start a temporary Cloudflare Quick Tunnel for testing")
    p.add_argument("--auto",action="store_true",help="Quick Tunnel with encrypted endpoint discovery via ntfy.sh")
    args=p.parse_args()
    seed=None
    if args.auto:
        try:from cryptography.hazmat.primitives.ciphers.aead import AESGCM
        except ImportError:p.error("pkg install python-cryptography; python -m pip install cffi")
        if not 1<=args.port<=65535:p.error("Use a fixed port")
        args.tunnel=True
        seed=identity(args.port)
    if args.tunnel:
        args.internet=True
        if not shutil.which("cloudflared"):p.error("pkg install cloudflared")
        if args.cert:p.error("Use --tunnel without --cert")
    if bool(args.cert)!=bool(args.key):p.error("Supply both --cert and --key")
    if args.internet and args.bind not in (None,"127.0.0.1"):p.error("Use a local HTTPS tunnel to 127.0.0.1")
    args.bind=args.bind or ("127.0.0.1" if args.internet else "0.0.0.0")
    addr=(args.bind,args.port)
    httpd=Server(addr,Rendezvous)
    if args.cert:
        ctx=ssl.SSLContext(ssl.PROTOCOL_TLS_SERVER)
        ctx.load_cert_chain(args.cert,args.key)
        httpd.socket=ctx.wrap_socket(httpd.socket,server_side=True)
    if args.internet:
        httpd.access=secrets.token_urlsafe(24) if seed else (os.environ.get("LAB_ACCESS") or secrets.token_urlsafe(24))
        if not re.fullmatch(r"[A-Za-z0-9_-]{32}",httpd.access):p.error("Invalid LAB_ACCESS")
        child=None
        if args.tunnel:
            print("一時HTTPSトンネルを準備中… 終了は Ctrl+C",flush=True)
            child=subprocess.Popen(["cloudflared","tunnel","--url","http://127.0.0.1:"+str(httpd.server_port)],
                stdout=subprocess.PIPE,stderr=subprocess.STDOUT,text=True,errors="replace",
                env={k:v for k,v in os.environ.items() if k!="LAB_ACCESS"})
            threading.Thread(target=tunnel_output,args=(child,httpd.access,httpd,seed),daemon=True).start()
        else:
            print("Local Lab relay | 127.0.0.1:"+str(httpd.server_port)+" | 接続キー: "+httpd.access,flush=True)
            print("新規トークに https://トンネルのホスト名#接続キー を入力してください。",flush=True)
        try:httpd.serve_forever()
        except KeyboardInterrupt:pass
        finally:
            httpd.server_close()
            if child and child.poll() is None:
                child.terminate()
                try:child.wait(timeout=5)
                except subprocess.TimeoutExpired:child.kill();child.wait()
        raise SystemExit
    sock=socket.socket(socket.AF_INET,socket.SOCK_DGRAM)
    sock.bind(addr)
    threading.Thread(target=udp_loop,args=(sock,),daemon=True).start()
    scheme="https" if args.cert else "http"
    print(f"Local Lab | {scheme}://{args.bind}:{args.port} | STUN UDP {args.port}",flush=True)
    print("Use the phone's Wi-Fi IP instead of 0.0.0.0. Ctrl+C stops the server.",flush=True)
    try:httpd.serve_forever()
    except KeyboardInterrupt:pass
    finally:httpd.server_close()
