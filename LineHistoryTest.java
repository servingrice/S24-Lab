package jp.local.probe;
import java.io.*;
import java.nio.charset.*;
import java.util.*;
public class LineHistoryTest {
    static LineHistory parse(String s,Charset cs)throws Exception{
        return LineHistory.read(new ByteArrayInputStream(s.getBytes(cs)));
    }
    public static void main(String[] argv)throws Exception{
        String data="[LINE] 架空のトーク履歴\r\n保存日時：2026/12/25\r\n\r\n2026/12/24(木)\r\n午後11:59\t自分\tまた明日\r\n"+
            "2026.12.25 金曜日\n午前12:01\t相 手\t\"おはよう\n12:00 予定 だよ\"\n"+
            "00:02\t相 手\t[スタンプ]\n00:03\t自分がメッセージの送信を取り消しました\n00:04\t自分\tうん\n00:04\t相 手\tいいね\n"+
            "00:04\t別人\tこれは対象外\n00:05\t相 手\t[写真]\n";
        for(Charset cs:new Charset[]{StandardCharsets.UTF_8,StandardCharsets.UTF_16,Charset.forName("Shift_JIS")}){
            LineHistory f=parse(data,cs);
            assert f.counts.size()==3&&f.skipped==2:f.counts;
            List<LineHistory.Row> pair=f.pair("自分","相 手");
            assert pair.size()==4&&pair.get(1).body.equals("おはよう\n12:00 予定 だよ");
            long[] t=LineHistory.estimate(pair);
            assert t[1]-t[0]==120000&&t[3]>t[2]&&t[3]-t[2]<60000;
            Persona p=new Persona();Rhythm r=new Rhythm();
            for(int i=0;i<pair.size();i++){
                LineHistory.Row x=pair.get(i);boolean mine=x.name.equals("自分");
                p.observe(mine,x.body);r.observe(mine,t[i],0,x.body.length());
            }
            assert p.n==2&&r.samples.size()==2&&r.samples.get(0).reply==120000;
        }
        LineHistory alt=parse("\uFEFF2026年12月1日（火）\n9:12 A テスト\n09:12:20 B 了解\n2026/12/02 10:00\tA\t次\n",StandardCharsets.UTF_8);
        assert alt.rows.size()==3;
        assert parse("2026/02/30\n00:01 A invalid",StandardCharsets.UTF_8).rows.isEmpty();
        assert parse("",StandardCharsets.UTF_8).rows.isEmpty();
        assert parse("普通のテキスト",StandardCharsets.UTF_8).rows.isEmpty();
        for(String invalid:new String[]{"a".repeat(65537),"binary\u0000data"}){
            try{parse(invalid,StandardCharsets.UTF_8);throw new AssertionError("invalid attachment");}
            catch(IOException expected){}
        }
        StringBuilder big=new StringBuilder("2026/12/01(火)\n");
        for(int i=0;i<22000;i++)big.append("10:10\t").append(i%2==0?"A":"B").append('\t').append(i).append('\n');
        LineHistory f=parse(big.toString(),StandardCharsets.UTF_8);
        assert f.pair("A","B").size()==1000&&f.pair("A","B").get(0).body.equals("21000");
        System.out.println("PASS encoding, multiline, system events, midnight, same minute, group, timing, 22000 messages");
    }
}
