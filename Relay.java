package jp.local.probe;

import java.net.*;
import java.io.*;
import java.util.*;
import java.security.*;
import javax.crypto.*;
import javax.crypto.spec.*;
import static java.nio.charset.StandardCharsets.UTF_8;

/** Latest encrypted frame per direction. One outstanding message, cumulative receipt. */
final class Relay {
    final URL endpoint;
    final String access,room,side,other;
    final SecretKeySpec key;
    final String local;
    String peer="";
    long tick,seen,sent,received;
    boolean connected;
    final ArrayDeque<String> messages=new ArrayDeque<>();
    static final int MAX=24576;
    Relay(String base,String room,String token,String secret,boolean owner)throws Exception{
        this.room=room;access=token;side=owner?"a":"b";other=owner?"b":"a";
        endpoint=new URL(base+"/v2/"+room+"/"+side);
        if(!endpoint.getProtocol().equals("https"))throw new IOException();
        key=new SecretKeySpec(MessageDigest.getInstance("SHA-256").digest(("local-lab/relay/1/"+secret).getBytes(UTF_8)),"AES");
        byte[] nonce=new byte[24];new SecureRandom().nextBytes(nonce);
        local=Base64.getUrlEncoder().withoutPadding().encodeToString(nonce);
    }
    synchronized boolean offer(String msg){
        if(!connected||messages.size()>=64||msg.isEmpty()||msg.getBytes(UTF_8).length>MAX)return false;
        messages.add(msg);return true;
    }
    synchronized byte[] frame()throws Exception{
        ByteArrayOutputStream bytes=new ByteArrayOutputStream();
        DataOutputStream out=new DataOutputStream(bytes);
        out.writeUTF(local);out.writeUTF(peer);out.writeLong(++tick);
        out.writeLong(received);out.writeLong(sent+1);
        if(connected&&!messages.isEmpty())out.write(messages.element().getBytes(UTF_8));
        Cipher cipher=Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.ENCRYPT_MODE,key);
        cipher.updateAAD((room+side).getBytes(UTF_8));
        byte[] iv=cipher.getIV();
        if(iv.length!=12)throw new IOException();
        byte[] bytesForEncryption=bytes.toByteArray();bytes.reset();bytes.write(iv);bytes.write(cipher.doFinal(bytesForEncryption));
        return bytes.toByteArray();
    }
    synchronized boolean accept(byte[] raw,java.util.function.Consumer<String> deliver)throws Exception{
        if(raw.length<28||raw.length>MAX+256)throw new IOException();
        Cipher c=Cipher.getInstance("AES/GCM/NoPadding");
        c.init(Cipher.DECRYPT_MODE,key,new GCMParameterSpec(128,raw,0,12));
        c.updateAAD((room+other).getBytes(UTF_8));
        DataInputStream in=new DataInputStream(new ByteArrayInputStream(c.doFinal(raw,12,raw.length-12)));
        String from=in.readUTF(),echo=in.readUTF();
        long counter=in.readLong(),ack=in.readLong(),seq=in.readLong();
        if(!from.matches("[A-Za-z0-9_-]{32}"))throw new IOException();
        if(!connected&&!local.equals(echo)){peer=from;return false;}
        if(connected&&(!peer.equals(from)||!local.equals(echo)))return false;
        if(counter<=seen)return false;
        peer=from;connected=true;seen=counter;
        if(ack==sent+1&&!messages.isEmpty()){messages.remove();sent++;}
        if(seq==received+1&&in.available()>0){
            byte[] data=new byte[in.available()];in.readFully(data);
            deliver.accept(new String(data,UTF_8));received++;
        }
        return true;
    }
    static class Denied extends IOException {}
    byte[] post(byte[] data)throws IOException{
        return request(endpoint,data,MAX+256);
    }
    byte[] request(URL url,byte[] data,int limit)throws IOException{
        HttpURLConnection u=(HttpURLConnection)url.openConnection();
        u.setConnectTimeout(5000);u.setReadTimeout(6000);u.setUseCaches(false);u.setInstanceFollowRedirects(false);
        u.setRequestMethod("POST");u.setDoOutput(true);
        u.setRequestProperty("Content-Type","application/octet-stream");
        u.setRequestProperty("Authorization","Bearer "+access);
        u.setFixedLengthStreamingMode(data.length);
        try{
            try(OutputStream out=u.getOutputStream()){out.write(data);}
            int status=u.getResponseCode();
            if(status==401||status==403||status==404||status==405||status==501)throw new Denied();
            if(status==204)return null;
            if(status!=200)throw new IOException("HTTP "+status);
            try(InputStream in=u.getInputStream()){
                byte[] buf=new byte[4096];int n;ByteArrayOutputStream result=new ByteArrayOutputStream();
                while((n=in.read(buf))!=-1){
                    if(result.size()+n>limit)throw new IOException();
                    result.write(buf,0,n);
                }
                return result.toByteArray();
            }
        }finally{u.disconnect();}
    }
}
