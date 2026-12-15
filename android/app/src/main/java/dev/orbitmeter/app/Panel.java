package dev.orbitmeter.app;

import android.content.Context;
import android.graphics.*;
import static java.lang.Math.*;
import static dev.orbitmeter.app.Ink.*;

/** 런처가 알려 준 크기에 맞춘 전자잉크 승차권. 도형과 텍스트는 dp 좌표로 그린다. */
final class Panel {
    private final Canvas c;
    private final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG|Paint.SUBPIXEL_TEXT_FLAG);
    private final boolean barcode;
    private Panel(Canvas canvas,boolean barcode) {c=canvas;this.barcode=barcode;}

    static Bitmap bitmap(Context ctx,Usage usage,float w,float h,int budget) {
        float scale=min((float)sqrt(budget/(w*h)),max(2f,ctx.getResources().getDisplayMetrics().density));
        Bitmap out=Bitmap.createBitmap(max(1,round(w*scale)),max(1,round(h*scale)),Bitmap.Config.ARGB_8888);
        Canvas canvas=new Canvas(out);
        canvas.scale(out.getWidth()/w,out.getHeight()/h);
        new Panel(canvas,usage.barcode).widget(usage,w,h);
        return out;
    }

    private void line(float weight) {
        p.reset();p.setAntiAlias(true);p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(weight);p.setColor(BLACK);
    }
    private float type(String s,float x,float mid,float size,Typeface family,float available,boolean right) {
        p.reset();p.setAntiAlias(true);p.setSubpixelText(true);p.setColor(BLACK);
        p.setTypeface(family);p.setFakeBoldText(family==MONO && (s.equals("Codex")||s.equals("Gemini")||s.equals("Claude")));
        p.setTextSize(size);p.setLetterSpacing(-.021f);
        p.setTextAlign(right?Paint.Align.RIGHT:Paint.Align.LEFT);
        p.setFontFeatureSettings("tnum");
        float measured=p.measureText(s);
        if(measured>available) p.setTextSize(size*available/measured);
        c.drawText(s,x,mid-(p.ascent()+p.descent())*.5f,p);
        return p.measureText(s);
    }
    private void arrow(float x,float y,float r) {
        c.save();c.translate(x,y);c.scale(r,r);
        line(.23f);p.setStrokeCap(Paint.Cap.ROUND);p.setStrokeJoin(Paint.Join.ROUND);
        for(int j=0;j<2;j++) {
            c.drawArc(-1,-1,1,1,-164,137,false,p);
            Path tip=new Path();tip.moveTo(.91f,-.98f);
            tip.lineTo(.91f,-.43f);tip.lineTo(.36f,-.43f);
            c.drawPath(tip,p);c.rotate(180);
        }
        c.restore();
    }

    private void ticket(float w,float h,float edge,float top,int count,boolean rows) {
        float weight=min(1.55f,max(1f,w/270)),r=min(19,min(h*.115f,w*.065f));
        float notch=min(7.4f,min(h*.032f,w*.021f)), b=h-weight/2;
        Path outline=new Path();
        outline.addRoundRect(new RectF(weight/2,weight/2,w-weight/2,b),r,r,Path.Direction.CW);
        Path header=new Path();header.moveTo(edge,top);
        Path holes=new Path(),cuts=new Path();
        // 한 항목은 통으로 쓰고, 여러 항목은 각 경계에만 홈과 절취선을 낸다.
        for(int i=1;i<count;i++) {
            float mid=rows?top+(h-top)*i/count:w*i/count;
            if(rows) {
                holes.addCircle(0,mid,notch,Path.Direction.CW);
                holes.addCircle(w,mid,notch,Path.Direction.CW);
                cuts.moveTo(edge,mid);cuts.lineTo(w-edge,mid);
            } else {
                holes.addCircle(mid,b,notch,Path.Direction.CW);
                header.lineTo(mid-notch,top);
                header.arcTo(mid-notch,top-notch,mid+notch,top+notch,180,-180,false);
                cuts.moveTo(mid,top+notch+3);cuts.lineTo(mid,b-notch-2);
            }
        }
        header.lineTo(w-edge,top);
        if(count>1) outline.op(holes,Path.Op.DIFFERENCE);
        p.setShader(GRAIN);c.drawPath(outline,p);line(weight);c.drawPath(outline,p);
        c.drawPath(header,p);
        if(count>1) {
            float span=rows?w-2*edge:b-top-2*notch-5;
            float step=span/max(5,round(span/7.8f));
            p.setPathEffect(new DashPathEffect(new float[]{step*.59f,step*.41f},0));
            c.drawPath(cuts,p);
        }
    }

    private static String name(Usage.Service item) {
        return item.index==2?"Claude":Usage.TITLES[item.index];
    }

    private void service(String name,String label,float x,float y,float width,float height) {
        float size=min(24,min(width*(name.length()>5?.138f:.153f),height*.126f));
        float badgeHeight=min(size*1.02f,height*.128f);
        float badgeWidth=min(width*.38f,badgeHeight*(label.length()>2?2.39f:1.94f));
        float gap=min(9,width*.054f);
        float textWidth=type(name,x,y,size,MONO,label.isEmpty()?width:width-gap-badgeWidth,false);
        if(label.isEmpty())return;
        badge(label,x+textWidth+gap,y,badgeWidth,badgeHeight);
    }

    private void badge(String label,float left,float y,float badgeWidth,float badgeHeight) {
        float corner=badgeHeight*.21f;
        line(min(1.35f,max(1,badgeHeight*.073f)));
        c.drawRoundRect(left,y-badgeHeight/2,left+badgeWidth,y+badgeHeight/2,corner,corner,p);
        p.setFakeBoldText(false);p.setTypeface(BOLD);p.setLetterSpacing(-.035f);p.setStyle(Paint.Style.FILL);
        float fs=badgeHeight*.68f;
        p.setTextSize(fs);p.setTextAlign(Paint.Align.CENTER);
        if(p.measureText(label)>badgeWidth*.84f) p.setTextSize(fs*badgeWidth*.84f/p.measureText(label));
        c.drawText(label,left+badgeWidth*.5f,y-(p.ascent()+p.descent())*.5f,p);
    }

    private void caption(Usage.Service item,Usage.Window main,float x,float mid,float width,float fs,long now) {
        if(main==null) {type(item.empty(),x,mid,fs,BOLD,width,false);return;}
        String reset=main.countdown(now);
        if(item.windows.size()>1) {
            Usage.Window second=item.windows.get(1);
            String extra=second.label+" "+second.percent();
            // 좁은 위젯에서는 보조 한도를 줄바꿈해 남은 시간이 너무 작아지지 않게 한다.
            if(width<137) {
                type(reset,x,mid-fs*.65f,fs,BOLD,width,false);
                type(extra,x,mid+fs*.52f,fs*.93f,BOLD,width,false);
                return;
            }
            float gap=min(9,width*.046f);
            float badge=type(extra,x+width,mid,min(fs,width*.073f),BOLD,width*.38f,true);
            width-=badge+gap;
        }
        type(reset,x,mid,fs,BOLD,width,false);
    }

    // 폭이 좁으면 서비스 이름과 초기화 시간을 읽기 쉽도록 세 줄로 전환한다.
    private void row(Usage.Service item,float x,float mid,float width,float height,long now) {
        Usage.Window main=item.windows.isEmpty()?null:item.windows.get(0);
        float size=min(19,min(width*.072f,height*.36f)), offset=min(size*.63f,height*.204f);
        type(name(item),x,main==null?mid:mid-offset,size,MONO,width*.27f,false);
        if(main!=null) badge(main.label,x,mid+offset,size*2.31f,size*.94f);

        float left=x+width*.294f, block=width*.25f;
        float figure=min(block*.324f,height*.48f);
        float center=main==null?mid:mid-height*.123f;
        number(c,main==null?"—":main.percent(),left,center-figure*.5f,block,figure);
        if(main!=null) gauge(c,left,mid+height*.21f,block,height*.15f,main.remaining(),barcode);
        caption(item,main,x+width*.573f,mid,width*.427f,min(15,min(width*.055f,height*.33f)),now);
    }

    private void single(Usage.Service item,float x,float top,float width,float height,long now) {
        Usage.Window main=item.windows.isEmpty()?null:item.windows.get(0);
        float mid=top+height*.345f, figure=min(104,min(width*.225f,height*.435f));
        float title=min(30,min(width*.092f,height*.179f));
        number(c,main==null?"—":main.percent(),x,mid-figure*.5f,width*.59f,figure);
        type(name(item),x+width,main==null?mid:mid-title*.61f,title,MONO,width*.375f,true);
        if(main!=null) {
            float label=title*(main.label.length()>2?2.15f:1.77f);
            badge(main.label,x+width-label,mid+title*.62f,label,title*.91f);
            float bars=min(46,height*.15f);
            gauge(c,x,top+height*.708f-bars*.5f,width,bars,main.remaining(),barcode);
        }
        caption(item,main,x,top+height*.887f,width,min(19,height*.11f),now);
    }

    private void widget(Usage u,float w,float h) {
        int count=u.visible.length;
        boolean rows=count==3 && w<288;
        float edge=count==3&&!rows?min(16,w*.028f):min(24,w*.043f);
        float top=min(51,h*.205f);
        float head=min(22,min(top*.475f,w*.063f));
        float iconX=w-min(23,max(15f,top*.52f));
        float right=iconX-min(17,top*.43f);
        ticket(w,h,edge,top,count,rows);
        type("AI 잔여량",edge,top*.52f,head,BOLD,w*.42f,false);
        type(u.status(),right,top*.52f,min(16,head*.69f),MONO,right-edge-w*.415f,true);
        if(!u.loading) arrow(iconX,top*.52f,min(8,top*.183f));

        float height=h-top;
        if(count==1) {
            single(u.visible[0],edge,top,w-2*edge,height,u.now);
            return;
        }
        if(rows) {
            float step=height/count;
            for(int i=0;i<count;i++)
                row(u.visible[i],edge,top+step*(i+.5f),w-2*edge,step,u.now);
            return;
        }
        float width=w/count-2*edge;
        float title=top+height*.151f,mid=top+height*.426f;
        float figure=min(72,min(width*(count==3?.372f:.323f),height*.271f));
        float bars=min(39,min(width*.215f,height*.134f));
        float fs=min(15,min(width*(count==3?.124f:.096f),height*(width<137?.082f:.094f)));
        for(int i=0;i<count;i++) {
            Usage.Service item=u.visible[i];
            Usage.Window main=item.windows.isEmpty()?null:item.windows.get(0);
            float x=edge+i*w/count;
            service(name(item),main==null?"":main.label,x,title,width,height);
            number(c,main==null?"—":main.percent(),x,mid-figure*.5f,width,figure);
            if(main!=null) gauge(c,x,top+height*.708f-bars*.5f,width,bars,main.remaining(),barcode);
            caption(item,main,x,top+height*.887f,width,fs,u.now);
        }
    }
}
