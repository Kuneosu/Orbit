package dev.orbitmeter.app;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.drawable.BitmapDrawable;
import android.view.View;
import android.widget.*;
import static android.view.ViewGroup.LayoutParams.*;

/** 두 게이지를 같은 예시 잔여량으로 비교하고 표시할 서비스를 함께 고른다. */
final class DisplaySettings extends ScrollView {
    private final CheckBox[] services=new CheckBox[Usage.KEYS.length];
    private final RadioButton barcode;

    DisplaySettings(Context context,Usage current) {
        super(context);
        LinearLayout body=new LinearLayout(context);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(dp(20),dp(4),dp(20),dp(4));
        addView(body,MATCH_PARENT,WRAP_CONTENT);

        body.addView(heading("잔여량 게이지"));
        RadioGroup group=new RadioGroup(context);
        group.setOrientation(RadioGroup.VERTICAL);
        RadioButton bar=option("일반 막대",false);
        barcode=option("바코드",true);
        group.addView(bar,MATCH_PARENT,WRAP_CONTENT);
        group.addView(barcode,MATCH_PARENT,WRAP_CONTENT);
        group.check(current.barcode?barcode.getId():bar.getId());
        body.addView(group,MATCH_PARENT,WRAP_CONTENT);

        View rule=new View(context);
        rule.setBackgroundColor(0xffd4d4d4);
        body.addView(rule,MATCH_PARENT,dp(1));
        body.addView(heading("표시 항목"));
        for(int i=0;i<services.length;i++) {
            CheckBox box=services[i]=new CheckBox(context);
            box.setText(i==1?"Gemini · Antigravity":Usage.TITLES[i]);
            style(box);
            box.setChecked((current.mask&(1<<i))!=0);
            body.addView(box,MATCH_PARENT,WRAP_CONTENT);
        }
    }

    private int dp(float v) {return Math.round(v*getResources().getDisplayMetrics().density);}
    private TextView heading(String label) {
        TextView v=new TextView(getContext());
        v.setText(label);v.setTextSize(14);v.setTextColor(Ink.SECOND);v.setTypeface(Ink.BOLD);
        v.setPadding(dp(5),dp(15),0,dp(4));
        v.setAccessibilityHeading(true);
        return v;
    }
    private void style(CompoundButton v) {
        v.setTextColor(Ink.BLACK);v.setTextSize(16);
        v.setMinHeight(dp(49));v.setPaddingRelative(dp(8),dp(4),dp(6),dp(4));
    }
    private RadioButton option(String title,boolean striped) {
        RadioButton v=new RadioButton(getContext());
        v.setId(View.generateViewId());
        v.setText(title);style(v);
        Bitmap sample=Bitmap.createBitmap(dp(82),dp(16),Bitmap.Config.ARGB_8888);
        Ink.gauge(new Canvas(sample),0,0,sample.getWidth(),sample.getHeight(),64,striped);
        v.setCompoundDrawablePadding(dp(8));
        v.setCompoundDrawablesRelativeWithIntrinsicBounds(null,null,new BitmapDrawable(getResources(),sample),null);
        return v;
    }
    int mask() {
        int selection=0;
        for(int i=0;i<services.length;i++) if(services[i].isChecked()) selection|=1<<i;
        return selection;
    }
    boolean barcode() {return barcode.isChecked();}
}
