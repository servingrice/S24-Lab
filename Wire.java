package jp.local.probe;

import android.os.*;
import android.content.Context;
import android.util.Base64;
import org.json.JSONObject;
import java.util.*;
import java.net.*;
import java.nio.*;
import java.io.*;
import java.security.*;
import javax.crypto.*;
import javax.crypto.spec.*;
import org.webrtc.*;
import static java.nio.charset.StandardCharsets.UTF_8;

final class Wire implements PeerConnection.Observer,DataChannel.Observer {
    static final SecureRandom rng=new SecureRandom();
    static final int B64=Base64.NO_WRAP|Base64.NO_PADDING|Base64.URL_SAFE;
    static String random(){byte[] b=new byte[24];rng.nextBytes(b);return Base64.encodeToString(b,B64);}
    static String server(String s)throws Exception {
        URI u=new URI(s.trim());
        if(u.getHost()==null||u.getUserInfo()!=null||u.getQuery()!=null||u.getFragment()!=null||
            !(u.getPath().isEmpty()||u.getPath().equals("/"))||u.getPort()==0||u.getPort()>65535)throw new IOException();
        String h=u.getHost();
        boolean local=h.matches("(10\\.|192\\.168\\.|172\\.(1[6-9]|2[0-9]|3[01])\\.)[0-9.]+")||h.equals("127.0.0.1")||h.equals("localhost");
        if(!(u.getScheme().equals("https")||(local&&u.getScheme().equals("http"))))throw new IOException();
        return u.getScheme()+"://"+u.getRawAuthority();
    }
    static String invite(String base)throws Exception{
        if(base.startsWith("LAB42-"))return verify(base+"."+random());
        if(!base.contains("#"))return server(base)+"#"+random();
        return verify(base+"."+random());
    }
    static String verify(String invite)throws Exception{
        if(invite.matches("LAB42-[a-zA-Z0-9_-]{32}[.][a-zA-Z0-9_-]{32}"))return invite;
        String[] a=invite.trim().split("#",-1);
        if(a.length!=2)throw new IOException();
        boolean relay=a[1].matches("[a-zA-Z0-9_-]{32}[.][a-zA-Z0-9_-]{32}");
        if(relay&&!a[0].startsWith("https://")||!relay&&!a[1].matches("[a-zA-Z0-9_-]{32}"))throw new IOException();
        return server(a[0])+"#"+a[1];
    }
    static byte[] hash(String v)throws Exception{return MessageDigest.getInstance("SHA-256").digest(v.getBytes(UTF_8));}
    static String room(String invite)throws Exception{
        StringBuilder b=new StringBuilder();
        for(byte x:hash("room-v1:"+invite))b.append(String.format(Locale.ROOT,"%02x",x&255));
        return b.toString();
    }
    static PeerConnectionFactory factory;
    static final Handler main=new Handler(Looper.getMainLooper());
    final String id,base;
    final SecretKeySpec key;
    final boolean owner;
    final MessengerApp a;
    Relay relay;
    final Discovery discovery;
    void resolve(){
        if(closed)return;
        if(SystemClock.elapsedRealtime()-started>155000){fail("自動検索が時間切れです。サーバー起動後に再接続してください");return;}
        live=false;
        a.state("中継先を自動検索中…");
        io.execute(()->{
            try{
                Relay route=discovery.resolve(relay);
                later(()->{
                    relay=route;
                    a.state("暗号化中継 · 相手を待っています");
                    exchange();
                });
            }catch(Exception e){later(()->main.postDelayed(this::resolve,6000));}
        });
    }
    void retryRelay(){
        if(live){started=SystemClock.elapsedRealtime();live=false;}
        a.state("中継の再起動を待っています…");
        main.postDelayed(this::resolve,4500);
    }
    long lastPeer;
    void exchange(){
        if(closed)return;
        long now=SystemClock.elapsedRealtime();
        if(live?now-lastPeer>30000:now-started>155000){
            fail("中継の応答待ちが終了しました。両方で再接続してください");return;
        }
        io.execute(()->{
            try{
                byte[] response=relay.post(relay.frame());
                later(()->{
                    retries=0;
                    try{
                        if(response!=null&&relay.accept(response,a::receive)){
                            lastPeer=SystemClock.elapsedRealtime();
                            if(!live){live=true;a.connected();}
                        }
                    }catch(Exception e){fail("中継データを検証できませんでした");return;}
                    main.postDelayed(this::exchange,live?700:1250);
                });
            }catch(Relay.Denied e){if(discovery!=null){later(this::retryRelay);return;}later(()->fail("中継のURL・接続キーとサーバーの起動モードを確認してください"));}
            catch(Exception e){later(()->{
                if(discovery!=null){retryRelay();return;}
                if(++retries>=5)fail("中継に接続できません。HTTPSのURLと回線を確認してください");
                else main.postDelayed(this::exchange,1500);
            });}
        });
    }
    final java.util.concurrent.ExecutorService io=java.util.concurrent.Executors.newSingleThreadExecutor();
    PeerConnection pc;
    DataChannel dc;
    String session="",seen="";
    final ArrayList<String> candidates=new ArrayList<>();
    boolean publishing,published,accepted,live,closed;
    int retries;
    long started=SystemClock.elapsedRealtime();
    Wire(MessengerApp a,String invite,boolean owner)throws Exception{
        this.a=a;this.owner=owner;
        id=room(verify(invite));
        if(invite.startsWith("LAB42-")){
            discovery=new Discovery(invite,id,owner);base="";key=null;return;
        }
        discovery=null;base=server(invite.split("#")[0]);
        String suffix=invite.split("#")[1];
        relay=suffix.length()==65?new Relay(base,id,suffix.substring(0,32),suffix.substring(33),owner):null;
        key=new SecretKeySpec(hash("handshake-v1:"+invite),"AES");
    }
    void start(){
        if(discovery!=null){resolve();return;}
        if(relay!=null){a.state("暗号化中継 · 相手を待っています");exchange();return;}
        if(factory==null){
            PeerConnectionFactory.initialize(PeerConnectionFactory.InitializationOptions.builder(a.ctx).createInitializationOptions());
            factory=PeerConnectionFactory.builder().createPeerConnectionFactory();
        }
        if(owner){
            session=random();create();
            pc.createOffer(new Sdp(){
                public void onCreateSuccess(SessionDescription d){later(()->local(d));}
            },new MediaConstraints());
        }else poll();
    }
    void create(){
        URI uri=URI.create(base);
        int port=uri.getPort()<0?(base.startsWith("https:")?443:80):uri.getPort();
        PeerConnection.IceServer stun=PeerConnection.IceServer.builder("stun:"+uri.getHost()+":"+port).createIceServer();
        PeerConnection.RTCConfiguration conf=new PeerConnection.RTCConfiguration(Collections.singletonList(stun));
        conf.sdpSemantics=PeerConnection.SdpSemantics.UNIFIED_PLAN;
        pc=factory.createPeerConnection(conf,this);
        if(pc==null)throw new IllegalStateException();
        if(owner)attach(pc.createDataChannel("chat-v1",new DataChannel.Init()));
    }
    void later(Runnable r){main.post(()->{if(!closed)r.run();});}
    void fail(String msg){if(!closed)a.disconnect(msg);}
    void close(){
        closed=true;live=false;io.shutdownNow();
        if(dc!=null){dc.unregisterObserver();dc.close();dc.dispose();dc=null;}
        if(pc!=null){pc.close();pc.dispose();pc=null;}
    }
    abstract class Sdp implements SdpObserver{
        public void onSetSuccess(){}
        public void onCreateSuccess(SessionDescription d){}
        public void onCreateFailure(String s){later(()->fail("接続情報を作成できませんでした"));}
        public void onSetFailure(String s){later(()->fail("接続情報に問題があります。再接続してください"));}
    }
    void local(SessionDescription d){
        pc.setLocalDescription(new Sdp(){public void onSetSuccess(){
            main.postDelayed(()->{if(!closed)publish();},4500);
        }},d);
    }
    void remote(JSONObject o)throws Exception{
        String remote=o.getString("sid");
        if(!remote.matches("[a-zA-Z0-9_-]{32}")||owner&&!session.equals(remote))return;
        String sdp=o.getString("sdp");
        org.json.JSONArray ice=o.optJSONArray("ice");
        if(owner&&accepted||!owner&&session.equals(remote))return;
        if(!owner){
            if(pc!=null){a.rejoin();return;}
            session=remote;create();
        }
        accepted=true;
        a.state("相手と直接接続中…");
        pc.setRemoteDescription(new Sdp(){public void onSetSuccess(){later(()->{
            if(ice!=null)for(int k=0;k<ice.length();k++){
                String line=ice.optString(k);
                if(!sdp.contains(line))pc.addIceCandidate(new IceCandidate("0",0,line));
            }
            if(!owner)pc.createAnswer(new Sdp(){
                public void onCreateSuccess(SessionDescription answer){later(()->local(answer));}
            },new MediaConstraints());
        });}},new SessionDescription(owner?SessionDescription.Type.ANSWER:SessionDescription.Type.OFFER,sdp));
    }
    String seal(String text,String role)throws Exception{
        Cipher c=Cipher.getInstance("AES/GCM/NoPadding");
        c.init(Cipher.ENCRYPT_MODE,key);
        c.updateAAD((id+role).getBytes(UTF_8));
        byte[] enc=c.doFinal(text.getBytes(UTF_8)),iv=c.getIV();
        if(iv.length!=12)throw new IOException();
        return Base64.encodeToString(ByteBuffer.allocate(12+enc.length).put(iv).put(enc).array(),B64);
    }
    String unseal(String s,String role)throws Exception{
        byte[] raw=Base64.decode(s,B64);
        Cipher c=Cipher.getInstance("AES/GCM/NoPadding");
        c.init(Cipher.DECRYPT_MODE,key,new GCMParameterSpec(128,raw,0,12));
        c.updateAAD((id+role).getBytes(UTF_8));
        return new String(c.doFinal(raw,12,raw.length-12),UTF_8);
    }
    String request(String role,String body)throws Exception{
        HttpURLConnection u=(HttpURLConnection)new URL(base+"/v1/"+id+"/"+role).openConnection();
        u.setInstanceFollowRedirects(false);u.setUseCaches(false);
        u.setConnectTimeout(4500);u.setReadTimeout(5000);
        try{
            if(body!=null){
                byte[] data=body.getBytes(UTF_8);u.setRequestMethod("PUT");u.setDoOutput(true);
                u.setFixedLengthStreamingMode(data.length);
                try(OutputStream out=u.getOutputStream()){out.write(data);}
            }
            int code=u.getResponseCode();
            if(code==204)return "";
            if(code!=200||body!=null)throw new IOException();
            ByteArrayOutputStream buf=new ByteArrayOutputStream();
            try(InputStream in=u.getInputStream()){
                byte[] b=new byte[4096];int r;
                while((r=in.read(b))!=-1){if(buf.size()+r>65536)throw new IOException();buf.write(b,0,r);}
            }
            return buf.toString("UTF-8");
        }finally{u.disconnect();}
    }
    void publish(){
        if(publishing||closed||published||pc==null||live)return;
        SessionDescription local=pc.getLocalDescription();if(local==null)return;
        if(candidates.isEmpty()&&!local.description.contains("a=candidate:")){fail("接続経路がありません。ネットワークを確認してください");return;}
        publishing=true;
        org.json.JSONArray ice=new org.json.JSONArray(candidates);
        final String sid=session;
        io.execute(()->{
            try{
                String role=owner?"a":"b";
                String data=seal(new JSONObject().put("sid",sid).put("sdp",local.description).put("ice",ice).toString(),role);
                request(role,data);
                later(()->{published=true;if(!live&&owner){a.state("相手の参加を待っています");poll();}});
            }catch(Exception e){later(()->{if(!live)fail("サーバーに送信できません。URLと起動状態を確認");});}
        });
    }
    void poll(){
        if(closed||live)return;
        if(SystemClock.elapsedRealtime()-started>155000){fail("接続時間切れ。両方で再接続してください");return;}
        io.execute(()->{
            String role=owner?"b":"a";
            try{
                String result=request(role,null);
                later(()->{
                    if(live)return;
                    retries=0;
                    try{
                        if(!result.isEmpty()&&!result.equals(seen)){
                            seen=result;remote(new JSONObject(unseal(result,role)));
                        }
                    }catch(Exception e){fail("接続情報を検証できませんでした");return;}
                    main.postDelayed(this::poll,1250);
                });
            }catch(Exception e){later(()->{
                if(live)return;
                if(++retries>=3)fail("サーバーに届きません。URLとネットワークを確認");
                else main.postDelayed(this::poll,1600);
            });}
        });
    }
    void attach(DataChannel c){
        if(dc!=null||!c.label().equals("chat-v1")){c.dispose();return;}
        dc=c;c.registerObserver(this);onStateChange();
    }
    public void onDataChannel(DataChannel c){main.post(()->{if(closed)c.dispose();else attach(c);});}
    public void onStateChange(){later(()->{
        if(dc==null)return;
        if(dc.state()==DataChannel.State.OPEN&&!live){live=true;a.connected();}
        if(dc.state()==DataChannel.State.CLOSED)fail("相手との接続が終了しました");
    });}
    public void onMessage(DataChannel.Buffer b){
        if(b.binary||b.data.remaining()>24576)return;
        byte[] bytes=new byte[b.data.remaining()];b.data.get(bytes);
        later(()->a.receive(new String(bytes,UTF_8)));
    }
    boolean send(String json){
        if(relay!=null)return live&&!closed&&relay.offer(json);
        if(!live||closed||dc==null||dc.bufferedAmount()>524288)return false;
        return dc.send(new DataChannel.Buffer(ByteBuffer.wrap(json.getBytes(UTF_8)),false));
    }
    public void onIceConnectionChange(PeerConnection.IceConnectionState s){
        later(()->{
            if(s==PeerConnection.IceConnectionState.FAILED){fail("直接接続できません。別回線では暗号化中継で新規トークを作成してください");}
            else if(s==PeerConnection.IceConnectionState.DISCONNECTED){
                a.state("接続が不安定です");
                main.postDelayed(()->{if(!closed&&pc.iceConnectionState()==s)fail("接続が途切れました");},12000);
            }else if(live&&(s==PeerConnection.IceConnectionState.CONNECTED||s==PeerConnection.IceConnectionState.COMPLETED))a.state("P2P 接続中");
        });
    }
    public void onIceGatheringChange(PeerConnection.IceGatheringState s){
        if(s==PeerConnection.IceGatheringState.COMPLETE)main.postDelayed(()->{if(!closed&&!candidates.isEmpty())publish();},650);
    }
    public void onSignalingChange(PeerConnection.SignalingState s){}
    public void onIceConnectionReceivingChange(boolean b){}
    public void onIceCandidate(IceCandidate c){later(()->{
        candidates.add(c.sdp);
    });}
    public void onIceCandidatesRemoved(IceCandidate[] c){}
    public void onAddStream(MediaStream s){}
    public void onRemoveStream(MediaStream s){}
    public void onRenegotiationNeeded(){}
    public void onBufferedAmountChange(long l){}
}

