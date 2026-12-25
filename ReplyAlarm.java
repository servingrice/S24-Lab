package jp.local.probe;
import android.app.*;
import android.content.*;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import java.util.*;

public final class ReplyAlarm extends BroadcastReceiver {
    public void onReceive(Context c,Intent i){MessengerApp.get(c).mirror.timer.tick();}
    static final class Timer {
        final MessengerApp app;
        final SQLiteDatabase db;
        final Lab lab;
        final AlarmManager alarms;
        final PendingIntent alarm;
        final Runnable wake=this::tick;
        long scheduled;
        int version;
        Timer(MessengerApp a){
            app=a;lab=(Lab)a.ctx;db=a.db;
            alarms=lab.getSystemService(AlarmManager.class);
            alarm=PendingIntent.getBroadcast(lab,45,new Intent(lab,ReplyAlarm.class),PendingIntent.FLAG_IMMUTABLE);
            db.beginTransaction();
            try{
                if(db.getVersion()<45){
                    db.execSQL("ALTER TABLE msgs ADD COLUMN seen_at INTEGER DEFAULT 0");
                    for(String col:new String[]{"sent","opened","due","seen"})
                        db.execSQL("ALTER TABLE ai_turns ADD COLUMN "+col+" INTEGER DEFAULT 0");
                    db.execSQL("CREATE INDEX ai_pending ON ai_turns(ok,room)");
                    db.setVersion(45);
                }
                db.execSQL("UPDATE ai_turns SET ok=0,reply='生成が中断されました。もう一度送信してください。' WHERE ok=2");
                db.setTransactionSuccessful();
            }finally{db.endTransaction();}
            lab.main.post(wake);
        }
        Rhythm rhythm(String key){
            Rhythm r=new Rhythm();
            try(Cursor c=db.rawQuery("SELECT mine,stamp,seen_at,n FROM (SELECT rowid AS seq,mine,stamp,seen_at,length(body) AS n FROM msgs WHERE room=? ORDER BY rowid DESC LIMIT 1000) ORDER BY seq",new String[]{key})){
                while(c.moveToNext())r.observe(c.getInt(0)==1,c.getLong(1),c.getLong(2),c.getInt(3));
            }
            return r;
        }
        long enqueue(String key,String q,long sent){
            ContentValues v=new ContentValues();v.put("room",key);v.put("q",q);v.put("sent",sent);v.put("reply","");v.put("ok",2);
            version++;
            return db.insertOrThrow("ai_turns",null,v);
        }
        void finish(Mirror.Job job,boolean ok){
            long now=System.currentTimeMillis();
            if(ok){
                long read=0,reply=0;
                try(Cursor c=db.rawQuery("SELECT MAX(opened),MAX(due) FROM ai_turns WHERE room=? AND ok=3",new String[]{job.key})){
                    if(c.moveToFirst()){read=c.getLong(0);reply=c.getLong(1);}
                }
                String body=lab.text.trim();
                long[] times=rhythm(job.key).plan(job.sent,now,job.input.length(),body.length(),read,reply,new Random());
                db.execSQL("UPDATE ai_turns SET ok=3,reply=?,opened=?,due=? WHERE seq=? AND ok=2",new Object[]{body,times[0],times[1],job.seq});
            }else{
                db.execSQL("UPDATE ai_turns SET ok=0,reply=?,due=? WHERE seq=? AND ok=2",new Object[]{lab.status,now,job.seq});version++;
            }
            tick();
        }
        void tick(){
            long now=System.currentTimeMillis(),next=Long.MAX_VALUE;
            Set<String> delivered=new HashSet<>();
            boolean changed=false;
            try(Cursor c=db.rawQuery("SELECT seq,room,opened,due,seen FROM ai_turns WHERE ok=3 ORDER BY seq",null)){
                while(c.moveToNext()){
                    long id=c.getLong(0),read=c.getLong(2),reply=c.getLong(3);
                    if(now<read&&c.getInt(4)==0){next=Math.min(next,read);continue;}
                    if(now>=reply){
                        db.execSQL("UPDATE ai_turns SET ok=1,seen=1 WHERE seq=?",new Object[]{id});
                        delivered.add(c.getString(1));changed=true;
                    }else{
                        if(c.getInt(4)==0){
                            db.execSQL("UPDATE ai_turns SET seen=1 WHERE seq=?",new Object[]{id});changed=true;
                        }
                        next=Math.min(next,reply);
                    }
                }
            }
            lab.main.removeCallbacks(wake);
            if(next!=Long.MAX_VALUE)lab.main.postDelayed(wake,Math.max(1,next-now));
            if(scheduled!=next){
                scheduled=next;
                if(next==Long.MAX_VALUE)alarms.cancel(alarm);
                else alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP,next,alarm);
            }
            if(changed){version++;app.publish();}
            for(String room:delivered)if(!room.equals(app.aiVisible)&&app.nm.areNotificationsEnabled()){
                Intent i=new Intent(lab,Talk.class).putExtra("mirror",room).setData(android.net.Uri.parse("lab://mirror/"+room))
                    .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP|Intent.FLAG_ACTIVITY_SINGLE_TOP);
                PendingIntent pi=PendingIntent.getActivity(lab,45,i,PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE);
                try{
                    app.nm.notify(room,45,new Notification.Builder(lab,InferService.DONE).setContentTitle("トークAIから返信が届きました")
                        .setContentIntent(pi).setAutoCancel(true).setSmallIcon(lab.getResources().getIdentifier("ic_stat","drawable",lab.getPackageName()))
                        .setVisibility(Notification.VISIBILITY_PRIVATE).build());
                }catch(SecurityException ignored){}
            }
        }
    }
}
