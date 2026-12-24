package jp.local.probe;

import android.app.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.graphics.*;
import android.graphics.drawable.*;
import android.net.Uri;
import android.os.*;
import android.provider.*;
import android.view.*;
import android.widget.*;
import android.text.*;
import java.util.*;

public class Main extends Activity {
    Lab lab;
    final int ink=0xff122839,muted=0xff51697a,teal=0xff006e62,white=0xffffffff;
    final String test="友達から「明日ひま？ラーメン食べに行かない？」と来た。行けるとカジュアルに一言で返して。";
    final String travel="京都を日帰りで旅行する友達に、朝から夜までのおすすめの過ごし方を日本語で200文字ほどで紹介して。";
    Button send,bench,reset,notice;
    TextView model,status,stats,system,info,answer;
    LinearLayout chat,card;
    EditText entry;
    ScrollView scroll;
    int rev=-1;
    boolean visible;
    final Runnable update=this::render;
    int dp(int n){return Math.round(n*getResources().getDisplayMetrics().density);}
    GradientDrawable bg(int color,int radius){
        GradientDrawable d=new GradientDrawable();d.setColor(color);d.setCornerRadius(dp(radius));return d;
    }
    LinearLayout box(LinearLayout parent,boolean row){
        LinearLayout b=new LinearLayout(this);b.setOrientation(row?0:1);
        if(parent!=null)parent.addView(b,-1,-2);return b;
    }
    TextView label(LinearLayout p,String s,int size,int color){
        TextView t=new TextView(this);t.setTextSize(size);t.setTextColor(color);t.setText(s);
        t.setPadding(0,dp(2),0,dp(2));p.addView(t,-1,-2);return t;
    }
    Button button(LinearLayout p,String s,boolean strong,View.OnClickListener action){
        Button b=new Button(this);b.setText(s);b.setTextSize(14);b.setAllCaps(false);
        b.setMinimumWidth(0);b.setMinWidth(0);b.setPadding(dp(4),0,dp(4),0);
        b.setBackground(bg(strong?teal:0xffdeece9,14));b.setTextColor(strong?white:teal);
        b.setOnClickListener(action);
        LinearLayout.LayoutParams l=new LinearLayout.LayoutParams(0,dp(48),1);
        l.setMargins(dp(2),dp(4),dp(2),dp(4));p.addView(b,l);return b;
    }
    void enable(View b,boolean active){b.setEnabled(active);b.setAlpha(active?1f:.45f);}
    void single(TextView t){t.setSingleLine();t.setEllipsize(TextUtils.TruncateAt.END);}
    void weighted(View v,int weight){v.setLayoutParams(new LinearLayout.LayoutParams(0,-2,weight));}
    @Override public void onCreate(Bundle saved){
        super.onCreate(saved);lab=(Lab)getApplication();
        getWindow().setStatusBarColor(0xfff2f6f8);getWindow().setNavigationBarColor(0xfff2f6f8);
        
        LinearLayout root=box(null,false);root.setBackgroundColor(0xfff2f6f8);
        root.setPadding(dp(14),dp(4),dp(14),dp(7));setContentView(root); getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR|View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
        LinearLayout header=box(root,true);header.setGravity(Gravity.CENTER_VERTICAL);
        TextView title=label(header,"ローカルAI",15,teal);title.setTypeface(Typeface.DEFAULT_BOLD);weighted(title,1); button(header,"トーク",true,v->startActivity(new Intent(this,Talk.class)));
        notice=button(header,"完了通知",false,v->permission(true));notice.setTextSize(12);
        card=box(root,false);card.setBackground(bg(ink,18));card.setPadding(dp(15),dp(9),dp(15),dp(11));
        card.setOnClickListener(v->{if(lab.state==Lab.IDLE)choose();});
        LinearLayout top=box(card,true);top.setGravity(Gravity.CENTER_VERTICAL);
        model=label(top,"",21,white);model.setTypeface(Typeface.DEFAULT_BOLD);single(model);weighted(model,1);
        TextView more=label(top,"選択  ▾",13,0xff83ead1);more.setLayoutParams(new LinearLayout.LayoutParams(-2,-2));
        status=label(card,"",14,0xff83ead1);
        info=label(card,"",12,0xffc2d5df);single(info);
        stats=label(card,"",14,white);stats.setTypeface(Typeface.DEFAULT_BOLD);
        system=label(root,"",12,muted);system.setGravity(Gravity.CENTER);system.setPadding(0,dp(6),0,dp(3));
        LinearLayout r=box(root,true);
        bench=button(r,"定型テスト",false,v->new AlertDialog.Builder(this).setTitle("履歴を消して計測")
            .setItems(new String[]{"短い返信  /  ラーメンの誘い","長めの文章  /  旅行の提案"},(d,i)->begin(i==0?test:travel,true)).show());
        reset=button(r,"会話を消去",false,v->{lab.clear();entry.setText("");render();});
        scroll=new ScrollView(this);root.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
        chat=box(null,false);scroll.addView(chat);
        r=box(root,true);r.setGravity(Gravity.CENTER_VERTICAL);
        entry=new EditText(this);entry.setTextSize(16);entry.setHint("メッセージを入力");entry.setTextColor(ink);
        entry.setHintTextColor(muted);entry.setMaxLines(3);entry.setSaveEnabled(false);
        entry.setFilters(new InputFilter[]{new InputFilter.LengthFilter(2048)});
        entry.setText(lab.draft);entry.setBackground(bg(white,15));entry.setPadding(dp(12),dp(11),dp(10),dp(11));
        entry.addTextChangedListener(new TextWatcher(){
            public void beforeTextChanged(CharSequence s,int a,int b,int c){}
            public void onTextChanged(CharSequence s,int a,int b,int c){lab.draft=s.toString();}
            public void afterTextChanged(Editable s){}
        });
        r.addView(entry,new LinearLayout.LayoutParams(0,-2,3));
        send=button(r,"送信",true,v->{
            if(lab.state>=Lab.PENDING){lab.cancel();return;}
            if(lab.engine==0){choose();return;}
            String msg=entry.getText().toString().trim();if(!msg.isEmpty())begin(msg,false);
        });
        if(lab.engine==0 && lab.state==Lab.IDLE && lab.chat.isEmpty() && saved==null){
            String last=lab.prefs.getString("last","");
            if(lab.library.containsKey(last)){
                lab.prefs.edit().remove("last").apply();
                lab.select(last);
            }
        }
        render();
        if(saved==null)permission(false);
    }
    void permission(boolean user){
        if(Build.VERSION.SDK_INT>=33&&checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED
            && !lab.prefs.getBoolean("asked",false)){
            lab.prefs.edit().putBoolean("asked",true).apply();
            requestPermissions(new String[]{android.Manifest.permission.POST_NOTIFICATIONS},17);
        }else if(user){
            startActivity(new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE,getPackageName()));
        }
    }
    void showNotice(){
        NotificationManager m=getSystemService(NotificationManager.class);
        boolean on=m.areNotificationsEnabled()&&m.getNotificationChannel(InferService.DONE).getImportance()>0;
        notice.setText(on?"完了通知  ON":"完了通知  OFF");
    }
    @Override public void onRequestPermissionsResult(int code,String[] p,int[] r){super.onRequestPermissionsResult(code,p,r);showNotice();}
    @Override protected void onResume(){super.onResume();showNotice();}
    @Override protected void onStart(){super.onStart();visible=true;lab.observer=update;render();system.post(health);}
    @Override protected void onStop(){
        visible=false;if(lab.observer==update)lab.observer=null;
        system.removeCallbacks(health);super.onStop();
    }
    final Runnable health=new Runnable(){public void run(){
        if(!visible)return;
        ActivityManager.MemoryInfo m=new ActivityManager.MemoryInfo();
        getSystemService(ActivityManager.class).getMemoryInfo(m);
        int heat=getSystemService(PowerManager.class).getCurrentThermalStatus();
        String[] scale={"通常","軽微","中程度","高","重大","緊急","終了"};
        system.setText(String.format(Locale.US,"空き %.2f GB   /   アプリ PSS %.2f GB   /   熱 %s",m.availMem/1e9,Debug.getPss()*1024.0/1e9,scale[Math.min(6,Math.max(0,heat))]));
        system.postDelayed(this,3000);
    }};
    void begin(String msg,boolean standard){
        entry.setText("");lab.begin(msg,standard);
    }
    void render(){
        boolean idle=lab.state==Lab.IDLE,live=lab.state>=Lab.PENDING;
        model.setText(lab.model.isEmpty()&&idle?"モデルを選択":lab.title);
        status.setText(lab.status);info.setText(lab.meta);stats.setText(lab.metrics);
        card.setEnabled(idle);enable(bench,idle&&lab.engine!=0);enable(reset,idle&&!lab.chat.isEmpty());
        enable(send,idle||(live&&!lab.stop));entry.setEnabled(idle);
        send.setText(live?"停止":lab.engine==0?"選択":"送信");
        if(rev!=lab.revision){
            rev=lab.revision;chat.removeAllViews();answer=null;
            if(lab.chat.isEmpty()){
                if(lab.state==Lab.LOADING){label(chat,"モデルを準備しています…",14,muted);}else if(lab.engine==0){
                    label(chat,"",9,muted);
                    label(chat,"モデルを登録して始める",18,ink).setTypeface(Typeface.DEFAULT_BOLD);
                    label(chat,"上のカードから「GGUFを追加」を選びます。複数のファイルを長押しで選択して登録できます。",14,muted);
                    label(chat,"Qwen3 0.6B  ·  速度重視\nQwen3 1.7B  ·  速度と品質のバランス\nLLM-jp-4 8B  ·  高負荷",14,teal);
                }else label(chat,"回答は端末内で生成します。別のアプリに移っても生成を続けます。会話は保存しません。",14,muted);
            }
            for(int i=0;i<lab.chat.size();i++)answer=bubble(lab.chat.get(i),i%2==0);
            bottom();
        }
        if(answer!=null&&!lab.chat.isEmpty()){
            String text=lab.chat.get(lab.chat.size()-1);
            if(!answer.getText().toString().equals(text)){answer.setText(text);bottom();}
        }
    }
    void choose(){
        ArrayList<String> ids=new ArrayList<>(lab.library.keySet());
        ids.sort(Comparator.comparing(i->rank(lab.library.get(i))));
        ArrayList<String> rows=new ArrayList<>();
        for(String id:ids){
            String name=lab.library.get(id);
            rows.add((id.equals(lab.model)?"✓  ":"")+Lab.shortName(name)+"\n"+Lab.mode(name)+"  ·  "+name);
        }
        rows.add("＋  GGUFを追加");
        if(lab.engine!=0)rows.add("メモリからモデルを解放");
        if(!ids.isEmpty())rows.add("登録を解除…");
        AlertDialog dlg=new AlertDialog.Builder(this).setTitle("モデルを選択")
            .setNegativeButton("閉じる",null).create();
        ScrollView sv=new ScrollView(this);LinearLayout menu=box(null,false);sv.addView(menu);
        menu.setPadding(dp(16),dp(6),dp(16),dp(6));
        for(int index=0;index<rows.size();index++){
            final int pos=index;
            TextView line=label(menu,rows.get(pos),pos<ids.size()?14:15,ink);
            line.setPadding(dp(12),dp(13),dp(12),dp(13));line.setMinHeight(dp(48));
            if(pos==ids.size())line.setTextColor(teal);
            if(pos<ids.size()&&ids.get(pos).equals(lab.model))line.setBackground(bg(0xffdef3ec,14));
            line.setOnClickListener(v->{
                dlg.dismiss();
                if(pos<ids.size()){String id=ids.get(pos);if(!id.equals(lab.model))switchTo(id);}
                else if(pos==ids.size())pick();
                else if(lab.engine!=0&&pos==ids.size()+1)switchTo("");
                else remove(ids);
            });
        }
        dlg.setView(sv);dlg.show();
    }
    int rank(String name){
        if(name.contains("0.6B"))return 0;
        if(name.contains("1.7B"))return 1;
        return 2;
    }
    void switchTo(String id){
        Runnable change=()->{entry.setText("");lab.select(id);};
        if(lab.chat.isEmpty()&&entry.length()==0)change.run();
        else new AlertDialog.Builder(this).setTitle("会話を消去しますか？")
            .setMessage("切り替えると、この画面の会話と入力内容が消えます。")
            .setPositiveButton("続ける",(d,i)->change.run()).setNegativeButton("戻る",null).show();
    }
    void remove(ArrayList<String> ids){
        ids.remove(lab.model);
        if(ids.isEmpty()){Toast.makeText(this,"使用中のモデルは先に解放してください",Toast.LENGTH_LONG).show();return;}
        String[] rows=new String[ids.size()];for(int i=0;i<rows.length;i++)rows[i]=lab.library.get(ids.get(i));
        new AlertDialog.Builder(this).setTitle("登録だけを解除（ファイルは保持）")
            .setItems(rows,(d,i)->{lab.forget(ids.get(i));choose();}).setNegativeButton("戻る",null).show();
    }
    void pick(){
        startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT)
           .putExtra(DocumentsContract.EXTRA_INITIAL_URI,DocumentsContract.buildDocumentUri("com.android.externalstorage.documents","primary:Download/S24Lab"))
           .setType("*/*").addCategory(Intent.CATEGORY_OPENABLE).putExtra(Intent.EXTRA_LOCAL_ONLY,true)
           .putExtra(Intent.EXTRA_ALLOW_MULTIPLE,true).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION|Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION),11);
    }
    @Override protected void onActivityResult(int code,int rc,Intent data){
        super.onActivityResult(code,rc,data);if(code!=11||rc!=RESULT_OK||data==null)return;
        ArrayList<String> ids=new ArrayList<>();
        ClipData items=data.getClipData();
        if(items!=null){
            for(int i=0;i<items.getItemCount();i++)ids.add(lab.register(items.getItemAt(i).getUri()));
        }else if(data.getData()!=null)ids.add(lab.register(data.getData()));
        ids.removeAll(Collections.singleton(null));
        if(ids.isEmpty()){Toast.makeText(this,"端末内の .gguf を選択してください",Toast.LENGTH_LONG).show();return;}
        ids.sort(Comparator.comparing(i->rank(lab.library.get(i))));
        if(lab.engine==0||ids.size()==1)switchTo(ids.get(0));else choose();
    }
    TextView bubble(String text,boolean me){
        TextView t=label(chat,text,16,me?white:ink);t.setBackground(bg(me?teal:white,16));
        t.setPadding(dp(14),dp(10),dp(14),dp(10));t.setTextIsSelectable(true);
        LinearLayout.LayoutParams l=new LinearLayout.LayoutParams(-2,-2);l.gravity=me?Gravity.END:Gravity.START;
        l.setMargins(dp(me?32:0),dp(5),dp(me?0:32),dp(5));t.setLayoutParams(l);return t;
    }
    void bottom(){scroll.post(()->scroll.fullScroll(View.FOCUS_DOWN));}
}



