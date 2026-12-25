package jp.local.probe;
import java.util.*;
public class ReadTest{
    public static void main(String[] args)throws Exception{
        String code=args[0]+"#"+"t".repeat(32)+"."+"z".repeat(32),room="a".repeat(64);
        String id=UUID.randomUUID().toString();
        Mailbox sender=new Mailbox(code,room,true),receiver=new Mailbox(code,room,false);
        sender.sync("A",Map.of(id,"test"));
        Mailbox.Result r=receiver.sync("B",Map.of());
        assert r.receipts.size()==1;
        receiver.confirm.addAll(r.receipts);
        receiver.sync("B",Map.of());
        Mailbox.Result saved=sender.sync("A",Map.of());
        assert saved.incoming.stream().anyMatch(m->m[0].equals("A")&&id.equals(m[1]));
        sender.confirm.addAll(saved.receipts);
        Mailbox reads=sender.readBox();
        assert reads.syncReads(sender.relay,List.of()).incoming.isEmpty();
        Mailbox reply=receiver.readBox();
        reply.syncReads(receiver.relay,List.of(id));
        reply.syncReads(receiver.relay,List.of(id));
        assert sender.sync("A",Map.of()).receipts.isEmpty();
        reads=sender.readBox();
        Mailbox.Result seen=reads.syncReads(sender.relay,List.of());
        assert seen.incoming.size()==1&&seen.incoming.get(0)[2].equals("read")&&seen.incoming.get(0)[1].equals(id);
        reads.confirm.addAll(seen.receipts);
        assert reads.syncReads(sender.relay,List.of()).incoming.isEmpty();
        Mailbox.Result ack=reply.syncReads(receiver.relay,List.of());
        assert ack.incoming.size()==1&&ack.incoming.get(0)[0].equals("A");
        reply.confirm.addAll(ack.receipts);
        assert reply.syncReads(receiver.relay,List.of()).incoming.isEmpty();
        System.out.println("PASS independent encrypted read receipt, offline retrieval, duplicate, cleanup");
    }
}
