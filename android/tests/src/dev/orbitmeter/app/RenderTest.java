package dev.orbitmeter.app;

import android.app.Instrumentation;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Rect;
import android.os.Bundle;
import android.util.Base64;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.RemoteViews;
import java.io.ByteArrayOutputStream;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Supplier;
import org.json.JSONArray;
import org.json.JSONObject;

final class RenderTest {
    private static JSONObject sample(long now, int value, int weekly) throws Exception {
        JSONArray windows = new JSONArray();
        if (value >= 0) windows.put(new JSONObject().put("label", "5시간")
                .put("used", value).put("reset", now + 3600 * 4 + 59 * 60));
        windows.put(new JSONObject().put("label", "주간")
                .put("used", weekly).put("reset", now + 86400 * 6 + 23 * 3600 + 30 * 60));
        return new JSONObject().put("asOf", now).put("windows", windows);
    }

    static void run(Instrumentation it) throws Exception {
        Context ctx = it.getTargetContext();
        // 공개용 이미지에는 기기에 저장된 계정, 잔여량, 현재 시각을 사용하지 않는다.
        long now = LocalDateTime.of(2025, 1, 1, 9, 41).atZone(ZoneId.systemDefault()).toEpochSecond();
        Usage sample = new Usage(now, sample(now, -1, 63), sample(now, 36, 81), false);
        Usage edge = new Usage(now, sample(now, 100, 100), sample(now, 0, 0), true);
        for (int[] dims : new int[][]{{350,180},{268,133},{475,205},{220,110},{365,220},{570,155}}) {
            int w = dims[0], h = dims[1];
            send(it, "example-" + w, widget(it, ctx, w, h, w == 220 ? edge : sample));
        }
        send(it, "minimum", widget(it,ctx,200,104,highUsage(now)));
        JSONObject left=sample(now,-1,63),right=sample(now,36,81);
        Usage later=new Usage(now+60,left,right,false);
        Bitmap before=widget(it,ctx,364,217,sample), after=widget(it,ctx,364,217,later);
        // 네트워크나 잔여율은 그대로 두고 실제로 오른쪽 아래 시간 문구가 바뀌는지 검사한다.
        int changed=0;
        for(int y=0;y<before.getHeight();y++) for(int x=0;x<before.getWidth();x++) {
            if(before.getPixel(x,y)==after.getPixel(x,y)) continue;
            if(x<before.getWidth()/2 || y<before.getHeight()*.81f) throw new AssertionError();
            changed++;
        }
        if(changed<10 || !later.description().contains("4시간 58분 뒤 초기화")) throw new AssertionError();
        send(it, "zero", widget(it,ctx,364,217,new Usage(now,sample(now,-1,100),sample(now,0,100),false)));
        Usage fractions = new Usage(now,sample(now,-1,1),sample(now,99,1),false);
        fractions.services[0].windows.set(0,new Usage.Window("주간",.2,now+86400));
        fractions.services[1].windows.set(0,new Usage.Window("5시간",99.8,now+4000));
        send(it, "fractions", widget(it,ctx,364,217,fractions));
        send(it, "on-white", composite(before, Color.WHITE));
        send(it, "on-black", composite(before, Color.BLACK));

        Usage empty = new Usage(now, new JSONObject[3], false, Usage.ALL);
        Usage loading = new Usage(now, sample(now, -1, 63), sample(now, 36, 81), true);
        Usage high = new Usage(now, sample(now, -1, 0), sample(now, 3, 0), false);
        send(it, "logged-out", widget(it, ctx, 364, 217, empty));
        send(it, "loading", widget(it, ctx, 364, 217, loading));
        send(it, "high", widget(it, ctx, 364, 217, high));

        JSONObject claude=sample(now,16,28).put("manual",true);
        claude.getJSONArray("windows").getJSONObject(0).put("reset",now+2*3600+26*60);
        JSONObject[] data={left,right,claude};
        checkSelections(it,ctx,now,data);
        Usage three=new Usage(now,data,false,Usage.ALL);
        Usage plain=new Usage(now,data,false,Usage.ALL,false);
        for(int[] dims:new int[][]{{268,133},{200,104}}) {
            int w=dims[0], h=dims[1];
            Bitmap narrow=widget(it,ctx,w,h,three);
            send(it,"example-three-"+w,narrow);
            checkChange(narrow,widget(it,ctx,w,h,plain),widgetGauges(narrow,plain));
        }
        // 한도 소진과 전량 잔여를 나란히 그려 채우는 방향과 양 끝값을 검사한다.
        JSONObject[] extremes={sample(now,-1,100),sample(now,0,100),null};
        widget(it,ctx,364,217,new Usage(now,extremes,false,3,false));

        // Activity를 열지 않고 실제 상세 화면을 만드는 동일한 함수를 사용한다.
        Bitmap example=draw(it,ctx,392,840,() -> MainActivity.preview(ctx,sample,392));
        send(it,"example-detail",example);
        send(it,"small-detail",draw(it,ctx,328,920,() -> MainActivity.preview(ctx,sample,328)));
        List<Rect> gauges=new ArrayList<>();
        Bitmap detail=detail(it,ctx,three,gauges);
        List<Rect> plainGauges=new ArrayList<>();
        Bitmap detailBar=detail(it,ctx,plain,plainGauges);
        if(!gauges.equals(plainGauges)) throw new AssertionError("게이지 위치가 달라졌습니다.");
        checkChange(detail,detailBar,gauges);
        send(it,"example-three-detail",detail);
        send(it,"example-three-detail-bar",detailBar);
    }

