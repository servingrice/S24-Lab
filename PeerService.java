package jp.local.probe;
import android.app.*;
import android.os.*;
import android.content.*;

public class PeerService extends Service {
    public IBinder onBind(Intent i){return null;}
    public int onStartCommand(Intent i,int flags,int startId){
        MessengerApp a=MessengerApp.get(this);
        if(i!=null&&"end".equals(i.getAction())){a.pause();stopSelf();return START_NOT_STICKY;}
        PendingIntent stop=PendingIntent.getService(this,53,new Intent(this,PeerService.class).setAction("end"),PendingIntent.FLAG_IMMUTABLE);
        startForeground(51,a.notice("peer","トーク","メッセージを自動で送受信します").setOngoing(true)
            .addAction(new Notification.Action.Builder((android.graphics.drawable.Icon)null,"切断",stop).build()).build());
        if(a.wire==null)stopSelf();
        return START_NOT_STICKY;
    }
}
