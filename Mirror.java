package jp.local.probe;
import android.database.Cursor;
import java.util.*;
import java.util.concurrent.*;
import java.nio.charset.StandardCharsets;

final class Mirror {
    final MessengerApp app;
    final Lab lab;
    final ExecutorService worker=Executors.newSingleThreadExecutor();
    volatile int generation;
    Persona profile;
    final ReplyAlarm.Timer timer;
    Mirror(MessengerApp a){
        app=a;lab=(Lab)a.ctx;
        a.db.execSQL("CREATE TABLE IF NOT EXISTS ai_turns(seq INTEGER PRIMARY KEY,room TEXT,q TEXT,reply TEXT,ok INTEGER)");
        a.db.execSQL("CREATE INDEX IF NOT EXISTS ai_room ON ai_turns(room,seq)");
        timer=new ReplyAlarm.Timer(a);
    }
    void learn(){
        String key=app.id;
        int token=++generation;
        profile=null;
        worker.execute(()->{
            if(token!=generation)return;
            Persona p=new Persona();
            try(Cursor c=app.db.rawQuery("SELECT mine,body FROM (SELECT rowid AS seq,mine,body FROM msgs WHERE room=? ORDER BY rowid DESC LIMIT 1000) ORDER BY seq",new String[]{key})){
                while(c.moveToNext()){
                    if(token!=generation)return;
                    p.observe(c.getInt(0)!=0,c.getString(1));
                }
            }
            lab.main.post(()->{if(token==generation){profile=p;app.publish();}});
        });
    }
    void erase(){
        app.db.delete("ai_turns","room=?",new String[]{app.id});
        app.nm.cancel(43);app.nm.cancel(app.id,45);timer.version++;timer.tick();
    }
    final class Job {
        final String key=app.id;
        final Persona style=profile;
        final String input;
        final long sent=System.currentTimeMillis(),seq;
        Job(String q){input=q;seq=timer.enqueue(key,input,sent);}
        int infer(){
            ArrayDeque<String> history=new ArrayDeque<>();
            try(Cursor c=app.db.rawQuery("SELECT q,reply FROM ai_turns WHERE room=? AND ok IN (1,3) ORDER BY seq DESC LIMIT 4",new String[]{key})){
                while(c.moveToNext())history.addFirst(Persona.pair(c.getString(0),c.getString(1),lab.jp));
            }
            String head=style.prefix(input,lab.jp,false),turn=Persona.question(input,lab.jp);
            while(true){
                int rc=lab.run(lab.engine,(head+String.join("",history)+turn).getBytes(StandardCharsets.UTF_8),64,false);
                if(rc!=-1)return rc;
                if(history.isEmpty())return lab.run(lab.engine,(style.prefix(input,lab.jp,true)+turn).getBytes(StandardCharsets.UTF_8),64,false);
                history.removeFirst();
            }
        }
        void finish(boolean ok){
            timer.finish(this,ok);
        }
    }
}
