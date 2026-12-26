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

abstract class LabScreen extends Activity {
    abstract void imported(String key);
    void abandonImport(){}
    final int purple=0xff6241aa,pale=0xffefeaff;
    final int ink=0xff112b39,teal=0xff006e62,muted=0xff496277,white=0xffffffff,light=0xffdef2ec;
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
}
