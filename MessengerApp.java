package jp.local.probe;

import android.app.*;
import android.content.*;
import android.database.*;
import android.database.sqlite.*;
import android.os.*;
import org.json.*;
import java.util.*;

final class MessengerApp {
    static MessengerApp instance;
    static MessengerApp get(Context c){
        if(instance==null)instance=new MessengerApp(c.getApplicationContext());
        return instance;
    }
    final Context ctx;
    final SQLiteDatabase db;
    final SharedPreferences pref;
    final NotificationManager nm;
    String id="",status="オフライン",peer="",code="";
    boolean owner;
    int rev;
    Runnable update;
    Wire wire; final Mirror mirror; final Delivery delivery;
    String visible="",aiVisible="";
    MessengerApp(Context c){
        ctx=c;nm=c.getSystemService(NotificationManager.class);
        nm.createNotificationChannel(new NotificationChannel("peer","トーク接続",NotificationManager.IMPORTANCE_LOW));
        nm.createNotificationChannel(new NotificationChannel("inbox","新着メッセージ",NotificationManager.IMPORTANCE_DEFAULT));
        pref=c.getSharedPreferences("peer",Context.MODE_PRIVATE);
        db=c.openOrCreateDatabase("talks.db",Context.MODE_PRIVATE,null);
        db.execSQL("CREATE TABLE IF NOT EXISTS rooms (id TEXT PRIMARY KEY, code TEXT, owner INTEGER, name TEXT, stamp INTEGER, unread INTEGER DEFAULT 0)");
        db.execSQL("CREATE TABLE IF NOT EXISTS msgs (room TEXT, mid TEXT, mine INTEGER, body TEXT, stamp INTEGER, delivered INTEGER, PRIMARY KEY(room,mid,mine))");
        db.execSQL("CREATE INDEX IF NOT EXISTS byroom ON msgs(room,stamp)");mirror=new Mirror(this);delivery=new Delivery(this);
    }
    void publish(){if(update!=null)update.run();}
    void state(String s){status=s;publish();}
    String name(){return pref.getString("nick","ゲスト");}
    String add(String invite,boolean host)throws Exception{
        try(Cursor c=db.rawQuery("SELECT id FROM rooms WHERE code=?",new String[]{invite})){
            if(c.moveToFirst())return c.getString(0);
        }
        String key=Wire.room(invite);
        db.execSQL("INSERT OR IGNORE INTO rooms(id,code,owner,name,stamp) VALUES(?,?,?,?,?)",new Object[]{key,invite,host?1:0,"トーク "+key.substring(0,6),System.currentTimeMillis()});
        return key;
    }
    boolean imported(){return id.startsWith("line-");}
    boolean isRelay(){return code.startsWith("LAB42-")||code.substring(code.indexOf('#')+1).length()==65;}
    void upgradeRelay(String config)throws Exception{
        if(!isRelay()||!config.matches("LAB42-[a-zA-Z0-9_-]{32}"))throw new IllegalArgumentException();
        String next=Wire.verify(config+"."+code.substring(code.length()-32));
        try(Cursor c=db.rawQuery("SELECT id FROM rooms WHERE code=? AND id<>?",new String[]{next,id})){
            if(c.moveToFirst())throw new IllegalArgumentException();
        }
        delivery.pause();disconnect("中継先を更新しました");
        db.execSQL("UPDATE rooms SET code=? WHERE id=?",new Object[]{next,id});
        code=next;rev++;open(true);
    }
    void select(String key){
        if(key.equals(id))return;
        disconnect("オフライン");
        try(Cursor cur=db.rawQuery("SELECT code,owner,name FROM rooms WHERE id=?",new String[]{key})){
            if(!cur.moveToFirst())return;
            id=key;code=cur.getString(0);owner=cur.getInt(1)!=0;peer=cur.getString(2);rev++;mirror.learn();
        }
    }
    void remove(){
        pref.edit().remove("starter-"+id).apply();delivery.pause();nm.cancel(id,52);
        disconnect("オフライン");
        db.execSQL("DELETE FROM msgs WHERE room=?",new Object[]{id});
        db.delete("deposits","room=?",new String[]{id});
        db.execSQL("DELETE FROM rooms WHERE id=?",new Object[]{id});
        mirror.generation++;mirror.profile=null;mirror.erase();id=peer=code="";rev++;nm.cancel(52);
    }
    void pause(){delivery.pause();disconnect("自動配信を停止しました");}
    void disconnect(String s){
        Wire old=wire;wire=null;
        if(old!=null){old.close();ctx.stopService(new Intent(ctx,PeerService.class));}
        state(s);
    }
    void rejoin(){
        if(wire!=null){wire.close();wire=null;} open(false);
    }
    void open(boolean service){
        if(imported()||wire!=null||id.isEmpty())return;
        try{
            wire=new Wire(this,code,owner);
            if(service)ctx.startForegroundService(new Intent(ctx,PeerService.class));
            state(owner?"接続を準備中…":"招待した相手を待っています");
            wire.start();
        }catch(Exception|LinkageError e){disconnect("接続の初期化に失敗しました");}
    }
    boolean live(){return wire!=null&&wire.live;}
    boolean transmit(String type,String mid,String value){
        if(!live())return false;
        try{return wire.send(new JSONObject().put("t",type).put("id",mid).put("v",value).toString());}catch(Exception e){return false;}
    }
    void connected(){
        transmit("name","",name());
        state("P2P 接続中");wire.retryDirect();
    }
    boolean send(String text){
        if(imported()||id.isEmpty()||text.trim().isEmpty()||text.length()>2000)return false;
        String mid=UUID.randomUUID().toString();
        if(!save(mid,text,true))return false;
        if(wire==null)open(true);
        if(isRelay()){delivery.kick();delivery.schedule(true);}
        else if(wire!=null)wire.flush();
        publish();return true;
    }
    boolean save(String mid,String body,boolean mine){
        if(!store(id,mid,body,mine))return false;
        if(!mine)mirror.learn();rev++;return true;
    }
    boolean store(String id,String mid,String body,boolean mine){
        ContentValues c=new ContentValues();long time=System.currentTimeMillis();
        c.put("room",id);c.put("mid",mid);c.put("body",body);c.put("mine",mine?1:0);c.put("stamp",time);c.put("delivered",mine?2:6);
        long row=db.insertWithOnConflict("msgs",null,c,SQLiteDatabase.CONFLICT_IGNORE);
        if(row<0)return false;
        db.execSQL("UPDATE rooms SET stamp=?, unread=unread+? WHERE id=?",new Object[]{time,(!mine&&!visible.equals(id))?1:0,id});
        return true;
    }
    // Outgoing state 5 is terminal. Incoming 6 = unseen, 7 = receipt queued, 8 = sent.
    List<String> pendingReads(String room){
        List<String> ids=new ArrayList<>();
        try(Cursor c=db.rawQuery("SELECT mid FROM msgs WHERE room=? AND mine=0 AND delivered=7 ORDER BY rowid LIMIT 8",new String[]{room})){
            while(c.moveToNext())ids.add(c.getString(0));
        }
        return ids;
    }
    void viewed(String room,List<String> ids){
        if(imported()||ids.isEmpty()||!room.equals(id))return;
        db.beginTransaction();
        try{
            for(String mid:ids)db.execSQL("UPDATE msgs SET delivered=7 WHERE room=? AND mine=0 AND mid=? AND delivered=6",new Object[]{room,mid});
            db.setTransactionSuccessful();
        }finally{db.endTransaction();}
        if(isRelay())delivery.kick();
        else if(wire!=null)wire.flush();
    }
    void readSent(String room,String mid){
        db.execSQL("UPDATE msgs SET delivered=8 WHERE room=? AND mine=0 AND mid=? AND delivered=7",new Object[]{room,mid});
    }
    void markRead(String room,String mid){
        db.execSQL("UPDATE msgs SET delivered=5,seen_at=CASE WHEN delivered=5 THEN seen_at ELSE ? END WHERE room=? AND mid=? AND mine=1",new Object[]{System.currentTimeMillis(),room,mid});
        db.delete("deposits","room=? AND mid=?",new String[]{room,mid});
    }
    void receive(String json){
        if(!live())return;
        try{
            JSONObject o=new JSONObject(json);
            String type=o.getString("t"),mid=o.getString("id"),value=o.getString("v");
            if(type.equals("name")){
                String n=value.replaceAll("[\\p{Cntrl}\\p{Cf}]","").trim();
                if(n.length()>24||n.isEmpty())return;
                peer=n;db.execSQL("UPDATE rooms SET name=? WHERE id=?",new Object[]{n,id});publish();return;
            }
            if(!mid.matches("[0-9a-f-]{36}"))return;
            if(type.equals("read")){
                markRead(id,mid);transmit("read-ok",mid,"");rev++;publish();
            }else if(type.equals("read-ok")){
                readSent(id,mid);wire.inFlight.remove("r"+mid);wire.flush();
            }else if(type.equals("ack")){
                db.execSQL("UPDATE msgs SET delivered=1 WHERE room=? AND mid=? AND mine=1 AND delivered<>5",new Object[]{id,mid});wire.inFlight.remove(mid);wire.flush();rev++;publish();
            }else if(type.equals("msg")&&value.length()<=2000&&!value.trim().isEmpty()){
                boolean fresh=save(mid,value,false);transmit("ack",mid,"");
                if(!fresh)return;
                publish();
                if(!visible.equals(id)&&nm.areNotificationsEnabled()){
                    nm.notify(52,notice("inbox","新着メッセージ","タップしてトークを開く").setAutoCancel(true).build());
                }
            }
        }catch(JSONException|SecurityException ignored){}
    }
    Notification.Builder notice(String channel,String title,String text){
        return notice(channel,title,text,id);
    }
    Notification.Builder notice(String channel,String title,String text,String room){
        PendingIntent pi=PendingIntent.getActivity(ctx,51,new Intent(ctx,Talk.class).setData(android.net.Uri.parse("lab://open/"+room)).putExtra("open",room)
           .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP|Intent.FLAG_ACTIVITY_SINGLE_TOP),PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE);
        return new Notification.Builder(ctx,channel).setSmallIcon(ctx.getResources().getIdentifier("ic_stat","drawable",ctx.getPackageName()))
           .setVisibility(Notification.VISIBILITY_PRIVATE).setContentTitle(title).setContentText(text).setContentIntent(pi);
    }
}
