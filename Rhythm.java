package jp.local.probe;
import java.util.*;

/** Times are local observations. Pair a burst's final message with the next incoming turn. */
final class Rhythm {
    static final long MAX=86400000L;
    static final class Sample {
        final long sent,read;
        final int length;
        long reply;
        Sample(long t,long seen,int n){
            sent=t;length=n;
            long d=seen-t;
            read=d>0&&d<=MAX?d:0;
        }
    }
    final List<Sample> samples=new ArrayList<>();
    Sample last;
    void observe(boolean mine,long stamp,long seen,int len){
        if(mine){last=new Sample(stamp,seen,len);samples.add(last);}
        else if(last!=null){
            long d=stamp-last.sent;
            if(d>0&&d<=MAX)last.reply=d;
            last=null;
        }
    }
    Sample pick(int length,long sent,boolean reading,Random rng){
        double total=0;
        Sample choice=null;
        for(Sample s:samples){
            if((reading?s.read:s.reply)==0)continue;
            double hour=Math.abs((s.sent%MAX)-(sent%MAX))/3600000.0;
            double distance=Math.min(hour,24-hour)/4+Math.abs(Math.log((length+4.0)/(s.length+4.0)));
            double weight=1/(1+distance*distance);
            total+=weight;
            if(rng.nextDouble()*total<weight)choice=s;
        }
        return choice;
    }
    long[] plan(long sent,long done,int length,int output,long priorRead,long priorReply,Random rng){
        Sample response=pick(length,sent,false,rng);
        Sample opened=response!=null&&response.read>0&&response.read<response.reply?response:pick(length,sent,true,rng);
        long gap=1800+Math.min(30000,output*130)+rng.nextInt(2500);
        long read=opened!=null?opened.read:response!=null?Math.max(500,response.reply/4):2200+rng.nextInt(4200);
        long reply=response!=null?response.reply:read+gap;
        if(read>=reply)reply=read+gap;
        long at=Math.max(Math.max(done,sent+read),priorRead);
        // Keep the observed typing gap when generation has already missed both targets.
        long spacing=at>=sent+reply?Math.min(reply-read,gap):0;
        long answer=Math.max(Math.max(at+Math.max(900,spacing),sent+reply),priorReply+1200);
        return new long[]{at,answer};
    }
    String report(){
        List<Long> seen=new ArrayList<>(),reply=new ArrayList<>();
        for(Sample s:samples){if(s.read>0)seen.add(s.read);if(s.reply>0)reply.add(s.reply);}
        return "送信からの時間（中央値）\n既読まで  "+summary(seen)+"\n返信まで  "+summary(reply)+"\n記録がない項目は推定値を使います。";
    }
    static String summary(List<Long> values){
        if(values.isEmpty())return "記録なし";
        Collections.sort(values);int n=values.size();
        long ms=(values.get(n/2)+values.get((n-1)/2))/2;
        return (ms<60000?String.format(Locale.JAPAN,"%.1f秒",ms/1000.0):ms/60000+"分"+ms/1000%60+"秒")+"（"+n+"件）";
    }
}
