package jp.local.probe;

import android.app.*;
import android.os.*;
import android.content.*;
import android.net.Uri;
import android.view.*;
import android.widget.*;
import java.util.*;

/** Only the import preview is exported. Never forward the sender's Intent to chat. */
public final class LineShare extends LabScreen {
    private LineImport importer;
    private TextView status;
    private String savedRoom;
    @Override public void onCreate(Bundle state){
        super.onCreate(state);
        LinearLayout page=col();page.setGravity(Gravity.CENTER);pad(page,24,20);
        page.setBackgroundColor(0xfff3f7f9);setContentView(page);
        strong(label(page,"S24 Local Lab",16,teal));
        strong(label(page,"LINE履歴の取り込み",23,ink));
        status=label(page,"この端末で履歴を確認しています…",14,muted);
        importer=new LineImport(this);
        if(state!=null&&state.getString("saved")!=null){imported(state.getString("saved"));return;}
        if(state!=null&&state.getBoolean("picking"))return;
        try{receive(getIntent());}
        catch(RuntimeException ex){importer.error("共有された内容を開けませんでした。履歴のテキストを1件選んでください。");}
    }
    @SuppressWarnings("deprecation")
    void receive(Intent i){
        boolean multi=Intent.ACTION_SEND_MULTIPLE.equals(i.getAction());
        if(!multi&&!Intent.ACTION_SEND.equals(i.getAction())){finish();return;}
        LinkedHashSet<Uri> sources=new LinkedHashSet<>();
        if(multi){
            ArrayList<Uri> files=i.getParcelableArrayListExtra(Intent.EXTRA_STREAM);
            if(files!=null)sources.addAll(files);
        }else{
            Uri file=i.getParcelableExtra(Intent.EXTRA_STREAM);
            if(file!=null)sources.add(file);
        }
        CharSequence text=i.getCharSequenceExtra(Intent.EXTRA_TEXT);
        ClipData clip=i.getClipData();
        if(clip!=null){
            for(int n=0;n<clip.getItemCount();n++){
                ClipData.Item item=clip.getItemAt(n);
                if(item.getUri()!=null)sources.add(item.getUri());
                if(text==null)text=item.getText();
            }
        }
        if(sources.isEmpty()&&i.getData()!=null)sources.add(i.getData());
        if(sources.size()>1){
            importer.error("複数の履歴をまとめて取り込めません。1件ずつ共有してください。");return;
        }
        if(!sources.isEmpty()){
            Uri uri=sources.iterator().next();
            if(uri==null||!"content".equals(uri.getScheme())||uri.getAuthority()==null){
                importer.error("この共有形式を開けません。保存した .txt を選び直してください。");return;
            }
            importer.read(uri);return;
        }
        if(!multi&&text!=null&&text.length()>0){
            importer.parse(null,text.toString());return;
        }
        importer.error("共有された履歴がありません。LINEの「トーク履歴を送信」を使ってください。");
    }
    boolean picking;
    @Override public void startActivityForResult(Intent i,int code){
        if(code==LineImport.PICK)picking=true;
        super.startActivityForResult(i,code);
    }
    @Override protected void onActivityResult(int request,int result,Intent data){
        super.onActivityResult(request,result,data);
        if(request==LineImport.PICK){
            picking=false;
            if(result==RESULT_OK&&data!=null)importer.read(data.getData());else finish();
        }
    }
    @Override protected void onSaveInstanceState(Bundle b){
        super.onSaveInstanceState(b);b.putBoolean("picking",picking);b.putString("saved",savedRoom);
    }
    @Override void abandonImport(){finish();}
    @Override void imported(String key){
        savedRoom=key;
        if(hasWindowFocus()||resumed)openRoom();
        else status.setText("取り込みが完了しました");
    }
    boolean resumed;
    @Override protected void onResume(){
        super.onResume();resumed=true;
        if(savedRoom!=null)openRoom();
    }
    @Override protected void onPause(){resumed=false;super.onPause();}
    void openRoom(){
        if(isFinishing())return;
        Lab lab=(Lab)getApplication();
        String last=lab.prefs.getString("last","");
        if(lab.state==Lab.IDLE&&lab.engine==0&&lab.library.containsKey(last))lab.select(last);
        startActivity(new Intent(this,Talk.class).putExtra("mirror",savedRoom)
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP|Intent.FLAG_ACTIVITY_SINGLE_TOP));
        finish();
    }
}
