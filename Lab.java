package jp.local.probe;
import android.app.*;
import android.os.*;
import android.content.*;
import android.net.Uri;
import android.database.Cursor;
import android.provider.OpenableColumns;
import java.util.*;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.*;

public class Lab extends Application {
    static { System.loadLibrary("probe"); }
    native long load(int fd);
    native int run(long h,byte[] text,int limit,boolean fresh);
    native void release(long h);
    native void stopRun(long h);
    native void resetRun(long h);
    native boolean isJP(long h); native int threads(long h);
    final ExecutorService worker=Executors.newSingleThreadExecutor();
    final Handler main=new Handler(Looper.getMainLooper());
    static final int IDLE=0,LOADING=1,PENDING=2,RUNNING=3;
    int state,revision;
    long engine;
    boolean jp,stop;
    String status="モデルを選択してください",meta="端末内で処理  /  外部通信なし",metrics="初回応答  —      生成速度  —";
    String model="",title="S24 Local Lab",draft="";
    final ArrayList<String> chat=new ArrayList<>();
    final ArrayDeque<String> history=new ArrayDeque<>();
    Runnable observer;
    SharedPreferences prefs;
    final Map<String,String> library=new LinkedHashMap<>();
    @Override public void onCreate(){
        super.onCreate();prefs=getSharedPreferences("models",MODE_PRIVATE);
        for(Map.Entry<String,?> x:prefs.getAll().entrySet())if(x.getKey().startsWith("content://"))
            library.put(x.getKey(),(String)x.getValue());
        InferService.channels(this);
    }
    Mirror.Job job;
    void publish(){
        if(observer!=null)observer.run();
        if(MessengerApp.instance!=null)MessengerApp.instance.publish();
    }
    final ArrayDeque<Mirror.Job> queue=new ArrayDeque<>();
    String previousStatus;
    boolean busy(String key){
        if(job!=null&&job.key.equals(key))return true;
        for(Mirror.Job j:queue)if(j.key.equals(key))return true;
        return false;
    }
    void simulate(Mirror.Job j){
        if(job!=null){queue.add(j);publish();return;}
        previousStatus=status;
        job=j;stop=false;state=PENDING;
        resetRun(engine);publish();
        try{startForegroundService(new Intent(this,InferService.class));}
        catch(RuntimeException ex){generate(null);}
    }
    void clear(){
        history.clear();chat.clear();draft="";revision++;
        metrics="初回応答  —      生成速度  —";
        if(engine!=0)status="準備完了";
        getSystemService(NotificationManager.class).cancel(42);
    }
    static String shortName(String name){
        String n=name.toLowerCase(Locale.ROOT);
        if(n.equals("qwen3-0.6b-q4_0.gguf"))return "Qwen3  0.6B";
        if(n.equals("qwen3-1.7b-q4_0.gguf"))return "Qwen3  1.7B";
        if(n.equals("llm-jp-4-8b-instruct-q3_k_m.gguf"))return "LLM-jp-4  8B";
        return name.replaceFirst("(?i)\\.gguf$","");
    }
    static String mode(String name){
        String n=name.toLowerCase(Locale.ROOT);
        if(n.contains("0.6b"))return "最速";
        if(n.contains("1.7b"))return "バランス";
        if(n.contains("llm-jp"))return "日本語・高負荷";
        return "追加モデル";
    }
    String register(Uri u){
        try(Cursor c=getContentResolver().query(u,new String[]{OpenableColumns.DISPLAY_NAME},null,null,null)){
            if(c==null||!c.moveToFirst())return null;
            String n=c.getString(0);
            if(n==null||!n.toLowerCase(Locale.ROOT).endsWith(".gguf"))return null;
            getContentResolver().takePersistableUriPermission(u,Intent.FLAG_GRANT_READ_URI_PERMISSION);
            library.put(u.toString(),n);
            prefs.edit().putString(u.toString(),n).apply();
            return u.toString();
        }catch(Exception ignored){return null;}
    }
    void forget(String key){
        library.remove(key);prefs.edit().remove(key).apply();
        try{getContentResolver().releasePersistableUriPermission(Uri.parse(key),Intent.FLAG_GRANT_READ_URI_PERMISSION);}catch(Exception ignored){}
    }
    void select(String uri){
        if(state!=IDLE)return;
        long old=engine;engine=0;model="";clear();state=LOADING;
        String name=library.get(uri);title=uri.isEmpty()?"S24 Local Lab":shortName(name);
        status=uri.isEmpty()?"解放中…":"読み込み中…";
        meta=uri.isEmpty()?"端末内で処理  /  外部通信なし":name;publish();
        worker.execute(()->{
            release(old);
            long time=SystemClock.elapsedRealtime();long h=0,size=0;
            if(!uri.isEmpty()){
                try(ParcelFileDescriptor f=getContentResolver().openFileDescriptor(Uri.parse(uri),"r")){
                    size=f.getStatSize();h=load(f.getFd());
                }catch(Exception ignored){}
            }
            long got=h,bytes=size;
            main.post(()->{
                state=IDLE;engine=got;revision++;
                if(got!=0){
                    model=uri;jp=isJP(got);status="準備完了";
                    prefs.edit().putString("last",uri).apply();
                    meta=String.format(Locale.US,"%.2f GB    /    読込 %.2f 秒    /    CPU × %d",bytes/1e9,(SystemClock.elapsedRealtime()-time)/1000.0,threads(got));
                }else if(!uri.isEmpty()){
                    status="読み込み失敗";
                    meta="LLM-jp-4 8B / Qwen3 の対応GGUFを再選択";
                    prefs.edit().remove("last").apply();
                }else{status="モデルを解放しました";prefs.edit().remove("last").apply();}
                publish();
            });
        });
    }
    String turn;
    boolean fresh;
    void begin(String msg,boolean standard){
        if(state!=IDLE||engine==0||msg.isEmpty())return;
        if(standard)clear();
        String clean=msg.replace("<|","＜|");
        turn=jp?"<|start|>user<|message|>"+clean+"<|end|><|start|>assistant<|channel|>final<|message|>":
            "<|im_start|>user\n"+clean+"<|im_end|>\n<|im_start|>assistant\n<think>\n\n</think>\n\n";
        fresh=history.isEmpty();draft="";stop=false;
        state=PENDING;status="生成を開始…";metrics="最初のトークンを待っています";
        chat.add(msg);chat.add("…");revision++;
        getSystemService(NotificationManager.class).cancel(42);
        resetRun(engine);publish();
        try{startForegroundService(new Intent(this,InferService.class));}
        catch(RuntimeException ex){generate(null);}
    }
    void cancel(){
        if(state==RUNNING||state==PENDING){stop=true;stopRun(engine);status="停止中…";publish();}
    }
    long beginNanos,first,lastPost;
    int count;
    String text;
    void emit(byte[] bytes,int n){
        long now=System.nanoTime();if(n==1)first=now;
        count=n;last=now;
        text=new String(bytes,StandardCharsets.UTF_8);
        if(n!=1 && now-lastPost<55000000L)return;
        push(now);
    }
    long last;
    void push(long now){
        lastPost=now;
        String current=text.endsWith("\uFFFD")?text.substring(0,text.length()-1):text;
        String speed=count<2?"—":String.format(Locale.US,"%.2f",(count-1)*1e9/(now-first));
        String result=String.format(Locale.US,"初回 %.2f 秒   /   %s tok/s   /   %d tok",(first-beginNanos)/1e9,speed,count);
        main.post(()->{
            if(job!=null)return;
            metrics=result;
            if(!current.trim().isEmpty())chat.set(chat.size()-1,current.trim());
            publish();
        });
    }
    void generate(InferService service){
        if(state!=PENDING)return;
        state=RUNNING;if(job==null)status=service==null?"画面内で生成中":"生成中";publish();
        ArrayDeque<String> prev=new ArrayDeque<>(history);
        long ptr=engine;
        worker.execute(()->{
            count=0;text="";lastPost=first=0;beginNanos=System.nanoTime();
            int rc;
            if(job!=null){try{rc=job.infer();}catch(RuntimeException e){rc=-2;}}else do{
                String prompt=(jp?"":"<|im_start|>system\n自然な日本語で短く答えて。返信文だけを書いて。<|im_end|>\n")+String.join("",prev)+turn;
                rc=run(ptr,prompt.getBytes(StandardCharsets.UTF_8),64,fresh);
                if(rc!=-1||prev.isEmpty())break;
                prev.removeFirst();
            }while(true);
            if(count>0)push(last);
            int code=rc;
            main.post(()->{
                boolean success=(code==0||code==1)&&count>0&&!text.trim().isEmpty()&&!stop;
                if(stop||code==2)status="停止しました";
                else if(code==-1)status="入力が長すぎます";
                else if(code<0)status="推論エラー";
                else if(!success)status="出力なし";
                else status=code==1?"生成完了  ·  64トークン上限":"生成完了";
                if(count==0&&job==null)metrics="計測値なし";
                if(job!=null)job.finish(success);else if(text.trim().isEmpty())chat.set(chat.size()-1,status);
                if(success&&job==null){
                    history.clear();history.addAll(prev);
                    history.add(turn+text+(jp?"<|end|>":"<|im_end|>\n"));
                }
                if(job!=null){
                    status=previousStatus;
                    if(!queue.isEmpty()){
                        job=queue.remove();state=PENDING;stop=false;resetRun(engine);publish();generate(service);return;
                    }
                }
                if(service!=null)service.complete(success,stop||code==2);
                job=null;state=IDLE;publish();
            });
        });
    }
}


