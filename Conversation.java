package jp.local.probe;
import java.util.*;
import java.util.regex.*;

final class Conversation {
    static final long BREAK=45*60000L, BURST=90000L, DAY=86400000L;
    static final Pattern BYE=Pattern.compile("おやす|またね|また明日|じゃあね|ばいばい|バイバイ|寝るね|失礼します|おつかれさま|お疲れ様|good ?night|bye",Pattern.CASE_INSENSITIVE);
    static final Pattern ACK=Pattern.compile("^(うん|はい|了解|りょ|おけ|わかった|なるほど|そっか|ありがと|どうも|ok|thx|そうだね|👍|笑|w+)",Pattern.CASE_INSENSITIVE);
    static int kind(String s){
        if(s.contains("?")||s.contains("？")||s.matches(".*(教えて|どう思う|お願い|何時|できる|わかる|ですか)[。！!]*$"))return 0;
        if(BYE.matcher(s).find())return 1;
        return s.length()<=18&&ACK.matcher(s).find()?2:3;
    }
    static final class Start {
        final long gap,time;
        Start(long d,long t){gap=d;time=t;}
    }
    final List<Start> starts=new ArrayList<>();
    final List<Long> gaps=new ArrayList<>(),myGaps=new ArrayList<>();
    final int[] ends=new int[4],answered=new int[4],runs=new int[4];
    final Map<String,int[]> words=new HashMap<>();
    int sessions,run,rounds,lateEnds,lateReplies;
    boolean mine;
    String text;
    long stamp;
    void observe(boolean self,String body,long t){
        if(text!=null&&t<stamp)return;
        long d=t-stamp;
        boolean fresh=text==null||d>=BREAK;
        if(text!=null&&mine&&(fresh||!self)){
            int k=kind(text);
            (fresh?ends:answered)[k]++;
            if(rounds>=6){if(fresh)lateEnds++;else lateReplies++;}
            if(text.length()<=32)words.computeIfAbsent(text.trim(),v->new int[2])[fresh?0:1]++;
        }
        if(fresh){
            if(text!=null){
                sessions++;
                if(!self)starts.add(new Start(d,t));
            }
            rounds=0;
        }
        if(text!=null&&self==mine&&d<=BURST&&d>=500){
            if(self)myGaps.add(d);
            else {gaps.add(d);runs[run]--;run=Math.min(3,run+1);runs[run]++;}
        }else if(!self){run=1;runs[1]++;}
        if(fresh||mine!=self)rounds++;
        mine=self;stamp=t;text=body;
    }
    double stopChance(String input,int depth){
        int k=kind(input);
        if(k==0)return 0;
        double prior=k==1?.76:k==2?.34:.025;
        int[] exact=words.getOrDefault(input.trim(),new int[2]);
        double p=(ends[k]+2*prior+2*exact[0])/(2+ends[k]+answered[k]+2*exact[0]+2*exact[1]);
        if(depth>=6&&lateEnds+lateReplies>=3)p=.75*p+.25*lateEnds/(lateEnds+lateReplies);
        return Math.min(k==3?.18:.95,p);
    }
    int count(Random r){
        int all=runs[1]+runs[2]+runs[3];
        double x=r.nextDouble()*(all+4);
        return x<runs[3]+.12?3:x<runs[3]+runs[2]+.65?2:1;
    }
    long interval(Random r){
        return gaps.isEmpty()?2000+r.nextInt(3600):Math.max(1200,Math.min(60000,gaps.get(r.nextInt(gaps.size()))));
    }
    long collect(){
        if(myGaps.isEmpty())return 5500;
        List<Long> values=new ArrayList<>(myGaps);Collections.sort(values);
        return Math.max(3500,Math.min(20000,values.get(values.size()/2)+1800));
    }
    long nextStart(long last,Random rng){
        Calendar when=Calendar.getInstance();
        long min=last+BREAK;
        if(starts.isEmpty()){
            min=last+DAY*Math.min(7,1+sessions/2);
            when.setTimeInMillis(min);
            when.set(Calendar.HOUR_OF_DAY,10+rng.nextInt(11));when.set(Calendar.MINUTE,rng.nextInt(60));
        }else{
            Start sample=starts.get(rng.nextInt(starts.size()));
            long typical=Math.min(14*DAY,sample.gap);
            long extra=Math.max(0,sessions/starts.size()-1L);
            long target=last+Math.min(14*DAY,typical+extra*DAY/2);
            when.setTimeInMillis(target);
            Calendar actual=Calendar.getInstance();actual.setTimeInMillis(sample.time);
            when.set(Calendar.HOUR_OF_DAY,actual.get(Calendar.HOUR_OF_DAY));
            when.set(Calendar.MINUTE,actual.get(Calendar.MINUTE));
            when.add(Calendar.MINUTE,rng.nextInt(21)-10);
            min=Math.max(min,target-3*3600000L);
            if(when.getTimeInMillis()>target+12*3600000L)when.add(Calendar.DAY_OF_YEAR,-1);
        }
        while(when.getTimeInMillis()<min)when.add(Calendar.DAY_OF_YEAR,1);
        return when.getTimeInMillis();
    }
    String report(){
        return "会話の区切り（45分以上）  "+sessions+"回\n相手から開始  "+starts.size()+"回\n相手の連投  "+(runs[2]+runs[3])+"回（3通以上 "+runs[3]+"回）\nこちらの発言で終了  "+Arrays.stream(ends).sum()+"回"+
            (starts.isEmpty()?"\n開始時刻は記録が集まるまで日中〜夜に推定します。":"");
    }
    static List<String> split(String body,int count){
        List<String> result=new ArrayList<>();
        for(String s:body.trim().split("\\s*(?:\\r?\\n|｜｜|\\|\\|)+\\s*")){
            s=s.replaceFirst("^[-・•]\\s+","").trim();
            if(!s.isEmpty()&&!result.contains(s))result.add(s);
        }
        if(result.isEmpty())result.add(body.trim());
        while(result.size()>count){String tail=result.remove(count);result.set(count-1,result.get(count-1)+"\n"+tail);}
        while(result.size()<count){
            int best=-1,at=0,score=0;
            for(int i=0;i<result.size();i++){
                String s=result.get(i);
                Matcher m=Pattern.compile("[。！!？?…]+|(?<=[a-zA-Z])\\.\\s+").matcher(s);
                while(m.find()){
                    int n=Math.min(m.end(),s.length()-m.end());
                    if(n>=2&&n>score){score=n;at=m.end();best=i;}
                }
            }
            if(best<0)break;
            String s=result.get(best);result.set(best,s.substring(0,at).trim());result.add(best+1,s.substring(at).trim());
        }
        return result;
    }
}
