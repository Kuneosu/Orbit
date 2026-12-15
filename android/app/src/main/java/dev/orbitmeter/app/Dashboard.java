package dev.orbitmeter.app;

import android.animation.ValueAnimator;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.*;
import android.graphics.drawable.*;
import android.text.InputType;
import android.view.*;
import android.view.animation.PathInterpolator;
import android.widget.*;
import static android.view.ViewGroup.LayoutParams.*;
import static dev.orbitmeter.app.Ink.*;
import static java.lang.Math.*;

/** 앱과 메모리 렌더링 검사가 함께 쓰는 전자잉크 상세 화면이다. */
final class Dashboard extends FrameLayout {
    private static final int DESK=0xffe3e3e3;
    private static final PathInterpolator EASING=new PathInterpolator(.2f,.65f,.31f,1);
    private final MainActivity activity;
    private final float scale;
    private final int inset;
    private final LinearLayout column;
    private final boolean compact;
    private final ScrollView scroll;

    Dashboard(Context context,MainActivity activity,int widthDp) {
        super(context);
        this.activity=activity;
        scale=getResources().getDisplayMetrics().density;
        int width=min(556,widthDp);
        compact=width<350 || getResources().getConfiguration().fontScale>1.18f;
        inset=dp(compact?15:19);
        setBackgroundColor(DESK);
        scroll=new ScrollView(context);
        scroll.setClipToPadding(false);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        column=line(false);
        int edge=dp(compact?13:18);
        column.setPadding(edge,dp(12),edge,dp(30));
        scroll.addView(column,new ScrollView.LayoutParams(MATCH_PARENT,WRAP_CONTENT));
        addView(scroll,new FrameLayout.LayoutParams(dp(width),MATCH_PARENT,Gravity.CENTER_HORIZONTAL));
    }

    private int dp(float v) {return Math.round(scale*v);}
    private LinearLayout line(boolean horizontal) {
        LinearLayout l=new LinearLayout(getContext());
        l.setOrientation(horizontal?LinearLayout.HORIZONTAL:LinearLayout.VERTICAL);
        l.setGravity(horizontal?Gravity.CENTER_VERTICAL:Gravity.START);
        l.setBaselineAligned(false);
        return l;
    }
    private void gap(LinearLayout g,int h) {g.addView(new Space(getContext()),1,dp(h));}
    private void flex(LinearLayout parent,View child) {parent.addView(child,new LinearLayout.LayoutParams(0,WRAP_CONTENT,1));}
    private TextView text(String val,float size,int color,Typeface type) {
        TextView t=new TextView(getContext());
        t.setText(val);t.setTextColor(color);t.setTextSize(size);
        t.setTypeface(type);t.setIncludeFontPadding(false);t.setLetterSpacing(-.024f);
        t.setFontFeatureSettings("tnum");
        return t;
    }
    private void button(View v,String label,Runnable click) {
        v.setFocusable(true);v.setClickable(true);
        v.setContentDescription(label);
        v.setOnClickListener(x->click.run());
        v.setAccessibilityDelegate(new AccessibilityDelegate(){
            @Override public void onInitializeAccessibilityNodeInfo(View view,android.view.accessibility.AccessibilityNodeInfo node) {
                super.onInitializeAccessibilityNodeInfo(view,node);
                node.setClassName(Button.class.getName());
            }
        });
    }

    private GradientDrawable outline(float radius,boolean solid) {
        GradientDrawable box=new GradientDrawable();
        box.setColor(solid?BLACK:Color.TRANSPARENT);
        box.setStroke(dp(1.3f),BLACK);
        box.setCornerRadius(dp(radius));
        return box;
    }
    private RippleDrawable ripple(boolean solid) {
        return new RippleDrawable(ColorStateList.valueOf(solid?0x46ffffff:0x26000000),
                outline(10,solid),null);
    }
    private TextView action(String name,boolean primary,Runnable click) {
        TextView v=text(name,14,primary?PAPER:BLACK,BOLD);
        v.setGravity(Gravity.CENTER);v.setMinHeight(dp(48));
        v.setPadding(dp(18),dp(9),dp(18),dp(9));
        v.setBackground(ripple(primary));
        button(v,name,click);
        return v;
    }

    private void refresh() {
        if(activity==null||SignIn.active!=null||SyncJob.busy)return;
        if(SyncJob.hasAccount(activity)) SyncJob.fetch(activity);
        else if(new Usage(activity).services[Usage.CLAUDE].manual &&
                (Usage.selection(Usage.prefs(activity))&(1<<Usage.CLAUDE))!=0) activity.claude.show();
        else Toast.makeText(activity,"아래에서 계정을 연결하세요.",Toast.LENGTH_SHORT).show();
    }

