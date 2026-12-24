package jp.local.probe;
import java.util.*;
import java.nio.charset.StandardCharsets;
import javax.crypto.Cipher;
import javax.crypto.spec.SecretKeySpec;

public class DiscoveryTest {
    static String seal(String seed, String record) throws Exception {
        Discovery d=new Discovery("LAB42-"+seed+"."+"s".repeat(32),"a".repeat(64),true);
        Cipher c=Cipher.getInstance("AES/GCM/NoPadding");
        c.init(Cipher.ENCRYPT_MODE,new SecretKeySpec(Discovery.derive("record",seed),"AES"));
        c.updateAAD(d.topic.getBytes(StandardCharsets.UTF_8));
        byte[] payload=c.doFinal(record.getBytes(StandardCharsets.UTF_8));
        byte[] data=Arrays.copyOf(c.getIV(),12+payload.length);
        System.arraycopy(payload,0,data,12,payload.length);
        return Base64.getUrlEncoder().encodeToString(data);
    }
    public static void main(String[] args)throws Exception{
        String seed="b".repeat(32),token="t".repeat(32);
        Discovery d=new Discovery("LAB42-"+seed+"."+"s".repeat(32),"a".repeat(64),true);
        long now=System.currentTimeMillis();
        String a=seal(seed,(now-20)+" https://first.trycloudflare.com "+token);
        String b=seal(seed,(now-10)+" https://second.trycloudflare.com "+token);
        Relay first=d.select(a,null,now);
        assert first==d.select(a,first,now);
        Relay second=d.select(b+"\n"+a,first,now);
        assert first!=second&&second.endpoint.getHost().equals("second.trycloudflare.com");
        for(String bad:new String[]{a,b.substring(15),seal(seed,now+" https://bad.example "+token),
             seal("x".repeat(32),now+" https://first.trycloudflare.com "+token)}){
            try{d.select(bad,second,now);throw new AssertionError();}
            catch(java.io.IOException expected){}
        }
        assert second==d.select(b,second,now);
        System.out.println("Discovery tests passed");
    }
}
