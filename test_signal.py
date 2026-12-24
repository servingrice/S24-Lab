import http.client, threading, unittest
import signal_server as srv
class Tests(unittest.TestCase):
    def test_tunnel(self):
        url="https://local-test-12.trycloudflare.com"
        self.assertEqual(srv.tunnel_url("INF |  "+url+"  |"),url)
        self.assertIsNone(srv.tunnel_url(url+".invalid/"))
        self.assertIsNone(srv.tunnel_url("http://foo.trycloudflare.com"))
    def test_stun(self):
        request=bytes.fromhex("000100002112a442")+b"123456789012"
        answer=srv.binding(request,("192.168.1.5",8787))
        self.assertEqual(answer[:4],bytes.fromhex("0101000c"))
        self.assertEqual(answer[4:20],request[4:])
        self.assertEqual(int.from_bytes(answer[26:28],"big")^0x2112,8787)
        self.assertEqual(int.from_bytes(answer[28:],"big")^0x2112a442,0xc0a80105)
        self.assertIsNone(srv.binding(request[:-1],("127.0.0.1",12)))
    def test_signaling(self):
        server=srv.Server(("127.0.0.1",0),srv.Rendezvous)
        threading.Thread(target=server.serve_forever,daemon=True).start()
        def call(method,path,data=None):
            c=http.client.HTTPConnection(*server.server_address,timeout=2)
            c.request(method,path,data)
            r=c.getresponse()
            res=r.status,r.read()
            c.close()
            return res
        try:
            room="/v1/"+"a"*64+"/"
            self.assertEqual(call("GET","/health")[0],200)
            self.assertEqual(call("GET",room+"a")[0],204)
            self.assertEqual(call("PUT",room+"a",b"!"*44)[0],400)
            self.assertEqual(call("PUT",room+"a",b"x"*65537)[0],413)
            self.assertEqual(call("PUT",room+"a",b"Z"*63)[0],204)
            self.assertEqual(call("GET",room+"b")[0],204)
            self.assertEqual(call("GET",room+"a"),(200,b"Z"*63))
            self.assertEqual(call("PUT",room+"messages",b"A"*63)[0],404)
            with srv.lock:srv.slots[room+"a"]=(0,b"old")
            self.assertEqual(call("GET",room+"a")[0],204)
        finally:server.shutdown();server.server_close()
if __name__=="__main__":unittest.main()
