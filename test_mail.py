import tempfile,unittest,sqlite3,contextlib
from pathlib import Path
import signal_server as srv

class TestMail(unittest.TestCase):
    def test_delivery(self):
        with tempfile.TemporaryDirectory() as tmp:
            path=Path(tmp)/"box.db"
            db=srv.MailStore(path)
            def call(side,items="",room="f"*64):return db.sync(room,side,items.encode()).decode().splitlines()[1:]
            mid="a"*36
            message="M "+mid+" "+"x"*120
            ack="A "+mid+" "+"y"*80
            self.assertEqual(call("a",message),[])
            db=srv.MailStore(path)
            self.assertEqual(call("a",message),[])
            self.assertEqual(call("b",room="a"*64),[])
            self.assertEqual(call("b"),[message])
            self.assertEqual(call("b"),[message])
            self.assertEqual(call("b",ack),[])
            self.assertEqual(call("a",message),[ack])
            self.assertEqual(call("a","D "+mid+" -"),[])
            self.assertEqual(call("b"),[])
            for i in range(10):call("a","M "+str(i)*36+" "+"z"*120)
            self.assertEqual([r[2] for r in call("b")],list("01234567"))
            with contextlib.closing(sqlite3.connect(path)) as c:
                c.execute("UPDATE mail SET expires=0")
                c.commit()
            db.cleanup()
            self.assertEqual(call("b"),[])
            with self.assertRaises(ValueError):call("b","invalid")

if __name__=="__main__":unittest.main()