    private View icon(boolean refresh,Runnable click,String label) {
        View v=new View(getContext()) {
            final Paint pen=new Paint(Paint.ANTI_ALIAS_FLAG);
            @Override protected void onDraw(Canvas c) {
                c.save();
                c.translate(getWidth()/2f,getHeight()/2f);
                c.scale(scale,scale);
                pen.setColor(BLACK);
                if(refresh) {
                    pen.setStyle(Paint.Style.STROKE);
                    pen.setStrokeCap(Paint.Cap.ROUND);pen.setStrokeWidth(2.3f);
                    c.drawArc(-10,-10,10,10,18,309,false,pen);
                    c.drawLine(8.5f,-11,8.5f,-5.5f,pen);
                    c.drawLine(8.5f,-5.5f,3,-5.5f,pen);
                } else {
                    for(int j=-1;j<=1;j++) c.drawCircle(7*j,0,2f,pen);
                }
                c.restore();
            }
        };
        v.setBackground(new RippleDrawable(ColorStateList.valueOf(0x28000000),null,outline(10,true)));
        button(v,label,click);
        return v;
    }
    private void header(Usage state) {
        LinearLayout brand=line(true);
        ImageView mark=new ImageView(getContext());mark.setImageResource(R.drawable.mark);
        LinearLayout.LayoutParams ml=new LinearLayout.LayoutParams(dp(48),dp(48));ml.leftMargin=dp(-9);
        brand.addView(mark,ml);
        flex(brand,text("Orbit",19,BLACK,MONO));
        if(SignIn.active==null) {
            TextView choose=text("표시 설정",14,BLACK,BOLD);
            choose.setMinHeight(dp(48));choose.setGravity(Gravity.CENTER);
            choose.setPadding(dp(12),0,dp(12),0);
            choose.setBackground(new RippleDrawable(ColorStateList.valueOf(0x28000000),null,outline(10,true)));
            button(choose,"표시 설정",()->activity.choose());
            brand.addView(choose);
        }
        View control;
        if(state.loading) {
            ProgressBar busy=new ProgressBar(getContext());
            busy.setPadding(dp(12),dp(12),dp(12),dp(12));
            busy.setIndeterminateTintList(ColorStateList.valueOf(BLACK));
            control=busy;
        } else control=icon(true,this::refresh,"잔여량 새로고침");
        LinearLayout.LayoutParams size=new LinearLayout.LayoutParams(dp(48),dp(48));
        size.rightMargin=dp(-9);
        brand.addView(control,size);
        column.addView(brand,MATCH_PARENT,WRAP_CONTENT);
        gap(column,9);
        LinearLayout head=line(!compact);
        TextView title=text("AI 잔여량",31,BLACK,BOLD);
        title.setLetterSpacing(-.048f);
        title.setAccessibilityHeading(true);
        if(compact) head.addView(title);else flex(head,title);
        TextView when=text(state.status(),13,state.fresh()?SECOND:BLACK,MONO);
        when.setPadding(0,dp(7),0,0);
        head.addView(when);
        head.setOnClickListener(v->refresh());
        column.addView(head,MATCH_PARENT,WRAP_CONTENT);
        gap(column,19);
    }

    private LinearLayout ticket() {
        LinearLayout g=new LinearLayout(getContext()) {
            final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
            final RectF bounds=new RectF();
            @Override protected void onDraw(Canvas c) {
                bounds.set(0,0,getWidth(),getHeight());
                Ink.paper(c,paint,bounds,dp(19),scale*1.5f);
            }
        };
        g.setWillNotDraw(false);
        g.setOrientation(LinearLayout.VERTICAL);
        g.setBaselineAligned(false);
        column.addView(g,MATCH_PARENT,WRAP_CONTENT);
        gap(column,16);
        return g;
    }
    // 절취선 양 끝을 반원으로 비워 종이 승차권의 홈처럼 보이게 한다.
    private void perforation(LinearLayout group) {
        View cut=new View(getContext()) {
            final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
            @Override protected void onDraw(Canvas c) {
                float r=scale*5.8f,y=getHeight()*.5f;
                p.setStyle(Paint.Style.STROKE);p.setColor(BLACK);p.setStrokeWidth(scale*1.1f);
                int count=max(2,round((getWidth()-inset*2)/(scale*8)));
                float step=(getWidth()-inset*2f)/(count-.5f);
                for(int i=0;i<count;i++) {
                    float x=inset+i*step;
                    c.drawLine(x,y,x+step*.5f,y,p);
                }
                for(int x:new int[]{0,getWidth()}) {
                    p.setColor(DESK);p.setStyle(Paint.Style.FILL);
                    c.drawCircle(x,y,r,p);
                    p.setStyle(Paint.Style.STROKE);p.setColor(BLACK);p.setStrokeWidth(scale*1.5f);
                    c.drawCircle(x,y,r,p);
                }
            }
        };
        group.addView(cut,MATCH_PARENT,dp(16));
    }

