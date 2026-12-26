package jp.local.probe;
import java.io.*;
import java.util.*;
import java.util.regex.*;
import java.nio.charset.*;
import java.time.*;

final class LineHistory {
    static final int LIMIT=1000;
    static final Pattern DATE=Pattern.compile("^\\s*(\\d{4})[./年-](\\d{1,2})[./月-](\\d{1,2})日?\\s*(?:[（(]?[月火水木金土日](?:曜日|曜)?[）)]?|[（(]?[A-Za-z]{3,9}[）)]?)?\\s*$");
    static final Pattern TIME=Pattern.compile("^\\s*(?:(\\d{4})[./年-](\\d{1,2})[./月-](\\d{1,2})日?(?:[（(][月火水木金土日][）)])?\\s+)?(午前|午後|AM|PM)?\\s*(\\d{1,2})[:：](\\d{2})(?::(\\d{2}))? *(AM|PM)?[\\t 　]+(.+)$",Pattern.CASE_INSENSITIVE);
    static final Pattern SKIP=Pattern.compile("(?i)^(?:\\[(?:スタンプ|写真|画像|動画|ビデオ|ファイル|ボイスメッセージ|位置情報|連絡先|アルバム|ノート|Sticker|Photo|Video|Voice message|File|Location|Contact)s?\\]|(?:☎\\s*)?(?:通話時間.*|通話をキャンセルしました|不在着信|応答なし)|(?:メッセージの)?送信を取り消しました|(?:写真|動画|スタンプ|ファイル)を送信しました)$");
    static final class Row {
        final String name,body;
        final long stamp;
        final boolean minute;
        Row(String n,String b,long t,boolean m){name=n;body=b;stamp=t;minute=m;}
    }
    final LinkedHashMap<String,Integer> counts=new LinkedHashMap<>();
    final ArrayDeque<Row> rows=new ArrayDeque<>();
    int skipped,chars;
    String author;
    long stamp;
    boolean minute;
    final StringBuilder body=new StringBuilder();
    static LineHistory read(InputStream stream)throws IOException{
        if(stream==null)throw new IOException("ファイルを開けませんでした。");
        BufferedInputStream in=new BufferedInputStream(stream);
        in.mark(8192);
        byte[] start=new byte[4096];int n=0,k;
        while(n<start.length&&(k=in.read(start,n,start.length-n))>0)n+=k;
        in.reset();
        Charset charset=StandardCharsets.UTF_8;
        if(n>=2&&((start[0]==-1&&start[1]==-2)||(start[0]==-2&&start[1]==-1)))charset=StandardCharsets.UTF_16;
        else{
            CharsetDecoder decoder=charset.newDecoder();
            if(decoder.decode(java.nio.ByteBuffer.wrap(start,0,n),java.nio.CharBuffer.allocate(4096),false).isError())
                charset=Charset.forName("Shift_JIS");
        }
        LineHistory file=new LineHistory();
        // Reject long binary records before readLine can allocate the whole attachment.
        Reader checked=new FilterReader(new InputStreamReader(in,charset.newDecoder())){
            int lineLength;
            @Override public int read(char[] buffer,int offset,int length)throws IOException{
                int count=super.read(buffer,offset,length);
                for(int i=offset;i<offset+count;i++){
                    char ch=buffer[i];
                    if(ch=='\n'||ch=='\r')lineLength=0;
                    else if(ch==0||++lineLength>65536)throw new IOException("テキスト形式の履歴を選んでください。");
                }
                return count;
            }
        };
        try(BufferedReader reader=new BufferedReader(checked)){
            String s;LocalDate day=null;boolean quoted=false;
            while((s=reader.readLine())!=null){
                if(s.startsWith("\uFEFF"))s=s.substring(1);
                if(quoted){
                    if(file.body.length()<4000)file.body.append('\n').append(s);
                    if(s.trim().endsWith("\"")){quoted=false;file.finish();}
                    continue;
                }
                if(s.isEmpty())continue;
                Matcher d=DATE.matcher(s);
                if(d.matches()){file.finish();day=date(d);continue;}
                Matcher time=TIME.matcher(s);
                if(time.matches()){
                    file.finish();
                    if(time.group(1)!=null)day=date(time);
                    if(day==null)continue;
                    String rest=time.group(9);
                    int tab=rest.indexOf('\t');
                    if(tab<0){
                        if(s.indexOf('\t')>=0)continue;
                        tab=rest.indexOf(' ');if(tab<0)tab=rest.indexOf('　');
                    }
                    if(tab<1||tab>120)continue;
                    String name=rest.substring(0,tab).trim();
                    if(name.isEmpty()||name.contains("送信を取り消し")||name.startsWith("☎"))continue;
                    int hour=Integer.parseInt(time.group(5)),min=Integer.parseInt(time.group(6));
                    String mer=time.group(4)!=null?time.group(4):time.group(8);
                    if(mer!=null){
                        if(hour>12)continue;
                        hour=hour%12+("午後".equals(mer)||"PM".equalsIgnoreCase(mer)?12:0);
                    }
                    file.minute=time.group(7)==null;
                    int sec=file.minute?0:Integer.parseInt(time.group(7));
                    try{file.stamp=day.atTime(hour,min,sec).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli();}
                    catch(DateTimeException bad){continue;}
                    file.author=name;
                    String content=rest.substring(tab+1).trim();
                    file.body.append(content);
                    quoted=content.startsWith("\"")&&(content.length()==1||!content.endsWith("\""));
                }else if(file.author!=null&&file.body.length()<4000){
                    file.body.append('\n').append(s);
                }
            }
            file.finish();
        }
        return file;
    }
    static LocalDate date(Matcher m){
        try{return LocalDate.of(Integer.parseInt(m.group(1)),Integer.parseInt(m.group(2)),Integer.parseInt(m.group(3)));}
        catch(DateTimeException e){return null;}
    }
    void finish(){
        if(author==null)return;
        String name=author,s=body.toString().trim();author=null;body.setLength(0);
        if(s.length()>1&&s.startsWith("\"")&&s.endsWith("\""))s=s.substring(1,s.length()-1).replace("\"\"","\"").trim();
        if(s.isEmpty()||SKIP.matcher(s).matches()||counts.size()>=500&&!counts.containsKey(name)){skipped++;return;}
        s=Persona.clip(s,2000);
        counts.put(name,counts.getOrDefault(name,0)+1);
        rows.addLast(new Row(name,s,stamp,minute));chars+=s.length();
        while(rows.size()>20000||chars>4000000)chars-=rows.removeFirst().body.length();
    }
    List<Row> pair(String me,String peer){
        ArrayList<Row> selected=new ArrayList<>();
        for(Iterator<Row> it=rows.descendingIterator();it.hasNext()&&selected.size()<LIMIT;){
            Row x=it.next();
            if(x.name.equals(me)||x.name.equals(peer))selected.add(x);
        }
        Collections.reverse(selected);
        selected.sort(Comparator.comparingLong(r->r.stamp));
        return selected;
    }
    // Distribute timestamps within a minute only for estimating intervals, never as observed reads.
    static long[] estimate(List<Row> rows){
        long[] times=new long[rows.size()];
        for(int i=0;i<times.length;){
            int end=i+1;Row row=rows.get(i);
            while(end<times.length&&rows.get(end).stamp==row.stamp)end++;
            long width=row.minute?60000L:1000L;
            if(end<times.length)width=Math.min(width,rows.get(end).stamp-row.stamp);
            for(int j=i;j<end;j++)times[j]=row.stamp+(j-i)*width/(end-i+1);
            i=end;
        }
        return times;
    }
}
