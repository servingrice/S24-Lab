package jp.local.probe;

import android.app.*;
import android.content.*;
import android.database.Cursor;
import android.database.sqlite.*;
import android.net.Uri;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.util.*;

final class LineImport {
    static final int PICK=470;
    final LabScreen host;
    final MessengerApp app;
    boolean busy;
    LineImport(LabScreen t){host=t;app=MessengerApp.get(t);}
    void choose(){
        if(busy)return;
        Intent i=new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*");
        try{host.startActivityForResult(i,PICK);}
        catch(ActivityNotFoundException e){host.note("ファイル選択アプリを利用できません");host.abandonImport();}
    }
    boolean alive(){return !host.isFinishing()&&!host.isDestroyed();}
    void error(String message){
        if(!alive())return;
        new AlertDialog.Builder(host).setTitle("履歴を読み込めません").setMessage(message)
            .setOnCancelListener(d->host.abandonImport()).setNegativeButton("閉じる",(d,i)->host.abandonImport()).setPositiveButton("選び直す",(d,i)->choose()).show();
    }
    void read(Uri uri){
        if(uri==null||!"content".equals(uri.getScheme())){error("共有されたファイルを開けませんでした。");return;}
        parse(uri,null);
    }
    void parse(Uri uri,String text){
        if(busy)return;
        busy=true;host.note("LINEの履歴を端末内で解析しています");
        app.mirror.worker.execute(()->{
            LineHistory result=null;
            try(InputStream stream=text!=null?new ByteArrayInputStream(text.getBytes(java.nio.charset.StandardCharsets.UTF_8)):
                host.getContentResolver().openInputStream(uri)){
                result=LineHistory.read(stream);
            }catch(Exception ignored){}
            LineHistory file=result;
            host.runOnUiThread(()->{
                busy=false;if(!alive())return;
                if(file==null||file.rows.isEmpty())error("LINEの「トーク履歴を送信」で保存したテキスト（.txt）を選んでください。日付・時刻・発言者・本文が必要です。バックアップやZIPは対象外です。");
                else if(file.counts.size()<2)error("発言者を2人以上識別できませんでした。別々の表示名で双方の本文がある履歴を選んでください。");
                else preview(file);
            });
        });
    }
    Spinner picker(LinearLayout parent,List<String> labels){
        Spinner s=new Spinner(host,Spinner.MODE_DIALOG);
        ArrayAdapter<String> adapter=new ArrayAdapter<>(host,android.R.layout.simple_spinner_item,labels);
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        s.setAdapter(adapter);parent.addView(s,-1,host.dp(50));return s;
    }
    void preview(LineHistory file){
        ArrayList<String> names=new ArrayList<>(file.counts.keySet()),labels=new ArrayList<>();
        names.sort((x,y)->Integer.compare(file.counts.get(y),file.counts.get(x)));
        for(String name:names)labels.add(name+"  ·  "+file.counts.get(name)+"通");
        ScrollView scroll=new ScrollView(host);
        LinearLayout form=host.col();scroll.addView(form);host.pad(form,22,6);
        host.label(form,"発言者を確認してください。本人への接続や送信はありません。相手の同意を得て利用してください。",14,host.muted);
        host.strong(host.label(form,"自分",14,host.teal));
        Spinner me=picker(form,labels);
        host.strong(host.label(form,"AIにする相手",14,host.purple));
        Spinner peer=picker(form,labels);peer.setSelection(1);
        LinearLayout swapRow=host.row(form);
        host.weight(host.button(swapRow,"自分と相手を入れ替える",false,v->{
            int old=me.getSelectedItemPosition();me.setSelection(peer.getSelectedItemPosition());peer.setSelection(old);
        }));
        TextView details=host.label(form,"",14,host.ink);
        host.label(form,"選んだ2人の直近1,000通までを端末内に保存します。既読時刻と同じ分内の秒数は推定です。"+(names.size()>2?" グループでは他の人の発言を除くため、返信の対応は概算です。":""),13,host.muted);
        AlertDialog dlg=new AlertDialog.Builder(host).setTitle("LINE履歴からAIを作成").setView(scroll)
            .setOnCancelListener(d->host.abandonImport()).setNegativeButton("キャンセル",(d,i)->host.abandonImport()).setPositiveButton("読み込む",null).create();
        dlg.show();
        Button ok=dlg.getButton(-1);
        Runnable update=()->{
            int m=me.getSelectedItemPosition(),p=peer.getSelectedItemPosition();
            if(m<0||p<0||m==p){details.setText("自分と相手に別の名前を選んでください");ok.setEnabled(false);return;}
            List<LineHistory.Row> rows=file.pair(names.get(m),names.get(p));
            int mine=0;for(LineHistory.Row x:rows)if(x.name.equals(names.get(m)))mine++;
            boolean valid=mine>0&&mine<rows.size();
            ok.setEnabled(valid);
            if(!valid){details.setText("この組み合わせでは直近の双方の発言が不足しています");return;}
            java.text.SimpleDateFormat fmt=new java.text.SimpleDateFormat("yyyy/M/d",Locale.JAPAN);
            details.setText(fmt.format(new Date(rows.get(0).stamp))+" 〜 "+fmt.format(new Date(rows.get(rows.size()-1).stamp))+
                "\n自分 "+mine+"通  ·  相手 "+(rows.size()-mine)+"通\n写真・スタンプ等の除外 "+file.skipped+"件");
        };
        AdapterView.OnItemSelectedListener listener=new AdapterView.OnItemSelectedListener(){
            public void onItemSelected(AdapterView<?> p,View v,int pos,long id){update.run();}
            public void onNothingSelected(AdapterView<?> p){ok.setEnabled(false);}
        };
        me.setOnItemSelectedListener(listener);peer.setOnItemSelectedListener(listener);update.run();
        ok.setOnClickListener(v->{
            String self=names.get(me.getSelectedItemPosition()),other=names.get(peer.getSelectedItemPosition());
            if(self.equals(other)||busy)return;
            busy=true;dlg.dismiss();host.note("履歴を保存しています");
            app.mirror.worker.execute(()->{
                try{
                    String key=save(app.db,file,self,other);
                    host.runOnUiThread(()->{
                        busy=false;if(!alive())return;
                        host.imported(key);
                    });
                }catch(Exception e){host.runOnUiThread(()->{busy=false;error("保存できませんでした。履歴の内容と空き容量を確認してください。");});}
            });
        });
    }
    static String save(SQLiteDatabase db,LineHistory file,String me,String peer)throws Exception{
        List<LineHistory.Row> rows=file.pair(me,peer);
        StringBuilder identity=new StringBuilder();
        boolean self=false,other=false;
        for(LineHistory.Row row:rows){
            if(row.name.equals(me))self=true;else other=true;
            identity.append(row.stamp).append(':').append(row.name.length()).append(':').append(row.name)
                .append(row.body.length()).append(':').append(row.body);
        }
        if(!self||!other||me.equals(peer))throw new IllegalArgumentException();
        String key="line-"+Wire.room(me.length()+":"+me+identity);
        long[] times=LineHistory.estimate(rows);
        db.beginTransaction();
        try{
            try(Cursor c=db.rawQuery("SELECT 1 FROM rooms WHERE id=?",new String[]{key})){
                if(c.moveToFirst()){db.setTransactionSuccessful();return key;}
            }
            db.execSQL("INSERT INTO rooms(id,code,owner,name,stamp) VALUES(?,?,0,?,?)",new Object[]{key,"LINE",peer,System.currentTimeMillis()});
            try(SQLiteStatement insert=db.compileStatement("INSERT INTO msgs(room,mid,mine,body,stamp,delivered) VALUES(?,?,?,?,?,0)")){
                for(int i=0;i<rows.size();i++){
                    LineHistory.Row row=rows.get(i);
                    insert.bindString(1,key);insert.bindString(2,"line-"+i);insert.bindLong(3,row.name.equals(me)?1:0);
                    insert.bindString(4,row.body);insert.bindLong(5,times[i]);insert.executeInsert();
                }
            }
            db.setTransactionSuccessful();
        }finally{db.endTransaction();}
        return key;
    }
}