    // 숫자는 고정하고 바코드는 왼쪽부터 드러내며 일반 막대는 채움 부분만 늘린다.
    final class Gauge extends View {
        final double remaining;
        final boolean barcode;
        float progress=1;
        ValueAnimator animator;
        Gauge(Usage.Window item,boolean barcode,boolean animate,int order) {
            super(Dashboard.this.getContext());
            remaining=item.remaining();
            this.barcode=barcode;
            if(animate&&ValueAnimator.areAnimatorsEnabled()) {
                progress=0;
                animator=ValueAnimator.ofFloat(0,1);
                animator.setDuration(510);animator.setStartDelay(60L*order);
                animator.setInterpolator(EASING);
                animator.addUpdateListener(v->{progress=(float)v.getAnimatedValue();invalidate();});
                animator.start();
            }
        }
        @Override protected void onDraw(Canvas c) {
            c.save();
            if(barcode) c.clipRect(0,0,getWidth()*progress,getHeight());
            Ink.gauge(c,0,0,getWidth(),getHeight(),barcode?remaining:remaining*progress,barcode);
            c.restore();
        }
        @Override protected void onDetachedFromWindow() {
            if(animator!=null) animator.cancel();
            super.onDetachedFromWindow();
        }
    }

    private void period(LinearLayout g,Usage.Window item,Usage u,boolean animate,int order) {
        LinearLayout row=line(false);
        row.setPadding(inset,dp(10),inset,dp(18));
        LinearLayout head=line(true);
        String value=item.percent();
        View number=new View(getContext()){
            @Override protected void onDraw(Canvas c) {
                Ink.number(c,value,0,0,getWidth(),getHeight());
            }
        };
        // 숫자와 남은 시간이 한 줄에 들어갈 공간을 확보한다.
        LinearLayout.LayoutParams size=new LinearLayout.LayoutParams(dp(compact?117:137),dp(compact?38:45));
        size.rightMargin=dp(10);
        head.addView(number,size);
        TextView label=text(item.label,14,BLACK,BOLD);
        label.setBackground(outline(5,false));
        label.setPadding(dp(8),dp(2),dp(8),dp(2));
        String relative=item.countdown(u.now);
        LinearLayout info=line(false);
        info.setGravity(Gravity.END);
        if(compact) {head.addView(new Space(getContext()),new LinearLayout.LayoutParams(0,1,1));head.addView(label);}
        else info.addView(label,WRAP_CONTENT,WRAP_CONTENT);
        if(!compact) gap(info,5);
        info.addView(text(relative,15,BLACK,BOLD),WRAP_CONTENT,WRAP_CONTENT);
        if(!compact) flex(head,info);
        row.addView(head,MATCH_PARENT,WRAP_CONTENT);
        gap(row,12);
        row.addView(new Gauge(item,u.barcode,animate,order),MATCH_PARENT,dp(21));
        if(compact) {
            gap(row,10);
            info.setGravity(Gravity.START);
            row.addView(info,MATCH_PARENT,WRAP_CONTENT);
        }
        row.setContentDescription(item.label+" "+value+" 남음, "+relative);
        row.setOnClickListener(v->refresh());
        g.addView(row,MATCH_PARENT,WRAP_CONTENT);
    }

