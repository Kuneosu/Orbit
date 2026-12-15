package dev.orbitmeter.app;

import android.graphics.*;
import java.util.Random;
import static java.lang.Math.*;

/** 전자종이의 질감과 잔여량 인쇄에 쓰는 공통 도형. 호출자가 정한 좌표 단위를 따른다. */
final class Ink {
    private Ink() {}
    static final int BLACK=0xff101010, PAPER=0xfff5f5f5, SECOND=0xff474747;
    static final Typeface MONO=Typeface.create(Typeface.MONOSPACE,Typeface.BOLD);
    static final Typeface BOLD=Typeface.create(Typeface.SANS_SERIF,740,false);
    static final Typeface REGULAR=Typeface.create(Typeface.SANS_SERIF,440,false);

    // 매번 같은 결을 재사용해 새로고침 때 배경이 깜빡이지 않는다.
    static final Shader GRAIN=grain(false);
    private static final Shader FADED=grain(true);
    private static Shader grain(boolean muted) {
        int size=127;
        int[] pixels=new int[size*size];
        Random seed=new Random(muted?97:251);
        for(int i=0;i<pixels.length;i++) {
            int v=muted?163+seed.nextInt(68):241+seed.nextInt(13);
            if(seed.nextInt(muted?9:32)==0) v-=seed.nextInt(muted?72:52);
            pixels[i]=Color.rgb(v,v,v);
        }
        Bitmap tile=Bitmap.createBitmap(pixels,size,size,Bitmap.Config.ARGB_8888);
        BitmapShader s=new BitmapShader(tile,Shader.TileMode.REPEAT,Shader.TileMode.REPEAT);
        Matrix m=new Matrix();
        m.setScale(.56f,.56f);
        s.setLocalMatrix(m);
        return s;
    }

    static void paper(Canvas c,Paint p,RectF bounds,float radius,float strokeWidth) {
        RectF box=new RectF(bounds);
        box.inset(strokeWidth*.5f,strokeWidth*.5f);
        p.reset();p.setAntiAlias(true);p.setShader(GRAIN);
        c.drawRoundRect(box,radius,radius,p);
        p.setShader(null);p.setStyle(Paint.Style.STROKE);
        p.setColor(BLACK);p.setStrokeWidth(strokeWidth);
        if(strokeWidth>0) c.drawRoundRect(box,radius,radius,p);
        p.setStyle(Paint.Style.FILL);
    }

    // 동일한 줄무늬를 잔여 비율에 맞춰 검정과 회색 잉크로 나눈다.
    private static final int[] LINES={3,2,1,2,4,2,2,1,1,2,2,2,4,2,1,2,3,1,2,2,2,3,1,2,4,1,1,2,2,2,3,2,1,2,2,1};
    static void gauge(Canvas c,float left,float top,float width,float height,double remaining,boolean barcode) {
        if(width<=0||height<=0||!Double.isFinite(remaining)) return;
        float split=left+width*(float)(max(0,min(100,remaining))*.01);
        Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
        if(!barcode) {
            // 양쪽 모서리만 둥글게 두고 검정과 회색의 경계는 실제 잔여 비율에 맞춘다.
            float h=height*.62f,y=top+(height-h)*.5f,r=h*.28f;
            p.setColor(0xffcecece);
            c.drawRoundRect(left,y,left+width,y+h,r,r,p);
            if(split>left) {
                c.save();
                c.clipRect(left,top,split,top+height);
                p.setColor(BLACK);
                c.drawRoundRect(left,y,left+width,y+h,r,r,p);
                c.restore();
            }
            return;
        }
        int target=max(24,min(210,round(145*width/max(height*6.9f,width*.72f))));
        int total=0,n=0;
        while(total<target) {total+=LINES[n%LINES.length]+LINES[(n+1)%LINES.length];n+=2;}
        total-=LINES[(n-1)%LINES.length];
        int pos=0;
        for(int i=0;i<n;i+=2) {
            float l=left+width*pos/total;
            pos+=LINES[i%LINES.length];
            float r=left+width*pos/total;
            if(l<split) {
                p.setShader(null);p.setColor(BLACK);
                c.drawRect(l,top,min(r,split),top+height,p);
            }
            if(r>split) {
                p.setShader(FADED);
                c.drawRect(max(l,split),top,r,top+height,p);
            }
            pos+=LINES[(i+1)%LINES.length];
        }
    }

