package jp.local.probe;
import android.app.job.*;
import java.util.*;

public class MailJob extends JobService {
    final Set<JobParameters> pending=new HashSet<>();
    public boolean onStartJob(JobParameters p){
        Delivery d=MessengerApp.get(this).delivery;
        if(d.boxes.isEmpty())return false;
        pending.add(p);
        d.all(()->{
            if(!pending.remove(p))return;
            boolean retry=p.getJobId()==Delivery.RETRY&&d.boxes.values().stream().anyMatch(b->b.failures>0);
            jobFinished(p,retry);
        });
        return true;
    }
    public boolean onStopJob(JobParameters p){pending.remove(p);return true;}
}