    private void service(Usage.Service s,Usage u,boolean animate) {
        int i=s.index;
        LinearLayout g=ticket(),heading=line(true),names=line(!compact&&s.connected&&i!=Usage.CLAUDE);
        heading.setPadding(inset,dp(8),dp(9),dp(s.connected?0:9));
        TextView title=text(Usage.TITLES[i],i==Usage.CLAUDE&&compact?19:23,BLACK,MONO);
        title.setAccessibilityHeading(true);
        names.addView(title);
        String by=i==Usage.CLAUDE&&s.connected?(s.manual?"직접 입력":"상태줄 파일"):Usage.PROVIDERS[i];
        TextView provider=text(by,12,SECOND,REGULAR);
        if(names.getOrientation()==LinearLayout.HORIZONTAL) provider.setPadding(dp(10),dp(4),0,0);
        names.addView(provider);
        flex(heading,names);
        g.addView(heading,MATCH_PARENT,WRAP_CONTENT);
        if(!s.connected) {
            TextView login=action(i==Usage.CLAUDE?"등록":"로그인",false,()->SignIn.start(activity,i));
            login.setContentDescription(i==Usage.CLAUDE?"Claude Code 등록":Usage.PROVIDERS[i]+" 로그인");login.setEnabled(!u.loading);
            heading.addView(login);
            return;
        }
        heading.addView(icon(false,()->activity.account(i),Usage.TITLES[i]+" 계정 관리"),dp(48),dp(48));
        perforation(g);
        for(int k=0;k<s.windows.size();k++) {
            if(k!=0) {
                View rule=new View(getContext());
                rule.setBackgroundColor(SECOND);
                LinearLayout.LayoutParams size=new LinearLayout.LayoutParams(MATCH_PARENT,max(1,dp(.65f)));
                size.setMargins(inset,0,inset,dp(5));
                g.addView(rule,size);
            }
            period(g,s.windows.get(k),u,animate,2*i+k);
        }
        if(i==Usage.CLAUDE||s.stale(u.now)||s.windows.isEmpty()) {
            String msg=s.windows.isEmpty()?s.empty():!s.note.isEmpty()?s.note:"최근 기록 · "+Usage.format(s.asOf,"M/d HH:mm");
            if(s.manual) msg=s.windows.isEmpty()?"초기화됨 · 새 사용률을 입력하세요.":msg+" · 직접 수정";
            else if(s.failed) msg+=i==Usage.CLAUDE?" · 최신 한도 파일을 다시 연결하세요.":"  ·  다시 시도해 주세요.";
            TextView note=text(msg,13,s.failed?BLACK:SECOND,REGULAR);
            note.setPadding(inset,dp(s.windows.isEmpty()?7:0),inset,dp(16));
            if(i==Usage.CLAUDE) {
                note.setTextColor(BLACK);note.setMinHeight(dp(48));
                button(note,"Claude Code 기록 관리",()->activity.claude.show());
            }
            g.addView(note);
        }
    }

    void render(Usage u,boolean animate,String hint) {
        column.removeAllViews();
        header(u);
        if(activity!=null&&SignIn.active!=null) {loginBox(SignIn.active);return;}
        if(activity!=null&&!SignIn.message.isEmpty()) {
            column.addView(text(SignIn.message,14,BLACK,REGULAR));gap(column,13);
        }
        for(Usage.Service s:u.visible) service(s,u,animate);
        if(activity==null||OrbitWidget.ids(getContext()).length==0) {
            column.addView(action("홈 화면에 위젯 추가",true,()->activity.pin()),MATCH_PARENT,WRAP_CONTENT);
            gap(column,14);
        }
        String help=!u.canRefresh()?"표시 설정에서 서비스를 선택하고 등록하세요.":
            activity!=null&&OrbitService.restricted(getContext())?
            "데이터 절약 모드에서는 자동 갱신이 제한됩니다.":
            "홈 위젯은 약 15분마다 잔여량을 확인합니다.";
        if(u.visible.length==1&&u.visible[0].manual) help="직접 입력한 값은 기록을 수정할 때 바뀝니다.";
        TextView footer=text(hint.isEmpty()?help:hint,12,SECOND,REGULAR);
        footer.setLineSpacing(dp(3),1);footer.setGravity(Gravity.CENTER);
        column.addView(footer,MATCH_PARENT,WRAP_CONTENT);
    }
    private void loginBox(SignIn sign) {
        scroll.scrollTo(0,0);
        LinearLayout box=ticket();
        box.setPadding(inset,dp(20),inset,dp(20));
        box.addView(text(Usage.TITLES[sign.service]+" 로그인",20,BLACK,BOLD));gap(box,12);
        if(sign.needsCode) {
            box.addView(text("Google 로그인 후 받은 인증 코드를 아래에 붙여 넣으세요.",15,SECOND,REGULAR));
            gap(box,12);
            EditText input=new EditText(getContext());
            input.setHint("인증 코드");input.setSingleLine();input.setSaveEnabled(false);
            input.setTextColor(BLACK);input.setHintTextColor(SECOND);
            input.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS);
            input.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD|InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
            box.addView(input,MATCH_PARENT,WRAP_CONTENT);gap(box,8);
            box.addView(action("연결하기",true,()->sign.submit(input.getText().toString().trim())),MATCH_PARENT,WRAP_CONTENT);
        } else {
            box.addView(text(sign.url==null?"로그인 화면을 준비하고 있습니다.":"브라우저에서 로그인을 마치면 자동으로 연결됩니다.",15,SECOND,REGULAR));
            ProgressBar b=new ProgressBar(getContext(),null,android.R.attr.progressBarStyleHorizontal);
            b.setIndeterminate(true);b.setIndeterminateTintList(ColorStateList.valueOf(BLACK));
            box.addView(b,MATCH_PARENT,dp(12));
        }
        if(sign.url!=null) {gap(box,16);box.addView(action("브라우저 다시 열기",false,sign::open),MATCH_PARENT,WRAP_CONTENT);}
        gap(box,10);box.addView(action("취소",false,()->sign.cancel(false)),MATCH_PARENT,WRAP_CONTENT);
    }
}