    // 숨긴 계정의 기록 유무가 화면과 접근성 문구에 영향을 주지 않아야 한다.
    private static void checkSelections(Instrumentation it,Context ctx,long now,JSONObject[] data) throws Exception {
        for(int mask=1;mask<=Usage.ALL;mask++) {
            Usage state=new Usage(now,data,false,mask);
            if(state.visible.length!=Integer.bitCount(mask)) throw new AssertionError("선택 개수가 다릅니다.");
            JSONObject[] subset=data.clone();
            int position=0;
            for(int i=0;i<data.length;i++) {
                boolean show=(mask&(1<<i))!=0;
                if(state.description().contains(Usage.TITLES[i])!=show)
                    throw new AssertionError("접근성 문구가 선택과 다릅니다.");
                if(!show) subset[i]=null;
                else if(state.visible[position++].index!=i) throw new AssertionError("표시 순서가 다릅니다.");
            }
            Bitmap image=widget(it,ctx,365,220,state);
            Usage plain=new Usage(now,data,false,mask,false);
            if(!state.barcode||plain.barcode||!state.description().equals(plain.description()))
                throw new AssertionError("기본 게이지 또는 접근성 문구가 다릅니다.");
            Bitmap bar=widget(it,ctx,365,220,plain);
            checkChange(image,bar,widgetGauges(bar,plain));
            if(mask!=Usage.ALL) {
                Usage isolated=new Usage(now,subset,false,mask);
                if(!state.description().equals(isolated.description()) ||
                        !image.sameAs(widget(it,ctx,365,220,isolated)))
                    throw new AssertionError("숨긴 서비스가 렌더링에 영향을 줍니다.");
            }
            if(mask==(1<<Usage.CLAUDE)) send(it,"example-one",image);
            if(mask==Usage.ALL) {
                send(it,"example-three",image);
                send(it,"example-three-bar",bar);
            }
        }
    }

    private static Bitmap widget(Instrumentation it, Context ctx, int w, int h, Usage state) {
        Bitmap result = draw(it, ctx, w, h, () -> {
            RemoteViews views = OrbitWidget.layout(ctx, state, w, h, 980000);
            View view = views.apply(ctx, new FrameLayout(ctx));
            View art = view.findViewById(R.id.art);
            if (!state.description().contentEquals(art.getContentDescription())) throw new AssertionError();
            if ((view.findViewById(R.id.spinner).getVisibility() == View.VISIBLE) != state.loading)
                throw new AssertionError();
            if (!view.findViewById(R.id.refresh).hasOnClickListeners() || !art.hasOnClickListeners())
                throw new AssertionError();
            return view;
        });
        checkPaper(result);
        checkBars(result,state);
        return result;
    }

    private static Bitmap draw(Instrumentation it, Context ctx, int w, int h, Supplier<View> factory) {
        return draw(it,ctx,w,h,factory,null);
    }

