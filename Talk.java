package jp.local.probe;

import android.app.*;
import android.content.*;
import android.database.Cursor;
import android.graphics.*;
import android.graphics.drawable.*;
import android.os.*;
import android.text.*;
import android.view.*;
import android.widget.*;
import java.util.*;
import java.text.SimpleDateFormat;

public class Talk extends Activity {
    final int ink=0xff112b39,teal=0xff006e62,muted=0xff496277,white=0xffffffff,light=0xffdef2ec;
    MessengerApp a;
    LinearLayout root;
    TextView who,detail,autoInfo;
    Button link,send;
    EditText draft;
    ListView feed;
    boolean room,visible,ai,prepareStart;
    Lab lab;
    LineImport importer;
    protected void onActivityResult(int request,int result,Intent data){
        super.onActivityResult(request,result,data);
        if(request==LineImport.PICK&&result==RESULT_OK&&data!=null)importer.read(data.getData());
    }
    final int purple=0xff6241aa,pale=0xffefeaff;
    final Map<String,String> drafts=new HashMap<>();
    String draftKey;
    void stash(){
        if(draftKey!=null&&draft!=null)drafts.put(draftKey,draft.getText().toString());
        draftKey=null;
    }
    boolean running(){return lab.busy(a.id);}
    void showAI(String key){
        Runnable go=()->{a.select(key);if(key.equals(a.id))conversation(true);else list();};
        if(a.wire!=null&&!key.equals(a.id))new AlertDialog.Builder(this).setMessage("現在の接続を終了して別のトークのAIを開きますか？")
            .setPositiveButton("開く",(d,i)->go.run()).setNegativeButton("戻る",null).show();
        else go.run();
    }
    int revision=-1;
    final Runnable observer=this::refresh;
    int dp(int x){return Math.round(getResources().getDisplayMetrics().density*x);}
    GradientDrawable bg(int color,int radius){GradientDrawable d=new GradientDrawable();d.setColor(color);d.setCornerRadius(dp(radius));return d;}
    LinearLayout col(){LinearLayout c=new LinearLayout(this);c.setOrientation(LinearLayout.VERTICAL);return c;}
    LinearLayout row(LinearLayout parent){LinearLayout r=new LinearLayout(this);r.setGravity(Gravity.CENTER_VERTICAL);parent.addView(r,-1,-2);return r;}
    void weight(View v){v.setLayoutParams(new LinearLayout.LayoutParams(0,-2,1));}
    void pad(View v,int x,int y){v.setPadding(dp(x),dp(y),dp(x),dp(y));}
    TextView label(LinearLayout p,String t,int size,int color){
        TextView v=new TextView(this);v.setTextSize(size);v.setTextColor(color);v.setText(t);pad(v,0,4);p.addView(v);return v;
    }
    void strong(TextView t){t.setTypeface(Typeface.DEFAULT_BOLD);}
    Button button(LinearLayout p,String t,boolean active,View.OnClickListener fn){
        Button b=new Button(this);b.setMinWidth(0);b.setMinimumWidth(0);b.setAllCaps(false);
        b.setText(t);b.setTextColor(active?white:teal);b.setBackground(bg(active?teal:light,14));b.setTextSize(14);
        pad(b,12,0);b.setOnClickListener(fn);LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-2,dp(46));lp.setMargins(dp(3),dp(5),dp(3),dp(5));p.addView(b,lp);return b;
    }
    EditText field(LinearLayout p,String hint,String value,int cap){
        EditText e=new EditText(this);e.setTextSize(16);e.setTextColor(ink);e.setHintTextColor(muted);e.setBackground(bg(0xfff1f5f7,12));
        pad(e,10,12);e.setHint(hint);e.setFilters(new InputFilter[]{new InputFilter.LengthFilter(cap)});e.setText(value);e.setSaveEnabled(false);p.addView(e,-1,-2);return e;
    }
    void note(String s){Toast.makeText(this,s,Toast.LENGTH_LONG).show();}
    public void onCreate(Bundle b){
        super.onCreate(b);lab=(Lab)getApplication();a=MessengerApp.get(this);importer=new LineImport(this);
        root=col();root.setBackgroundColor(0xfff3f7f9);pad(root,13,7);setContentView(root);
        getWindow().setStatusBarColor(0xfff3f7f9);getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR);
        String key=b==null?getIntent().getStringExtra("open"):b.getString("room");
        String target=b==null?getIntent().getStringExtra("mirror"):b.getString("mirror");
        if(target!=null){list();showAI(target);}
        else if(key!=null&&!key.isEmpty()){list();open(key);}else list();
    }
    protected void onNewIntent(Intent i){
        super.onNewIntent(i);
        if(i.hasExtra("mirror"))showAI(i.getStringExtra("mirror"));
        else if(i.hasExtra("open"))open(i.getStringExtra("open"));
    }
    protected void onSaveInstanceState(Bundle b){super.onSaveInstanceState(b);if(room)b.putString(ai?"mirror":"room",a.id);}
    public void onBackPressed(){if(room)list();else super.onBackPressed();}
    public void onStart(){super.onStart();a.mirror.timer.tick();visible=true;a.update=observer;refresh();if(!ai)a.delivery.all(()->{});}
    public void onStop(){visible=false;if(a.update==observer){a.update=null;a.visible=a.aiVisible="";}super.onStop();}
    void list(){
        stash();room=false;ai=false;a.visible=a.aiVisible="";root.removeAllViews();
        LinearLayout head=row(root);
        TextView h=label(head,"トーク",24,ink);strong(h);weight(h);
        button(head,"AI に戻る",false,v->finish());
        ScrollView s=new ScrollView(this);root.addView(s,new LinearLayout.LayoutParams(-1,0,1));LinearLayout items=col();s.addView(items);
        LinearLayout card=col();items.addView(card,-1,-2);pad(card,16,14);card.setBackground(bg(ink,18));
        strong(label(card,"1 対 1  /  P2P・暗号化中継",14,0xff8ae5d2));
        label(card,"同じWi-Fiでは直接接続、別のWi-Fiや携帯回線では暗号化中継を使えます。",14,white);
        LinearLayout opts=row(card);
        Button create=button(opts,"新規トーク",true,v->setup(true));weight(create);
        Button join=button(opts,"招待から参加",false,v->setup(false));weight(join);
        LinearLayout lineCard=col();items.addView(lineCard,-1,-2);pad(lineCard,13,9);lineCard.setBackground(bg(pale,16));
        LinearLayout importRow=row(lineCard);
        Button load=button(importRow,"LINEのトーク履歴を読み込む",true,v->importer.choose());weight(load);load.setBackground(bg(purple,14));
        label(lineCard,".txt から端末内AIを作成  ·  本人への送信なし",13,purple);
        label(items,"",5,ink);strong(label(items,"最近のトーク",15,muted));
        try(Cursor q=a.db.rawQuery("SELECT id,name,owner,unread,(SELECT body FROM msgs WHERE room=rooms.id ORDER BY stamp DESC,rowid DESC LIMIT 1) FROM rooms ORDER BY stamp DESC",null)){
            if(q.getCount()==0)label(items,"まだトークがありません。招待コードは相手1人だけに渡してください。",15,muted);
            while(q.moveToNext()){
                String key=q.getString(0);boolean local=key.startsWith("line-");boolean active=key.equals(a.id)&&a.wire!=null;
                LinearLayout line=row(items);line.setBackground(bg(white,15));pad(line,12,9);
                TextView av=label(line,q.getString(1).substring(0,q.getString(1).offsetByCodePoints(0,1)),18,teal);av.setGravity(Gravity.CENTER);av.setBackground(bg(light,24));av.setLayoutParams(new LinearLayout.LayoutParams(dp(44),dp(44)));
                LinearLayout body=col();line.addView(body);weight(body);pad(body,12,0);
                TextView title=label(body,q.getString(1),17,ink);title.setSingleLine();strong(title);
                TextView sub=label(body,local?"LINE履歴  ·  端末内AI":q.isNull(4)?(q.getInt(2)==1?"招待側":"参加側"):q.getString(4),13,muted);sub.setSingleLine();sub.setEllipsize(TextUtils.TruncateAt.END);
                if(q.getInt(3)>0)strong(label(line,""+q.getInt(3)+" 件",14,teal));
                else if(!local)label(line,active?(a.live()?"接続中":"待機中"):"開く",13,teal);
                button(line,"AI",false,v->showAI(key)).setBackground(bg(pale,14));line.setOnClickListener(v->{if(local)showAI(key);else open(key);});label(items,"",2,ink);
            }
        }
        label(items,"暗号化中継は相手が不在でも7日間保管。P2Pは次回の直接接続時に送信します。",13,muted);
    }
    void setup(boolean host){
        LinearLayout form=col();pad(form,21,12);label(form,"自分の表示名",14,muted);
        EditText nick=field(form,"表示名",a.name(),24);nick.setSingleLine();
        label(form,host?"Termux サーバーの URL":"相手から受け取った招待コード",14,muted);
        EditText spec=field(form,host?"http://192.168.1.10:8787":"URL#コード",host?a.pref.getString("base",""):"",512);
        spec.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_URI);spec.setMaxLines(3);spec.setImeOptions(android.view.inputmethod.EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING);
        label(form,host?"同じWi-FiはURL、別回線は --auto で表示される LAB42- から始まる文字列。自動検索にntfy.shを使います。":"信頼できる相手の招待だけを使用してください。LAB42はntfy.shで中継先を検索します。直接接続では相手とIPアドレスを交換します。",13,muted);
        AlertDialog dialog=new AlertDialog.Builder(this).setTitle(host?"トークを作成":"トークに参加").setView(form)
            .setNegativeButton("戻る",null).setPositiveButton(host?"作成":"参加",null).create();
        dialog.show();dialog.getButton(-1).setOnClickListener(v->{
            String name=nick.getText().toString().trim();
            if(name.isEmpty()){nick.setError("表示名を入力");return;}
            try{
                String input=spec.getText().toString().trim();
                String code=host?Wire.invite(input):Wire.verify(input);
                boolean relay=code.startsWith("LAB42-")||code.substring(code.indexOf('#')+1).length()==65;
                String key=a.add(code,host);
                a.pref.edit().putString("nick",name).putString("base",relay?"":code.split("#")[0]).apply();
                dialog.dismiss();open(key);
            }catch(Exception e){spec.setError(host?"URLまたはLAB42から始まるサーバー設定を確認してください":"招待コードを確認してください");}
        });
    }
    void open(String key){
        if(key.startsWith("line-")){showAI(key);return;}
        Runnable go=()->{a.select(key);if(!a.id.equals(key)){list();return;}conversation(false);if(a.wire==null)a.open(true);};
        if(a.wire!=null&&!a.id.equals(key))new AlertDialog.Builder(this).setMessage("現在の相手と切断して切り替えますか？")
            .setPositiveButton("切り替え",(d,i)->go.run()).setNegativeButton("戻る",null).show();
        else go.run();
    }
    void copyInvite(){
        ClipData clip=ClipData.newPlainText("P2P 招待",a.code);
        PersistableBundle extra=new PersistableBundle();extra.putBoolean("android.content.extra.IS_SENSITIVE",true);clip.getDescription().setExtras(extra);
        getSystemService(android.content.ClipboardManager.class).setPrimaryClip(clip);note("招待コードをコピーしました。相手1人だけに渡してください。");
    }
    void migrate(){
        LinearLayout form=col();pad(form,20,10);
        label(form,"両方の端末で同じサーバー設定を1回入力します。履歴は残ります。以降はntfy.shで暗号化された中継先を検索します。",14,muted);
        EditText config=field(form,"LAB42-…","",80);
        config.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD);
        config.setImeOptions(android.view.inputmethod.EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING);
        AlertDialog dlg=new AlertDialog.Builder(this).setTitle("中継先の自動検索").setView(form)
            .setNegativeButton("戻る",null).setPositiveButton("保存して接続",null).create();
        dlg.show();dlg.getButton(-1).setOnClickListener(v->{
            try{a.upgradeRelay(config.getText().toString().trim());dlg.dismiss();}
            catch(Exception ex){config.setError("TermuxのLAB42設定を確認してください");}
        });
    }
    void menu(){
        ArrayList<String> choices=new ArrayList<>();
        if(a.owner)choices.add("招待コードを表示");
        if(a.isRelay())choices.add("中継先の自動検索");
        choices.add("この端末からトークを削除");
        String[] options=choices.toArray(new String[0]);
        new AlertDialog.Builder(this).setTitle(a.peer).setItems(options,(d,i)->{
            if(options[i].equals("中継先の自動検索")){migrate();return;}
            if(a.owner&&i==0){new AlertDialog.Builder(this).setTitle("招待コード").setMessage(a.code)
                .setPositiveButton("コピー",(b,k)->copyInvite()).setNegativeButton("閉じる",null).show();return;}
            new AlertDialog.Builder(this).setTitle("このトークを削除しますか？").setMessage(a.imported()?"取り込んだ履歴・学習内容・AIの会話と予約を削除します。元のファイルは残ります。":"この端末の履歴・送信待ち・招待が消えます。中継に預けたメッセージは削除後も届く場合があります。")
                .setPositiveButton("削除",(b,k)->{if(running()){note("返信処理の終了後に削除できます");return;}
                    stash();drafts.remove(a.id+"true");drafts.remove(a.id+"false");a.remove();list();}).setNegativeButton("戻る",null).show();
        }).show();
    }
    void conversation(boolean simulate){
        stash();ai=simulate;prepareStart=ai;draftKey=a.id+ai;a.visible=a.aiVisible="";
        room=true;root.removeAllViews();revision=-1;
        LinearLayout top=row(root);button(top,"戻る",false,v->list());
        who=label(top,a.peer,18,ink);strong(who);pad(who,7,0);weight(who);who.setSingleLine();
        button(top,ai?"AI履歴を消去":"設定",false,v->{
            if(!ai){menu();return;}
            new AlertDialog.Builder(this).setMessage("この相手とのAI履歴だけを削除しますか？ 本人のトークと学習内容は残ります。")
              .setPositiveButton("削除",(d,i)->{if(running()){note("返信処理の終了後に削除できます");return;}a.mirror.erase();draft.setText("");revision=-1;refresh();}).setNegativeButton("戻る",null).show();
        });
        LinearLayout tabs=row(root);
        Button real=button(tabs,a.imported()?"LINE履歴":"本人",!ai,v->{if(ai)conversation(false);});weight(real);
        Button bot=button(tabs,"AI  ·  端末内",ai,v->{if(!ai)conversation(true);});weight(bot);
        bot.setBackground(bg(ai?purple:pale,14));bot.setTextColor(ai?white:purple);
        LinearLayout bar=row(root);bar.setBackground(bg(ink,16));pad(bar,9,4);
        detail=label(bar,"",13,0xff93e8d7);weight(detail);
        if(ai){
            bar.setBackground(bg(0xff31234e,16));detail.setTextColor(white);
            link=button(bar,"学習内容",false,v->{
                Persona p=a.mirror.profile;
                if(p!=null)new AlertDialog.Builder(this).setTitle("話し方と会話のリズム")
                    .setMessage((a.imported()?"LINE履歴から集計。既読と分内の秒数は推定です。\n\n":"")+a.mirror.timer.flow(a.id).report()+"\n\n"+a.mirror.timer.rhythm(a.id).report()+"\n\n"+p.report())
                    .setNeutralButton(a.mirror.automatic(a.id)?"AI発信をオフ":"AI発信をオン",(d,i)->a.mirror.toggle())
                    .setPositiveButton("閉じる",null).show();
            });
            link.setBackground(bg(pale,12));link.setTextColor(purple);
            autoInfo=label(root,"",13,purple);
        }else{
        if(a.imported()){
            link=button(bar,"AIへ",true,v->conversation(true));
        }else{
        link=button(bar,"",false,v->{if(a.wire!=null)a.pause();else a.open(true);});
        if(a.owner){
            LinearLayout r=row(root);TextView tip=label(r,"招待は1人だけに共有",12,muted);weight(tip);
            button(r,"招待をコピー",false,v->copyInvite());
        }
        }
        }
        feed=new ListView(this);feed.setDivider(null);feed.setSelector(android.R.color.transparent);feed.setStackFromBottom(true);
        if(!ai)feed.setOnScrollListener(new AbsListView.OnScrollListener(){
            public void onScroll(AbsListView v,int first,int count,int total){queueCheck();}
            public void onScrollStateChanged(AbsListView v,int state){queueCheck();}
        });
        feed.setTranscriptMode(ListView.TRANSCRIPT_MODE_NORMAL);
        root.addView(feed,new LinearLayout.LayoutParams(-1,0,1));
        if(!ai&&a.imported()){
            draft=null;draftKey=null;send=null;
            label(root,"読み取り専用  ·  LINEへの送信はできません",13,purple);
            refresh();return;
        }
        LinearLayout compose=row(root);draft=field(compose,ai?"AIへのメッセージ":"本人へのメッセージ",drafts.getOrDefault(draftKey,""),ai?400:2000);draft.setMaxLines(4);draft.setBackground(bg(white,16));weight(draft);
        if(ai){
            send=button(compose,"AIに送信",true,v->{
                String q=draft.getText().toString().trim();
                if(!q.isEmpty()&&(lab.state==Lab.IDLE||lab.job!=null)&&lab.engine!=0&&a.mirror.profile!=null&&a.mirror.profile.n>0){
                    draft.setText("");a.mirror.send(q);
                }
            });
            send.setBackground(bg(purple,14));refresh();return;
        }
        send=button(compose,"本人に送信",true,v->{
            String m=draft.getText().toString().trim();
            if(!m.isEmpty()){if(a.send(m))draft.setText("");else note("送信できません。接続を確認してください");}
        });
        refresh();
    }
    void refresh(){
        if(!room){if(visible)list();return;}
        if(ai){if(visible){a.aiVisible=a.id;a.nm.cancel(a.id,45);}refreshAI();return;}
        if(visible){
            a.visible=a.id;
            a.db.execSQL("UPDATE rooms SET unread=0 WHERE id=?",new Object[]{a.id});a.nm.cancel(52);a.nm.cancel(a.id,52);
        }
        if(a.imported()){
            who.setText(a.peer);detail.setText("LINEのトーク履歴  ·  端末内");
        }else{
        who.setText(a.peer);detail.setText(a.status);link.setText(a.wire==null?"再接続":"切断");
        send.setEnabled(!a.id.isEmpty());
        }
        if(revision==a.rev)return;
        revision=a.rev;
        ArrayList<String[]> data=new ArrayList<>();
        try(Cursor c=a.db.rawQuery("SELECT mine,body,stamp,delivered,mid FROM msgs WHERE room=? ORDER BY stamp,rowid",new String[]{a.id})){
            SimpleDateFormat df=new SimpleDateFormat("M/d HH:mm",Locale.JAPAN);
            while(c.moveToNext())data.add(new String[]{c.getString(0),c.getString(1),df.format(new Date(c.getLong(2))),c.getString(3),c.getString(4)});
        }
        display(data);
    }
    void refreshAI(){
        Persona p=a.mirror.profile;
        autoInfo.setText((a.imported()?"LINE履歴  ·  端末内のみ  ·  AI発信 ":"本人には送信されません  ·  AI発信 ")+(a.mirror.automatic(a.id)?"ON":"OFF"));
        if(visible&&prepareStart&&p!=null&&p.n>0&&lab.engine!=0&&lab.state==Lab.IDLE){
            prepareStart=false;
            String key=a.id;
            root.post(()->{if(visible&&room&&ai&&key.equals(a.id)&&lab.state==Lab.IDLE)a.mirror.prepare(key,p);});
        }
        who.setText(a.peer+" · AI");
        String info=p==null?"学習中…":p.n==0?"本人からのメッセージを受信すると使えます":p.n+" 件を学習"+(p.n<5?"  ·  サンプル少なめ":"");
        detail.setText(info+"\n"+(lab.engine==0?"ホームでモデルを選択":lab.title));
        boolean enabled=(lab.state==Lab.IDLE||lab.job!=null)&&lab.engine!=0&&p!=null&&p.n>0;
        send.setEnabled(enabled);send.setAlpha(enabled?1f:.4f);
        if(revision==a.mirror.timer.version)return;
        revision=a.mirror.timer.version;
        ArrayList<String[]> turns=new ArrayList<>();
        String sql="SELECT 1 AS mine,q AS body,sent AS stamp,seen,seq FROM ai_turns WHERE room=? AND kind=0 UNION ALL "+
            "SELECT 0,reply,due,ok,seq FROM ai_turns WHERE room=? AND ok IN (0,1) ORDER BY stamp,seq,mine DESC";
        SimpleDateFormat fmt=new SimpleDateFormat("HH:mm",Locale.JAPAN);
        try(Cursor c=a.db.rawQuery(sql,new String[]{a.id,a.id})){
            while(c.moveToNext()){
                boolean mine=c.getInt(0)==1;
                String time=c.getLong(2)==0?"":"  "+fmt.format(new Date(c.getLong(2)));
                String label=mine?"自分"+time+(c.getInt(3)==1?"  ·  既読":""):(c.getInt(3)==1?"AI":"生成状況")+time;
                turns.add(new String[]{c.getString(0),c.getString(1),label});
            }
        }
        display(turns);
    }
    void display(ArrayList<String[]> data){
        final boolean simulated=ai;
        int first=feed.getFirstVisiblePosition();
        boolean keep=feed.getChildCount()>0&&(feed.getLastVisiblePosition()<feed.getCount()-1||
            feed.getChildAt(feed.getChildCount()-1).getBottom()>feed.getHeight()+dp(6));
        int offset=keep?feed.getChildAt(0).getTop():0;
        feed.setAdapter(new BaseAdapter(){
            public int getCount(){return data.size();}
            public Object getItem(int p){return data.get(p);}
            public long getItemId(int p){return p;}
            public View getView(int p,View recycled,ViewGroup parent){
                String[] m=data.get(p);boolean me=m[0].equals("1");
                LinearLayout block=col();block.setGravity(me?Gravity.END:Gravity.START);
                block.setPadding(dp(me?46:3),dp(6),dp(me?3:46),0);
                TextView text=label(block,m[1],16,me?white:ink);
                text.setLayoutParams(new LinearLayout.LayoutParams(-2,-2));text.setBackground(bg(simulated?(me?purple:pale):(me?teal:white),17));text.setTextIsSelectable(true);pad(text,14,10);
                TextView caption=label(block,m[2]+(!simulated&&!a.imported()&&me?(m[3].equals("5")?"  ·  既読":m[3].equals("1")?"  ·  配信済み":m[3].equals("2")?"  ·  送信待ち":m[3].equals("3")?"  ·  サーバー保管中":m[3].equals("4")?"  ·  配信確認期限切れ":"  ·  配信未確認"):""),11,muted);if(!simulated&&me&&"5".equals(m[3]))caption.setTextColor(teal);caption.setGravity(me?Gravity.END:Gravity.START);return block;
            }
        });
        if(keep)feed.setSelectionFromTop(first,offset);else feed.setSelection(data.size()-1);
        if(!ai)queueCheck();
    }
    boolean resumed;
    final Runnable checkRead=this::checkVisible;
    void queueCheck(){
        root.removeCallbacks(checkRead);
        if(resumed&&room&&!ai&&!a.imported())root.postDelayed(checkRead,250);
    }
    protected void onResume(){super.onResume();resumed=true;queueCheck();}
    protected void onPause(){resumed=false;root.removeCallbacks(checkRead);super.onPause();}
    public void onWindowFocusChanged(boolean focus){
        super.onWindowFocusChanged(focus);if(root!=null&&focus)queueCheck();
    }
    void checkVisible(){
        if(!resumed||!visible||!room||ai||a.imported()||!hasWindowFocus()||!a.id.equals(a.visible)||
           !feed.isShown()||!getSystemService(PowerManager.class).isInteractive()||
           getSystemService(KeyguardManager.class).isKeyguardLocked())return;
        List<String> ids=new ArrayList<>();
        Rect bounds=new Rect();
        for(int i=0;i<feed.getChildCount();i++){
            View row=feed.getChildAt(i);
            int pos=feed.getFirstVisiblePosition()+i;
            if(pos>=feed.getCount())break;
            String[] m=(String[])feed.getItemAtPosition(pos);
            if(!"0".equals(m[0])||!"6".equals(m[3]))continue;
            View body=((ViewGroup)row).getChildAt(0);
            if(body.getGlobalVisibleRect(bounds)&&bounds.height()>=Math.min(body.getHeight(),feed.getHeight())/2){
                ids.add(m[4]);m[3]="7";
            }
        }
        a.viewed(a.id,ids);
    }
}


