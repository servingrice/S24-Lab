package jp.local.probe;
import java.util.*;
class RhythmTest{
    public static void main(String[] args){
        Random rng=new Random(123);
        long t=1000000000;
        Rhythm r=new Rhythm();
        long[] initial=r.plan(t,t+500,4,8,0,0,rng);
        assert initial[0]>t+500&&initial[1]>initial[0];
        r.observe(true,t,t+3000,7);
        r.observe(false,t+11000,0,4);
        r.observe(false,t+14000,0,9);
        long[] pair=r.plan(t,t+500,7,1,0,0,rng);
        assert pair[0]==t+3000&&pair[1]==t+11000;
        long[] slow=r.plan(t,t+16000,7,1,0,0,rng);
        assert slow[0]>=t+16000&&slow[1]>slow[0];
        long[] later=r.plan(t+10,t+510,7,1,slow[0],slow[1],rng);
        assert later[0]>=slow[0]&&later[1]>slow[1];
        Rhythm old=new Rhythm();
        old.observe(true,t,0,1);old.observe(true,t+1000,0,1);old.observe(false,t+9000,0,2);
        assert old.samples.get(0).reply==0&&old.samples.get(1).reply==8000;
        assert old.plan(t,t+10,2,2,0,0,rng)[1]==t+8000;
        old.observe(true,t,t-1,1);old.observe(false,t+86400001L,0,2);
        assert old.samples.get(2).read==0&&old.samples.get(2).reply==0;
        for(int i=0;i<1000;i++){
            long end=t+rng.nextInt(40000);
            long[] p=r.plan(t,end,4,6,0,0,rng);
            assert p[0]>=end&&p[1]>p[0];
        }
        System.out.println("PASS cold start, observed pair, burst, late generation, ordering, outliers, 1000 trials");
    }
}