    private static Bitmap draw(Instrumentation it, Context ctx, int w, int h, Supplier<View> factory,
                               Consumer<View> onLayout) {
        Bitmap target = Bitmap.createBitmap(w * 2, h * 2, Bitmap.Config.ARGB_8888);
        Throwable[] problem = new Throwable[1];
        it.runOnMainSync(() -> {
            try {
                View view = factory.get();
                float density = ctx.getResources().getDisplayMetrics().density;
                int width = Math.round(w * density), height = Math.round(h * density);
                view.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                        View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY));
                view.layout(0, 0, width, height);
                if(view instanceof Dashboard) checkText(view,0,width);
                if(onLayout!=null) onLayout.accept(view);
                Canvas canvas = new Canvas(target);
                canvas.scale((float) target.getWidth() / width, (float) target.getHeight() / height);
                view.draw(canvas);
            } catch (Throwable e) { problem[0] = e; }
        });
        if (problem[0] != null) throw new AssertionError(problem[0]);
        return target;
    }

    private static void checkText(View v,int start,int stop) {
        int left=start+v.getLeft(),right=left+v.getWidth();
        if (v instanceof android.widget.TextView && v.getVisibility()==View.VISIBLE) {
            android.widget.TextView t=(android.widget.TextView)v;
            if(t.length()>0 && (v.getWidth()<2 || v.getHeight()<2 || left<0 || right>stop))
                throw new AssertionError("상세 화면의 텍스트가 잘렸습니다. "+left+"~"+right);
        }
        if(v instanceof android.view.ViewGroup) {
            android.view.ViewGroup group=(android.view.ViewGroup)v;
            for(int i=0;i<group.getChildCount();i++) checkText(group.getChildAt(i),left,stop);
        }
    }

    private static Usage highUsage(long now) throws Exception {
        return new Usage(now,sample(now,0,0),sample(now,0,0),false);
    }

    private static void checkPaper(Bitmap bitmap) {
        int w = bitmap.getWidth(), h = bitmap.getHeight();
        for (int x : new int[]{0, w - 1}) {
            for (int y : new int[]{0, h - 1}) {
                if (Color.alpha(bitmap.getPixel(x, y)) > 32)
                    throw new AssertionError("위젯 모서리가 불투명합니다.");
            }
        }
        int light=0, dark=0;
        for (int y=h/8; y<h*7/8; y+=3) {
            for (int x=w/8; x<w*7/8; x+=3) {
                int pixel=bitmap.getPixel(x,y);
                if (Color.alpha(pixel)<250 || Color.red(pixel)!=Color.green(pixel) || Color.green(pixel)!=Color.blue(pixel))
                    throw new AssertionError("흑백 종이 배경이 잘못됐습니다.");
                if (Color.red(pixel)<70) ++dark;
                if (Color.red(pixel)>210) ++light;
            }
        }
        if (light<100 || dark<20) throw new AssertionError("전자잉크 대비를 확인하세요.");
    }

    private static Bitmap detail(Instrumentation it,Context ctx,Usage state,List<Rect> gauges) {
        List<Usage.Window> periods=new ArrayList<>();
        for(Usage.Service service:state.visible) periods.addAll(service.windows);
        List<String> labels=new ArrayList<>();
        Bitmap result=draw(it,ctx,392,1200,()->MainActivity.preview(ctx,state,392),
                v->collectGauges((ViewGroup)v,v,gauges,labels));
        if(gauges.size()!=periods.size()) throw new AssertionError("상세 화면의 한도 구간 수가 다릅니다.");
        for(int i=0;i<periods.size();i++) {
            Usage.Window item=periods.get(i);
            String expected=item.label+" "+item.percent()+" 남음, "+item.countdown(state.now);
            if(!expected.equals(labels.get(i))) throw new AssertionError("구간별 접근성 설명이 다릅니다.");
            Rect gauge=gauges.get(i);
            // 큰 글꼴에서는 마지막 구간이 스크롤 아래에 있을 수 있다.
            if(!state.barcode && gauge.centerY()<result.getHeight())
                checkSolid(result,gauge,1-item.used/100);
        }
        return result;
    }

    // 상세 화면의 실제 배치 좌표를 출력 이미지의 픽셀 좌표로 변환한다.
    private static void collectGauges(ViewGroup root,View v,List<Rect> gauges,List<String> labels) {
        if(v instanceof Dashboard.Gauge) {
            Rect r=new Rect();
            v.getDrawingRect(r);
            root.offsetDescendantRectToMyCoords(v,r);
            float sx=784f/root.getWidth(),sy=2400f/root.getHeight();
            gauges.add(new Rect(Math.round(r.left*sx),Math.round(r.top*sy),
                    Math.round(r.right*sx),Math.round(r.bottom*sy)));
            labels.add(String.valueOf(((View)v.getParent()).getContentDescription()));
        } else if(v instanceof ViewGroup) {
            ViewGroup g=(ViewGroup)v;
            for(int i=0;i<g.getChildCount();i++) collectGauges(root,g.getChildAt(i),gauges,labels);
        }
    }

    // 게이지를 바꾸면 각 구간의 무늬만 달라지고 숫자와 남은 시간은 같아야 한다.
    private static void checkChange(Bitmap before,Bitmap after,List<Rect> gauges) {
        int width=before.getWidth(),height=before.getHeight();
        int[] first=new int[width],second=new int[width],changes=new int[gauges.size()];
        for(int y=0;y<height;y++) {
            before.getPixels(first,0,width,0,y,width,1);
            after.getPixels(second,0,width,0,y,width,1);
            for(int x=0;x<width;x++) {
                if(first[x]==second[x]) continue;
                int i=0;
                for(;i<gauges.size();i++) {
                    Rect r=gauges.get(i);
                    if(x>=r.left-2 && x<r.right+2 && y>=r.top-2 && y<r.bottom+2) break;
                }
                if(i==gauges.size()) throw new AssertionError("게이지 외부가 변경됐습니다.");
                changes[i]++;
            }
        }
        for(int i=0;i<changes.length;i++)
            if(gauges.get(i).centerY()<height && changes[i]<10)
                throw new AssertionError("게이지 모드가 바뀌지 않았습니다.");
    }

    private static List<Rect> widgetGauges(Bitmap bitmap,Usage state) {
        // 결과 이미지는 1dp당 2픽셀이다. 세 줄 배치에서는 바코드의 세로 위치도 달라진다.
        int w=bitmap.getWidth(),h=bitmap.getHeight(),count=state.visible.length;
        boolean rows=count==3&&w<2*288;
        float edge=count==3&&!rows?Math.min(2*16,w*.028f):Math.min(2*24,w*.043f);
        float inner=w-2*edge,top=Math.min(2*51,h*.205f);
        List<Rect> gauges=new ArrayList<>();
        for (int i=0;i<count;i++) {
            int left=Math.round(edge+(rows?inner*.294f:w*(float)i/count));
            int width=Math.round(rows?inner*.25f:(float)w/count-2*edge);
            int y=Math.round(top+(h-top)*(rows?(i+.785f)/count:.708f));
            int half=Math.round((h-top)*.075f/(rows?count:1));
            gauges.add(new Rect(left,y-half,left+width,y+half));
        }
        return gauges;
    }

    // 일반 막대는 경계의 보간 픽셀을 제외한 중앙선 전체가 끊김 없이 검정과 회색이어야 한다.
    private static void checkSolid(Bitmap bitmap,Rect gauge,double share) {
        int split=gauge.left+(int)Math.round(gauge.width()*share);
        for(int x=gauge.left+3;x<gauge.right-3;x++) {
            if(Math.abs(x-split)<3) continue;
            int tone=Color.red(bitmap.getPixel(x,gauge.centerY()));
            if(x<split ? tone>=80 : tone<100||tone>230)
                throw new AssertionError("일반 막대의 잔여량과 배경이 다릅니다.");
        }
    }

    // 저장된 사용률이 반전되어, 왼쪽부터 정확히 잔여량만큼 검은 줄이 인쇄되는지 확인한다.
    private static void checkBars(Bitmap bitmap,Usage state) {
        List<Rect> gauges=widgetGauges(bitmap,state);
        boolean rows=state.visible.length==3&&bitmap.getWidth()<2*288;
        for (int i=0;i<state.visible.length;i++) {
            Usage.Service service=state.visible[i];
            if (service.windows.isEmpty()) continue;
            Rect gauge=gauges.get(i);
            double share=1.0-service.windows.get(0).used/100.0;
            if(!state.barcode) {
                checkSolid(bitmap,gauge,share);
                continue;
            }
            int left=gauge.left,width=gauge.width(),y=gauge.centerY();
            int end=-1;
            for(int dx=0;dx<width;dx++) if (Color.red(bitmap.getPixel(left+dx,y))<80) end=dx;
            // 세 줄 배치에서는 한 줄무늬의 폭이 1픽셀 미만이므로 잉크가 번지는 오차를 허용한다.
            if(Math.abs((end+1.0)/width-share)>(rows?.08:.045))
                throw new AssertionError("바코드와 잔여 비율이 다릅니다.");
        }
    }

    private static Bitmap composite(Bitmap widget, int background) {
        Bitmap out = Bitmap.createBitmap(widget.getWidth(), widget.getHeight(), Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(out);
        canvas.drawColor(background);
        canvas.drawBitmap(widget, 0, 0, null);
        return out;
    }

    private static void send(Instrumentation it, String name, Bitmap image) {
        ByteArrayOutputStream png = new ByteArrayOutputStream();
        if (!image.compress(Bitmap.CompressFormat.PNG, 100, png)) throw new AssertionError();
        String encoded = Base64.encodeToString(png.toByteArray(), Base64.NO_WRAP);
        for (int i = 0; i < encoded.length(); i += 6000) {
            Bundle status = new Bundle();
            status.putString("png", name + " " + encoded.substring(i, Math.min(i + 6000, encoded.length())));
            it.sendStatus(1, status);
        }
    }
}
