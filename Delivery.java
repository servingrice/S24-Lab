package jp.local.probe;
import android.app.*;
import android.app.job.*;
import android.content.*;
import android.database.Cursor;
import android.os.*;
import java.util.*;
import java.util.concurrent.*;

/** One mailbox per opted-in relay room. All state changes and SQLite commits run on main. */
final class Delivery {
    static final int PERIODIC=431,RETRY=432;
    final MessengerApp app;
    final JobScheduler jobs;
    final Handler main=new Handler(Looper.getMainLooper());
    final ExecutorService network=Executors.newFixedThreadPool(3);
    final Map<String,Box> boxes=new LinkedHashMap<>();
    Delivery(MessengerApp a){
        app=a;jobs=a.ctx.getSystemService(JobScheduler.class);
        a.db.execSQL("CREATE TABLE IF NOT EXISTS subscriptions(room TEXT PRIMARY KEY)");
        a.db.execSQL("CREATE TABLE IF NOT EXISTS deposits(room TEXT,mid TEXT,stamp INTEGER,PRIMARY KEY(room,mid))");
        try(Cursor c=a.db.rawQuery("SELECT id,code,owner FROM rooms JOIN subscriptions ON id=room",null)){
            while(c.moveToNext())boxes.put(c.getString(0),new Box(c.getString(0),c.getString(1),c.getInt(2)==1));
        }
        a.ctx.getSystemService(android.net.ConnectivityManager.class).registerDefaultNetworkCallback(
            new android.net.ConnectivityManager.NetworkCallback(){
                public void onAvailable(android.net.Network network){main.post(()->all(()->{}));}
            });
    }
    void schedule(boolean retry){
        if(boxes.isEmpty()){jobs.cancel(PERIODIC);jobs.cancel(RETRY);return;}
        int id=retry?RETRY:PERIODIC;
        if(jobs.getPendingJob(id)!=null)return;
        JobInfo.Builder b=new JobInfo.Builder(id,new ComponentName(app.ctx,MailJob.class))
            .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY).setPersisted(true);
        if(retry)b.setMinimumLatency(5000);else b.setPeriodic(15*60*1000L);
        jobs.schedule(b.build());
    }
    void enable(){
        if(!boxes.containsKey(app.id)){
            app.db.execSQL("INSERT OR IGNORE INTO subscriptions VALUES(?)",new Object[]{app.id});
            boxes.put(app.id,new Box(app.id,app.code,app.owner));
        }
        schedule(false);kick();
    }
    void pause(){
        Box b=boxes.remove(app.id);
        if(b!=null){
            app.db.delete("subscriptions","room=?",new String[]{app.id});
            main.removeCallbacks(b);b.finish();schedule(false);
        }
    }
    void kick(){Box b=boxes.get(app.id);if(b!=null)b.run();}
    void all(Runnable done){
        if(boxes.isEmpty()){done.run();return;}
        int[] count={boxes.size()};
        for(Box b:boxes.values()){
            b.callbacks.add(()->{if(--count[0]==0)done.run();});b.run();
        }
    }
    final class Box implements Runnable{
        final String room,code;
        final boolean owner;
        final List<Runnable> callbacks=new ArrayList<>();
        Mailbox client,reads;
        boolean busy,requested;
        int failures,round;
        long nextExpiryCheck;
        Box(String room,String code,boolean owner){this.room=room;this.code=code;this.owner=owner;}
        boolean active(){return app.id.equals(room)&&app.wire!=null&&app.wire.mail;}
        void finish(){
            for(Runnable r:new ArrayList<>(callbacks))r.run();
            callbacks.clear();
        }
        public void run(){
            if(boxes.get(room)!=this)return;
            if(busy){requested=true;return;}
            requested=false;
            main.removeCallbacks(this);busy=true;
            Map<String,String> pending=new LinkedHashMap<>();
            try(Cursor c=app.db.rawQuery("SELECT mid,body FROM msgs WHERE room=? AND mine=1 AND delivered=2 ORDER BY rowid LIMIT 8",new String[]{room})){
                while(c.moveToNext())pending.put(c.getString(0),c.getString(1));
            }
            List<String> viewed=app.pendingReads(room);
            boolean awaiting;
            try(Cursor c=app.db.rawQuery("SELECT 1 FROM msgs WHERE room=? AND ((mine=1 AND delivered IN (1,2,3,4)) OR (mine=0 AND delivered=8)) LIMIT 1",new String[]{room})){
                awaiting=c.moveToFirst();
            }
            String name=app.name();
            network.execute(()->{
                try{
                    if(client==null)client=new Mailbox(code,Wire.room(code),owner);
                    Mailbox.Result result=client.sync(name,client.confirm.isEmpty()?pending:Collections.emptyMap());
                    Mailbox.Result rr=null;
                    if(!viewed.isEmpty()||awaiting||(reads!=null&&!reads.confirm.isEmpty())){
                        try{
                            if(reads==null)reads=client.readBox();
                            rr=reads.syncReads(client.relay,viewed);
                        }catch(Exception ignored){ /* Keep receipts queued without blocking chat. */ }
                    }
                    Mailbox.Result received=rr;
                    main.post(()->complete(result,received,null,!pending.isEmpty()));
                }catch(Exception e){main.post(()->complete(null,null,e,!pending.isEmpty()));}
            });
        }
        void complete(Mailbox.Result result,Mailbox.Result rr,Exception error,boolean hadPending){
            busy=false;
            if(boxes.get(room)!=this)return;
            boolean again=false;
            if(error==null){
                failures=0;
                try{
                    commit(result,rr);
                    if(rr!=null)reads.confirm.addAll(rr.receipts);
                    client.confirm.addAll(result.receipts);
                    again=!result.receipts.isEmpty()||hadPending||requested||(rr!=null&&(!rr.receipts.isEmpty()||rr.uploaded.size()==8));
                }catch(android.database.SQLException ex){error=ex;}
            }
            if(error!=null){
                failures++;
                if(hadPending)schedule(true);
            }
            if(active()){
                String label=error==null?"暗号化中継 · 自動配信中":error instanceof Relay.Denied?
                    "中継の設定とサーバー版を確認 · 再試行中":"中継に未接続 · 再試行中";
                app.wire.live=error==null;
                if(!label.equals(app.status))app.state(label);
            }
            if(again&&++round<12){main.postDelayed(this,100);return;}
            round=0;finish();
            if(active())main.postDelayed(this,error==null?2200L:Math.min(30000L,3000L*failures));
            else if(again)schedule(true);
        }
        void commit(Mailbox.Result result,Mailbox.Result rr){
            boolean fresh=false,changed=false;
            String nick=null;
            app.db.beginTransaction();
            try{
                String[] expired={room,Long.toString(System.currentTimeMillis()-7L*86400000L)};
                if(android.os.SystemClock.elapsedRealtime()>=nextExpiryCheck){
                    nextExpiryCheck=android.os.SystemClock.elapsedRealtime()+60000;
                    ContentValues state=new ContentValues();state.put("delivered",4);
                    if(app.db.update("msgs",state,"mine=1 AND delivered=3 AND room=? AND mid IN (SELECT mid FROM deposits WHERE room=msgs.room AND stamp<?)",expired)>0)changed=true;
                    app.db.delete("deposits","room=? AND stamp<?",expired);
                }
                for(String id:result.uploaded){
                    app.db.execSQL("INSERT OR REPLACE INTO deposits VALUES(?,?,?)",new Object[]{room,id,System.currentTimeMillis()});
                    app.db.execSQL("UPDATE msgs SET delivered=3 WHERE room=? AND mine=1 AND mid=? AND delivered=2",new Object[]{room,id});
                    changed=true;
                }
                for(String[] m:result.incoming){
                    if("N".equals(m[0])){
                        String name=m[2].replaceAll("[\\p{Cntrl}\\p{Cf}]","").trim();
                        if(!name.isEmpty()&&name.length()<=24){
                            ContentValues v=new ContentValues();v.put("name",name);
                            if(app.db.update("rooms",v,"id=? AND name<>?",new String[]{room,name})>0){nick=name;changed=true;}
                        }
                    }else if("A".equals(m[0])){
                        app.db.delete("deposits","room=? AND mid=?",new String[]{room,m[1]});
                        app.db.execSQL("UPDATE msgs SET delivered=1 WHERE room=? AND mid=? AND mine=1 AND delivered<>5",new Object[]{room,m[1]});
                        changed=true;
                    }else{
                        fresh|=app.store(room,m[1],m[2],false);
                    }
                }
                if(rr!=null){
                    for(String mid:rr.uploaded)app.readSent(room,mid);
                    for(String[] m:rr.incoming){
                        if("M".equals(m[0])&&"read".equals(m[2])){
                            app.markRead(room,m[1]);changed=true;
                        }else if("A".equals(m[0])){
                            app.db.execSQL("UPDATE msgs SET delivered=9 WHERE room=? AND mid=? AND mine=0 AND delivered=8",new Object[]{room,m[1]});
                        }
                    }
                }
                app.db.setTransactionSuccessful();
            }finally{app.db.endTransaction();}
            if(nick!=null&&room.equals(app.id))app.peer=nick;
            if(fresh&&room.equals(app.id))app.mirror.learn();
            if(changed||fresh){app.rev++;app.publish();}
            if(fresh&&!room.equals(app.visible)&&app.nm.areNotificationsEnabled()){
                try{app.nm.notify(room,52,app.notice("inbox","新着メッセージ","タップしてトークを開く",room).setAutoCancel(true).build());}
                catch(SecurityException ignored){}
            }
        }
    }
}
