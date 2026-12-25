package jp.local.probe;
import java.util.*;
public class ConversationTest{
    public static void main(String[] args){
        Random r=new Random(10);
        long t=1700000000000L;
        Conversation f=new Conversation();
        double base=f.stopChance("了解",1);
        assert f.nextStart(t,r)>=t+Conversation.DAY;
        for(int i=0;i<30;i++){
            f.observe(false,"おはよう",t);f.observe(false,"ねえ",t+2400);f.observe(false,"起きた？",t+6400);
            f.observe(true,"起きた",t+12000);f.observe(true,"了解",t+16000);
            t+=Conversation.DAY;
        }
        assert f.sessions==29&&f.starts.size()==29&&f.runs[3]==30;
        assert f.stopChance("了解",1)>base&&f.stopChance("もう寝る？",10)==0;
        assert f.collect()==5800;
        int triples=0;
        for(int i=0;i<500;i++){
            if(f.count(r)==3)triples++;
            long d=f.interval(r);
            assert d==2400||d==4000;
            long next=f.nextStart(t,r);
            assert next>=t+Conversation.BREAK&&Math.abs(next-t-Conversation.DAY)<1200000;
        }
        assert triples>400;
        assert Conversation.split("そうだね！明日どう？朝なら空いてる",3).size()==3;
        assert Conversation.split("おはよう",3).size()==1;
        assert Conversation.split("まず\\n次\\n最後".replace("\\n","\n"),2).size()==2;
        Conversation g=new Conversation();
        for(int i=0;i<30;i++){
            g.observe(true,"了解",t);
            g.observe(false,"よろしく",t+4000);t+=Conversation.DAY;
        }
        assert g.stopChance("了解",1)<base&&g.starts.isEmpty();
        System.out.println("PASS session starts, learned endings, questions, burst counts, gaps and segmentation");
    }
}
