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
    boolean automatic(String key){return app.pref.getBoolean("starter-"+key,true);}
    void toggle(){
        String key=app.id;
        app.pref.edit().putBoolean("starter-"+key,!automatic(key)).apply();
        if(!automatic(key))cancelStarter(key);else prepare(key,profile);
        timer.tick();app.publish();
    }
    void cancelStarter(String key){
        app.db.delete("ai_turns","room=? AND kind=1 AND ok=3",new String[]{key});
        lab.queue.removeIf(j->j.key.equals(key)&&j.starter);
        if(lab.job!=null&&lab.job.key.equals(key)&&lab.job.starter)lab.job.cancel();
    }
    void prepare(String key,Persona p){
        if(!automatic(key)||p==null||p.n==0||lab.engine==0||lab.state!=Lab.IDLE&&lab.job==null)return;
        if(lab.job!=null&&lab.job.starter&&!lab.job.cancelled&&lab.job.key.equals(key))return;
        for(Job j:lab.queue)if(j.key.equals(key))return;
        long last=System.currentTimeMillis();
        try(Cursor c=app.db.rawQuery("SELECT kind,ok,due,opened FROM ai_turns WHERE room=? ORDER BY seq DESC LIMIT 1",new String[]{key})){
            if(c.moveToFirst()){
                if(c.getInt(0)==1||c.getInt(1)==2||c.getInt(1)==0)return;
                last=Math.max(last,Math.max(c.getLong(2),c.getLong(3)));
            }
        }
        Conversation flow=timer.flow(key);
        lab.simulate(new Job(key,p,flow.nextStart(last,new Random())));
    }
    void send(String q){
        String key=app.id;
        cancelStarter(key);
        lab.queue.removeIf(j->j.key.equals(key));
        if(lab.job!=null&&lab.job.key.equals(key))lab.job.cancel();
        Job j=new Job(q);
        if(j.silent){
            timer.finish(j,true);prepare(key,j.style);app.publish();
        }else lab.simulate(j);
    }
    final class Job {
        final String key,input;
        final Persona style;
        final long sent,seq;
        final boolean starter,silent;
        final int count;
        volatile boolean cancelled;
        void cancel(){cancelled=true;if(lab.state==Lab.RUNNING)lab.stopRun(lab.engine);}
        Job(String key,Persona p,long when){
            this.key=key;style=p;sent=when;seq=-1;starter=true;silent=false;count=1;
            Calendar cal=Calendar.getInstance();cal.setTimeInMillis(when);
            int h=cal.get(Calendar.HOUR_OF_DAY);
            String period=h<5?"深夜":h<11?"朝":h<17?"昼":h<20?"夕方":"夜";
            input="しばらく会話が空いた"+period+"に、あなたから新しい話題で自然に声をかけて。短い一言だけ。前の返事の続きや催促、実際に起きた出来事や予定の断定、相手の個人情報は避けて。";
        }
        Job(String q){
            key=app.id;style=profile;sent=System.currentTimeMillis();starter=false;
            Conversation flow=timer.flow(key);
            StringBuilder combined=new StringBuilder(q);
            int depth=0;
            app.db.beginTransaction();
            try{
                app.db.delete("ai_turns","room=? AND kind=2 AND ok=3",new String[]{key});
                try(Cursor c=app.db.rawQuery("SELECT seq,q,sent,ok FROM ai_turns WHERE room=? ORDER BY seq DESC LIMIT 12",new String[]{key})){
                    boolean chain=true;
                    while(c.moveToNext()){
                        long age=sent-c.getLong(2);
                        if(age>=Conversation.BREAK||age<0)break;
                        depth++;
                        int state=c.getInt(3);
                        if(chain&&(state==2||state==3||age<=Conversation.BURST&&(state==4||state==5))){
                            if(combined.length()<1100)combined.insert(0,c.getString(1)+"\n");
                        }else chain=false;
                    }
                }
                app.db.execSQL("UPDATE ai_turns SET ok=4,reply='',opened=CASE WHEN opened=0 THEN ? ELSE MIN(opened,?) END,due=0 WHERE room=? AND kind=0 AND ok IN (2,3)",
                    new Object[]{sent+flow.collect(),sent+flow.collect(),key});
                seq=timer.enqueue(key,q,sent);
                app.db.setTransactionSuccessful();
            }finally{app.db.endTransaction();}
            input=combined.toString();
            Random random=new Random();
            silent=Conversation.kind(input)!=0&&random.nextDouble()<flow.stopChance(q,depth);
            count=silent?0:flow.count(random);
        }
        int infer(){
            if(cancelled)return 2;
            ArrayDeque<String> history=new ArrayDeque<>();
            try(Cursor c=app.db.rawQuery("SELECT q,reply,ok,kind FROM ai_turns WHERE room=? AND ok IN (1,4,5) ORDER BY seq DESC LIMIT 12",new String[]{key})){
                String q="",answer="";
                while(c.moveToNext()){
                    if(c.getInt(2)==1){
                        if(!q.isEmpty())history.addFirst(Persona.pair(q,answer,lab.jp));
                        if(history.size()>=4){q="";break;}
                        answer=c.getString(1)+(q.isEmpty()&&!answer.isEmpty()?"\n"+answer:"");
                        q=c.getInt(3)==1?"（会話の始まり）":c.getString(0);
                    }else if(!q.isEmpty()&&q.length()<800)q=c.getString(0)+"\n"+q;
                }
                if(!answer.isEmpty()&&history.size()<4)history.addFirst(Persona.pair(q,answer,lab.jp));
            }
            String instruction=starter?"":(input.contains("\n")?"相手の連投をひとまとまりとして読んで。":"")+
                (count>1?"自然につながる短いメッセージを"+count+"通、改行で区切り、番号なしで書いて。":"短く一通だけ返して。")+
                "毎回質問を付けず、締めくくりには短い相づちで終えて。";
            String head=style.prefix(input,lab.jp,false),turn=Persona.question(instruction.isEmpty()?input:instruction+"\n相手の発言：\n"+input,lab.jp);
            while(!cancelled){
                int rc=lab.run(lab.engine,(head+String.join("",history)+turn).getBytes(StandardCharsets.UTF_8),64,false);
                if(rc!=-1)return rc;
                if(history.isEmpty()){
                    String shortTurn=Persona.question(instruction+"\n"+input.substring(Math.max(0,input.length()-400)),lab.jp);
                    return lab.run(lab.engine,(style.prefix(input,lab.jp,true)+shortTurn).getBytes(StandardCharsets.UTF_8),64,false);
                }
                history.removeFirst();
            }
            return 2;
        }
        void finish(boolean ok){
            if(cancelled)return;
            if(starter){
                if(ok&&automatic(key)){
                    timer.extra(key,lab.text.trim(),sent,1);
                    timer.tick();
                }
            }else{
                timer.finish(this,ok);
                if(ok)prepare(key,style);
            }
        }
    }
}
