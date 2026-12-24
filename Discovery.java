package jp.local.probe;
import java.io.*;
import java.net.*;
import java.util.*;
import java.security.*;
import javax.crypto.*;
import javax.crypto.spec.*;
import static java.nio.charset.StandardCharsets.UTF_8;

final class Discovery {
    final String topic;
    final SecretKeySpec key;
    final String secret,room;
    final boolean owner;
    long latest;
    String current="";
    static byte[] derive(String label,String seed)throws Exception{
        return MessageDigest.getInstance("SHA-256").digest(("lab42/"+label+"/"+seed).getBytes(UTF_8));
    }
    Discovery(String code,String room,boolean owner)throws Exception{
        String seed=code.substring(6,38);
        this.secret=code.substring(39);this.room=room;this.owner=owner;
        StringBuilder b=new StringBuilder("lab42-");
        byte[] hash=derive("topic",seed);
        for(int i=0;i<20;i++)b.append(String.format(Locale.ROOT,"%02x",hash[i]&255));
        topic=b.toString();key=new SecretKeySpec(derive("record",seed),"AES");
    }
    String decode(String line)throws Exception{
        byte[] record=Base64.getUrlDecoder().decode(line);
        Cipher c=Cipher.getInstance("AES/GCM/NoPadding");
        c.init(Cipher.DECRYPT_MODE,key,new GCMParameterSpec(128,record,0,12));
        c.updateAAD(topic.getBytes(UTF_8));
        return new String(c.doFinal(record,12,record.length-12),UTF_8);
    }
    Relay resolve(Relay previous)throws Exception{
        HttpURLConnection conn=(HttpURLConnection)new URL("https://ntfy.sh/"+topic+"/raw?poll=1&since=3h").openConnection();
        conn.setInstanceFollowRedirects(false);conn.setUseCaches(false);
        conn.setConnectTimeout(6000);conn.setReadTimeout(8000);
        try{
            if(conn.getResponseCode()!=200)throw new IOException();
            ByteArrayOutputStream buf=new ByteArrayOutputStream();
            try(InputStream is=conn.getInputStream()){
                byte[] chunk=new byte[4096];int n;
                while((n=is.read(chunk))!=-1){
                    if(buf.size()+n>262144)throw new IOException();
                    buf.write(chunk,0,n);
                }
            }
            return select(buf.toString("UTF-8"),previous,System.currentTimeMillis());
        }finally{conn.disconnect();}
    }
    Relay select(String records,Relay previous,long now)throws Exception{
        String route=null;long newest=latest;
        for(String line:records.split("\\r?\\n")){
            if(line.length()<64||line.length()>512)continue;
            try{
                String[] fields=decode(line).split(" ");
                if(fields.length!=3||!fields[1].matches("https://[a-z0-9-]{1,63}[.]trycloudflare[.]com")||
                    !fields[2].matches("[a-zA-Z0-9_-]{32}"))continue;
                long ts=Long.parseLong(fields[0]);
                if(ts<newest||ts>now+600000L||ts<now-10800000L)continue;
                newest=ts;route=fields[1]+" "+fields[2];
            }catch(Exception ignored){}
        }
        if(route==null)throw new IOException("No current relay");
        latest=newest;
        if(previous!=null&&route.equals(current))return previous;
        String[] p=route.split(" ");
        Relay result=new Relay(p[0],room,p[1],secret,owner);
        current=route;
        return result;
    }
}
