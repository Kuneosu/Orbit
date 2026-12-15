package dev.orbitmeter.app;

import android.content.Context;
import android.content.SharedPreferences;
import org.json.*;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;

final class Usage {
    static final int CLAUDE=2;
    static final String[] KEYS={"codex","gemini","claude"};
    static final int ALL=(1<<KEYS.length)-1;
    static final String[] TITLES={"Codex","Gemini","Claude Code"};
    static final String[] PROVIDERS={"OpenAI","Antigravity","Anthropic"};
    static final class Window {
        final String label;
        final double used;
        final long reset;
        Window(String label, double used, long reset) {
            this.label=label; this.used=used; this.reset=reset;
        }
        // 앱 업데이트 전후 모두 같은 사용률을 저장하고, 표시할 때만 잔여율로 변환한다.
        double remaining() {
            double value=100.0-used;
            return used>0 && value==100 ? Math.nextDown(100.0) : value;
        }
        String percent() {
            double value=remaining();
            if (value>0 && value<1) return "<1%";
            if (value>99 && value<100) return ">99%";
            return Math.round(value)+"%";
        }
        String countdown(long now) {
            if(reset<=0) return "초기화 시간 미제공";
            long seconds=reset-now;
            if(seconds<=0) return "초기화됨";
            if(seconds<60) return "곧 초기화";
            long days=seconds/86400, hours=seconds/3600%24, minutes=seconds/60%60;
            if(days>0) return days+"일"+(hours>0?" "+hours+"시간":"")+" 뒤 초기화";
            if(hours>0) return hours+"시간"+(minutes>0?" "+minutes+"분":"")+" 뒤 초기화";
            return minutes+"분 뒤 초기화";
        }
        // 초 단위의 완료 시각에서 다음 문구가 달라지는 첫 시점을 구한다.
        long nextChange(long now) {
            if(reset<=now) return Long.MAX_VALUE;
            long seconds=reset-now;
            if(seconds<60) return reset;
            return now+seconds%(seconds>=86400?3600:60)+1;
        }
    }
    static final class Service {
        final int index;
        final long asOf,now;
        final ArrayList<Window> windows=new ArrayList<>();
        final boolean failed,expired,connected,manual;
        final String note;
        Service(int i, JSONObject data, boolean error, long now, boolean signed) {
            index=i;
            this.now=now;
            asOf=data.optLong("asOf");
            connected=signed;
            manual=i==CLAUDE&&data.optBoolean("manual",false);
            failed=error;
            note=data.optString("note","");
            JSONArray a=data.optJSONArray("windows");
            boolean passed=false;
            if(a!=null) for(int j=0;j<a.length()&&windows.size()<2;j++) {
                JSONObject o=a.optJSONObject(j);
                if(o==null || !(o.opt("used") instanceof Number)) continue;
                double used=o.optDouble("used");
                long reset=o.optLong("reset");
                if(reset>0 && now>=reset) { passed=true; continue; }
                if(used>=0 && used<=100) windows.add(new Window(o.optString("label"),used,reset));
            }
            expired=passed;
        }
        boolean stale(long now) {return failed||expired||windows.isEmpty()||!note.isEmpty()||asOf==0||now-asOf>3600;}
        String empty() {
            if(!connected) return index==CLAUDE?"등록 필요":"로그인 필요";
            if(expired) return "초기화됨 · 갱신 필요";
            return failed ? "조회 실패" : "조회 중";
        }
        String description() {
            StringBuilder out=new StringBuilder(TITLES[index]);
            for(Window w:windows) out.append(", ").append(w.label).append(" ").append(w.percent()).append(" 남음, ")
                    .append(w.countdown(now));
            if(windows.isEmpty()) out.append(", ").append(empty());
            if(manual) out.append(", 직접 입력");
            if(asOf>0) out.append(", ").append(format(asOf,"M/d HH:mm")).append(" 기준");
            return out.toString();
        }
    }

    final long now;
    final Service[] services=new Service[KEYS.length];
    final Service[] visible;
    final int mask;
    static final String BARCODE="gauge_barcode";
    final boolean loading,barcode;

    static SharedPreferences prefs(Context c) {return c.getSharedPreferences("usage",Context.MODE_PRIVATE);}
    static long time() {return System.currentTimeMillis()/1000;}
    static String format(long t,String fmt) {
        return Instant.ofEpochSecond(t).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern(fmt, Locale.KOREA));
    }
    static int selection(SharedPreferences p) {
        // 기존 위젯에 새 서비스의 빈 칸이 생기지 않도록 두 서비스로 시작한다.
        return normalize(p.getInt("visible",3));
    }
    static int normalize(int mask) {return (mask&ALL)==0?3:mask&ALL;}
    private Service[] selected() {
        ArrayList<Service> chosen=new ArrayList<>();
        for(Service s:services) if((mask&(1<<s.index))!=0) chosen.add(s);
        return chosen.toArray(new Service[0]);
    }
    Usage(Context c) {
        now=time();
        SharedPreferences p=prefs(c);
        loading=SyncJob.busy;
        mask=selection(p);
        barcode=p.getBoolean(BARCODE,true);
        for(int i=0;i<services.length;i++) {
            JSONObject data;
            try { data=new JSONObject(p.getString(KEYS[i],"{}")); }
            catch(JSONException e) {data=new JSONObject();}
            services[i]=new Service(i,data,p.getBoolean("fail"+i,false),now,p.getBoolean("auth"+i,false));
        }
        visible=selected();
    }
    Usage(long t,JSONObject a,JSONObject b,boolean busy) {
        this(t,new JSONObject[]{a,b,null},busy,3);
    }
    Usage(long t,JSONObject[] data,boolean busy,int selection) {
        this(t,data,busy,selection,true);
    }
    Usage(long t,JSONObject[] data,boolean busy,int selection,boolean barcode) {
        now=t; loading=busy; mask=normalize(selection);
        this.barcode=barcode;
        for(int i=0;i<services.length;i++)
            services[i]=new Service(i,data[i]!=null?data[i]:new JSONObject(),false,t,data[i]!=null);
        visible=selected();
    }
    long stamp() {
        long oldest=Long.MAX_VALUE;
        for(Service s:visible) if(s.asOf>0) oldest=Math.min(s.asOf,oldest);
        return oldest==Long.MAX_VALUE?0:oldest;
    }
    long nextChange() {
        long next=Long.MAX_VALUE;
        for(Service service:visible) for(Window w:service.windows)
            next=Math.min(next,w.nextChange(now));
        return next;
    }
    boolean canRefresh() {
        for(Service s:visible) if(s.connected&&!s.manual) return true;
        return false;
    }
    boolean due() {
        for(Service s:visible) if(s.connected&&!s.manual&&(s.asOf<now-300||s.expired)) return true;
        return false;
    }
    boolean fresh() {
        for(Service s:visible) if(s.manual||s.stale(now)) return false;
        return true;
    }
    String status() {
        if(loading) return "동기화 중";
        if(stamp()==0) {
            for(Service s:visible) if(s.failed) return "확인 필요";
            return "서비스 등록";
        }
        String when=format(stamp(),format(now,"yyyyDDD").equals(format(stamp(),"yyyyDDD"))?"HH:mm":"M/d HH:mm");
        if(visible.length==1&&visible[0].manual) return "직접 입력 · "+when;
        return fresh()?when+" 기준":"저장값 · "+when;
    }
    String description() {
        StringBuilder text=new StringBuilder("AI 잔여량, ").append(status());
        for(Service s:visible) text.append(", ").append(s.description());
        return text.toString();
    }
}
