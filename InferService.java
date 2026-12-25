package jp.local.probe;
import android.app.*;
import android.os.*;
import android.content.*;

public class InferService extends Service {
    static final String LIVE="generate",DONE="complete";
    static void channels(Context c){
        NotificationManager m=c.getSystemService(NotificationManager.class);
        m.createNotificationChannel(new NotificationChannel(LIVE,"回答を生成中",NotificationManager.IMPORTANCE_LOW));
        m.createNotificationChannel(new NotificationChannel(DONE,"回答の完成",NotificationManager.IMPORTANCE_DEFAULT));
    }
    PowerManager.WakeLock lock;
    boolean started;
    @Override public IBinder onBind(Intent i){return null;}
    Notification.Builder notice(String channel,String title,String body){
        Mirror.Job job=((Lab)getApplication()).job;
        Intent target=job==null?new Intent(this,Main.class):new Intent(this,Talk.class).putExtra("mirror",job.key);
        PendingIntent view=PendingIntent.getActivity(this,job==null?0:43,target
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP|Intent.FLAG_ACTIVITY_CLEAR_TOP),PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT);
        return new Notification.Builder(this,channel).setContentTitle(title).setContentText(body)
            .setContentIntent(view).setSmallIcon(getResources().getIdentifier("ic_stat","drawable",getPackageName()))
            .setVisibility(Notification.VISIBILITY_PRIVATE).setShowWhen(true);
    }
    @Override public int onStartCommand(Intent i,int flags,int id){
        Lab lab=(Lab)getApplication();
        if("STOP".equals(i==null?null:i.getAction())){
            if(started)lab.cancel();else stopSelf();
            return START_NOT_STICKY;
        }
        if(started)return START_NOT_STICKY;
        if(lab.state!=Lab.PENDING){stopSelf();return START_NOT_STICKY;}
        try{
            PendingIntent stop=PendingIntent.getService(this,1,new Intent(this,InferService.class).setAction("STOP"),PendingIntent.FLAG_IMMUTABLE);
            Notification.Builder builder=lab.job!=null?notice(LIVE,"演算中",""):notice(LIVE,"回答を生成中",lab.title+"  ·  端末内で処理しています")
                .addAction(new Notification.Action.Builder((android.graphics.drawable.Icon)null,"停止",stop).build());
            if(lab.job!=null&&Build.VERSION.SDK_INT>=31)
                builder.setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE);
            Notification n=builder.setOngoing(true).build();
            startForeground(41,n);started=true;
            lock=getSystemService(PowerManager.class).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK,"S24Lab:reply");
            lock.acquire(10*60*1000L);
        }catch(RuntimeException ex){
            unlock();stopForeground(STOP_FOREGROUND_REMOVE);stopSelf();lab.generate(null);return START_NOT_STICKY;
        }
        lab.generate(this);return START_NOT_STICKY;
    }
    void complete(boolean success,boolean cancelled){
        unlock();stopForeground(STOP_FOREGROUND_REMOVE);started=false;
        NotificationManager m=getSystemService(NotificationManager.class);
        if(((Lab)getApplication()).job==null&&!cancelled&&m.areNotificationsEnabled()){
            try{
                m.notify(42,notice(DONE,success?"回答が完成しました":"生成できませんでした","タップして S24 Local Lab で確認")
                  .setAutoCancel(true).build());
            }catch(SecurityException ignored){}
        }
        stopSelf();
    }
    void unlock(){if(lock!=null&&lock.isHeld())lock.release();}
    @Override public void onDestroy(){unlock();super.onDestroy();}
}
