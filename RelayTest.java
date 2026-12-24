package jp.local.probe;
import java.util.*;
import java.io.*;
import java.security.*;

public class RelayTest {
    static final String room="f".repeat(64),token="t".repeat(32),secret="x".repeat(32);
    static byte[] step(Relay r,List<String> inbox)throws Exception{
        byte[] response=r.post(r.frame());
        if(response!=null)r.accept(response,inbox::add);
        return response;
    }
    public static void main(String[] args)throws Exception{
        Relay a=new Relay(args[0],room,token,secret,true),b=new Relay(args[0],room,token,secret,false);
        List<String> alice=new ArrayList<>(),bob=new ArrayList<>();
        assert !a.offer("offline");
        for(int i=0;i<4;i++){step(a,alice);step(b,bob);}
        assert a.connected&&b.connected;
        assert a.offer("こんばんは🙂")&&a.offer("2")&&b.offer("こんにちは！");
        byte[] lost=a.post(a.frame());
        byte[] first=step(b,bob);
        assert !b.accept(first,bob::add);
        b.post(b.frame());
        for(int i=0;i<6;i++){step(a,alice);step(b,bob);}
        assert !a.accept(lost,alice::add);
        assert alice.equals(List.of("こんにちは！"))&&bob.equals(List.of("こんばんは🙂","2"));
        assert a.messages.isEmpty()&&b.messages.isEmpty();
        Relay fresh=new Relay(args[0],room,token,secret,false);
        assert !fresh.accept(first,bob::add)&&!fresh.connected;
        first[20]^=1;
        try{b.accept(first,bob::add);throw new AssertionError();}catch(GeneralSecurityException ok){}
        Relay denied=new Relay(args[0],room,"z".repeat(32),secret,false);
        try{step(denied,bob);throw new AssertionError();}catch(Relay.Denied ok){}
        Relay other=new Relay(args[0],"e".repeat(64),token,secret,true);
        assert step(other,alice)==null;
        System.out.println("PASS bidirectional UTF-8, retry, duplicate, stale session, tamper, access, isolation");
    }
}
