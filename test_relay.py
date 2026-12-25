import os, threading, subprocess, tempfile, ssl
import signal_server as srv
from pathlib import Path
os.chdir(Path(__file__).resolve().parent)
java=Path(os.environ["JAVA_HOME"])/"bin"
with tempfile.TemporaryDirectory() as build, srv.Server(("127.0.0.1",0),srv.Rendezvous) as http:
    cert=Path(build)/"cert.pem"
    store=Path(build)/"trust.p12"
    key=Path(build)/"key.pem"
    openssl=os.environ.get("OPENSSL","openssl")
    subprocess.run([openssl,"req","-x509","-newkey","rsa:2048","-nodes","-keyout",key,"-out",cert,
                    "-days","1","-subj","/CN=localhost","-addext","subjectAltName=IP:127.0.0.1"],check=True,stderr=subprocess.PIPE)
    subprocess.run([java/"keytool","-importcert","-noprompt","-keystore",store,"-storepass","test-only","-file",cert],check=True)
    ctx=ssl.SSLContext(ssl.PROTOCOL_TLS_SERVER)
    ctx.load_cert_chain(cert,key)
    http.socket=ctx.wrap_socket(http.socket,server_side=True)
    http.store=srv.MailStore(Path(build)/"mail.db")
    http.access="t"*32
    threading.Thread(target=http.serve_forever,daemon=True).start()
    try:
        subprocess.run([java/"javac","-encoding","UTF-8","-d",build,"Relay.java","RelayTest.java","Mailbox.java","Discovery.java","ReadTest.java"],check=True)
        subprocess.run([java/"java","-Djavax.net.ssl.trustStore="+str(store),"-Djavax.net.ssl.trustStorePassword=test-only","-ea","-cp",build,"jp.local.probe.RelayTest","https://127.0.0.1:"+str(http.server_port)],check=True)
        subprocess.run([java/"java","-Djavax.net.ssl.trustStore="+str(store),"-Djavax.net.ssl.trustStorePassword=test-only","-ea","-cp",build,"jp.local.probe.ReadTest","https://127.0.0.1:"+str(http.server_port)],check=True)
        assert len(srv.frames)==3
        for k,(_,data) in srv.frames.items():srv.frames[k]=(0,data)
        srv.clean()
        assert not srv.frames
    finally:http.shutdown()
