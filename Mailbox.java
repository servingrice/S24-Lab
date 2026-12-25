package jp.local.probe;
import javax.crypto.*;
import javax.crypto.spec.*;
import java.io.*;
import java.util.*;
import java.net.*;
import static java.nio.charset.StandardCharsets.UTF_8;

final class Mailbox {
    static final String ZERO="00000000-0000-0000-0000-000000000000";
    final String room,side,other,code;
    final SecretKeySpec key;
    final Discovery discovery;
    Relay relay;
    String advertised="";
    long nextName;
    final List<String> confirm=new ArrayList<>();
    Mailbox(String code,String room,boolean owner)throws Exception{
        this.room=room;this.code=code;side=owner?"a":"b";other=owner?"b":"a";
        String secret=code.substring(code.length()-32);
        key=new SecretKeySpec(Discovery.derive("mail-v1",secret),"AES");
        if(code.startsWith("LAB42-"))discovery=new Discovery(code,room,owner);
        else{
            discovery=null;
            String[] parts=code.split("#");
            relay=new Relay(parts[0],room,parts[1].substring(0,32),secret,owner);
        }
    }
    // Independent encrypted mailbox keeps v4.3 servers and clients compatible.
    Mailbox readBox()throws Exception{
        StringBuilder id=new StringBuilder();
        for(byte b:Discovery.derive("read-room-v1",room))id.append(String.format(Locale.ROOT,"%02x",b&255));
        return new Mailbox(code,id.toString(),side.equals("a"));
    }
    Result syncReads(Relay route,List<String> ids)throws Exception{
        relay=route;
        Map<String,String> out=new LinkedHashMap<>();
        for(String mid:ids)out.put(mid,"read");
        return sync(null,out);
    }
    byte[] aad(String from,String kind,String id){return (room+"/"+from+"/"+kind+"/"+id).getBytes(UTF_8);}
    String seal(String kind,String id,String value)throws Exception{
        Cipher c=Cipher.getInstance("AES/GCM/NoPadding");
        c.init(Cipher.ENCRYPT_MODE,key);
        c.updateAAD(aad(side,kind,id));
        if(c.getIV().length!=12)throw new IOException();
        ByteArrayOutputStream buf=new ByteArrayOutputStream();
        buf.write(c.getIV());buf.write(c.doFinal(value.getBytes(UTF_8)));
        return kind+" "+id+" "+Base64.getUrlEncoder().encodeToString(buf.toByteArray());
    }
    String[] open(String line)throws Exception{
        String[] p=line.split(" ");
        if(p.length!=3||!p[0].matches("[MAN]")||!p[1].matches("[0-9a-f-]{36}"))throw new IOException();
        byte[] raw=Base64.getUrlDecoder().decode(p[2]);
        Cipher c=Cipher.getInstance("AES/GCM/NoPadding");
        c.init(Cipher.DECRYPT_MODE,key,new GCMParameterSpec(128,raw,0,12));
        c.updateAAD(aad(other,p[0],p[1]));
        p[2]=new String(c.doFinal(raw,12,raw.length-12),UTF_8);
        return p;
    }
    static final class Result {
        final List<String[]> incoming=new ArrayList<>();
        final List<String> uploaded=new ArrayList<>();
        final List<String> receipts=new ArrayList<>();
    }
    // The caller hands back receipts only after committing the corresponding local transaction.
    Result sync(String name,Map<String,String> outgoing)throws Exception{
        if(relay==null)relay=discovery.resolve(null);
        Result result=new Result();
        List<String> lines=new ArrayList<>(confirm);
        boolean announce=name!=null&&(!name.equals(advertised)||System.currentTimeMillis()>nextName);
        if(announce)lines.add(seal("N",ZERO,name));
        for(Map.Entry<String,String> e:outgoing.entrySet()){
            lines.add(seal("M",e.getKey(),e.getValue()));
            result.uploaded.add(e.getKey());
            if(result.uploaded.size()==8)break;
        }
        URL url=new URL(relay.endpoint,"/v3/"+room+"/"+side);
        byte[] answer;
        try{
            answer=relay.request(url,String.join("\n",lines).getBytes(UTF_8),160000);
        }catch(IOException e){
            if(discovery!=null)relay=null;
            throw e;
        }
        if(answer==null)throw new IOException();
        String[] response=new String(answer,UTF_8).split("\n");
        if(response.length==0||!response[0].equals("OK"))throw new IOException();
        if(announce){advertised=name;nextName=System.currentTimeMillis()+3600000L;}
        confirm.clear();
        for(int i=1;i<response.length;i++){
            String[] m=open(response[i]);
            String kind=m[0],id=m[1],value=m[2];
            if(kind.equals("M")){
                if(value.trim().isEmpty()||value.length()>2000)throw new IOException();
                result.receipts.add(seal("A",id,"saved"));
            }else if(kind.equals("A")){
                if(!value.equals("saved"))throw new IOException();
                result.receipts.add("D "+id+" -");
            }
            result.incoming.add(m);
        }
        return result;
    }
}