    // 글꼴에 따라 숫자 폭이 달라지지 않게 68×100 격자 위에 각진 숫자를 그린다.
    private static Path glyph(String pathData) {
        Path path=new Path();
        float x=0,y=0;
        for(String piece:pathData.split(" ")) {
            char part=piece.charAt(0);
            if(part=='Z') {path.close();continue;}
            String value=piece.substring(1);
            if(part=='V') y=Integer.parseInt(value);
            else if(part=='H') x=Integer.parseInt(value);
            else {
                int comma=value.indexOf(',');
                x=Integer.parseInt(value.substring(0,comma));
                y=Integer.parseInt(value.substring(comma+1));
            }
            if(part=='M') path.moveTo(x,y);
            else path.lineTo(x,y);
        }
        path.setFillType(Path.FillType.EVEN_ODD);
        return path;
    }
    private static final Path[] DIGITS={
        glyph("M14,0 H54 L68,14 V86 L54,100 H14 L0,86 V14 Z M24,18 H44 L49,23 V77 L44,82 H24 L19,77 V23 Z"),
        glyph("M6,19 L29,0 H46 V82 H65 V100 H3 V82 H26 V24 L6,40 Z"),
        glyph("M0,14 L14,0 H54 L68,14 V43 L20,80 V82 H68 V100 H0 V72 L49,34 V23 L44,18 H24 L19,23 V33 H0 Z"),
        glyph("M0,14 L14,0 H54 L68,14 V40 L58,49 L68,58 V86 L54,100 H14 L0,86 V68 H19 V77 L24,82 H44 L49,77 V63 L44,58 H21 V41 H44 L49,36 V23 L44,18 H24 L19,23 V31 H0 Z"),
        glyph("M0,57 L36,0 H59 V57 H68 V75 H59 V100 H40 V75 H0 Z M18,57 H40 V23 Z"),
        glyph("M2,0 H66 V18 H20 V38 L27,34 H54 L68,48 V86 L54,100 H14 L0,86 V69 H19 V77 L24,82 H44 L49,77 V57 L44,52 H26 L20,58 H2 Z"),
        glyph("M0,14 L14,0 H54 L68,14 V28 H49 V23 L44,18 H24 L19,23 V41 L27,36 H54 L68,50 V86 L54,100 H14 L0,86 Z M19,59 L24,54 H44 L49,59 V77 L44,82 H24 L19,77 Z"),
        glyph("M0,0 H68 V19 L31,100 H9 L46,19 H18 V33 H0 Z"),
        glyph("M0,14 L14,0 H54 L68,14 V40 L58,49 L68,58 V86 L54,100 H14 L0,86 V58 L10,49 L0,40 Z M19,22 L24,17 H44 L49,22 V36 L44,41 H24 L19,36 Z M19,63 L24,58 H44 L49,63 V78 L44,83 H24 L19,78 Z"),
        glyph("M0,14 L14,0 H54 L68,14 V86 L54,100 H14 L0,86 V72 H19 V77 L24,82 H44 L49,77 V59 L41,64 H14 L0,50 Z M19,23 L24,18 H44 L49,23 V41 L44,46 H24 L19,41 Z")
    };
    private static final Path PERCENT=glyph(
        "M8,0 H27 L35,8 V35 L27,43 H8 L0,35 V8 Z M13,12 H22 V31 H13 Z "+
        "M57,0 H72 L20,100 H5 Z M50,57 H69 L77,65 V92 L69,100 H50 L42,92 V65 Z M55,69 H64 V88 H55 Z");
    private static final Path LESS=glyph("M40,12 V33 L16,50 L40,67 V88 L0,59 V41 Z");
    static void number(Canvas c,String percent,float left,float top,float maxWidth,float height) {
        if(maxWidth<=0||height<=0) return;
        Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setColor(BLACK);
        boolean limited=percent.startsWith("<")||percent.startsWith(">");
        int first=limited?1:0, count=percent.length()-first-1;
        if(count<1||!percent.endsWith("%")) {
            c.drawRect(left,top+.41f*height,left+min(.95f*height,maxWidth),top+.59f*height,p);
            return;
        }
        float width=(limited?50:0)+count*80+64;
        float factor=min(height/100f,maxWidth/width);
        c.save();c.translate(left,top+(height-factor*100)*.5f);c.scale(factor,factor);
        if(limited) {
            c.save();
            if(percent.startsWith(">")) {c.translate(40,0);c.scale(-1,1);}
            c.drawPath(LESS,p);
            c.restore();c.translate(50,0);
        }
        for(int i=first;i<percent.length()-1;i++) {
            int digit=percent.charAt(i)-'0';
            if(digit>=0&&digit<=9) c.drawPath(DIGITS[digit],p);
            c.translate(80,0);
        }
        c.translate(0,17);c.scale(.83f,.83f);c.drawPath(PERCENT,p);
        c.restore();
    }
}
