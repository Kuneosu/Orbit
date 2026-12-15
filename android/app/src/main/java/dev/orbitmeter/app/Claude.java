package dev.orbitmeter.app;

import android.content.*;
import android.net.Uri;
import android.os.CancellationSignal;
import android.os.ParcelFileDescriptor;
import org.json.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.*;

/** 입력받은 한도만 정규화한다. 계정 쿠키나 로그인 토큰을 읽지 않는다. */
final class Claude {
    static final String DOCUMENT="claude_document";
    static final String[] LABELS={"5시간","주간"};
    private static final String[] WINDOWS={"five_hour","seven_day"};
    static final int[] PERIODS={5*3600,7*86400};
    private static final ExecutorService documents=Executors.newSingleThreadExecutor();
    private Claude() {}

    static JSONObject manual(long now,Double[] used,long[] resets) throws Exception {
        JSONArray windows=new JSONArray();
        for(int i=0;i<2;i++) {
            if(used[i]==null && resets[i]==0) continue;
            if(used[i]==null || !(used[i]>=0&&used[i]<=100) ||
                resets[i]<=now || resets[i]>now+PERIODS[i]) throw new IOException();
            windows.put(window(i,used[i],resets[i]));
        }
        return data(now,windows).put("manual",true);
    }
    private static JSONObject window(int i,double used,long reset) throws JSONException {
        return new JSONObject().put("label",LABELS[i]).put("used",used).put("reset",reset);
    }
    private static JSONObject data(long stamp,JSONArray windows) throws Exception {
        if(windows.length()==0) throw new IOException();
        return new JSONObject().put("asOf",stamp).put("windows",windows);
    }
    private static long epoch(Object value) throws IOException {
        if(!(value instanceof Long || value instanceof Integer)) throw new IOException();
        return ((Number)value).longValue();
    }
    static JSONObject parse(JSONObject source,long now) throws Exception {
        long stamp=epoch(source.opt("as_of"));
        if(stamp<=0||stamp>now+300) throw new IOException();
        JSONObject limits=source.getJSONObject("rate_limits");
        JSONArray windows=new JSONArray();
        for(int i=0;i<WINDOWS.length;i++) {
            if(limits.isNull(WINDOWS[i])) continue;
            JSONObject item=limits.getJSONObject(WINDOWS[i]);
            Object raw=item.opt("used_percentage");
            double used=item.optDouble("used_percentage");
            long reset=epoch(item.opt("resets_at"));
            if(!(raw instanceof Number)||!(used>=0&&used<=100)||reset<=stamp||
                reset>stamp+PERIODS[i]+300) throw new IOException();
            if(reset>now) windows.put(window(i,used,reset));
        }
        // 파일을 읽은 시각으로 덮어쓰면 오래된 잔여량이 새 값처럼 보인다.
        return data(stamp,windows);
    }

    static JSONObject read(Context c,Uri uri) throws Exception {
        if(uri==null||!"content".equals(uri.getScheme())) throw new IOException();
        ContentResolver resolver=c.getContentResolver();
        CancellationSignal cancel=new CancellationSignal();
        Future<JSONObject> job=documents.submit(()->{
            ParcelFileDescriptor fd=resolver.openFileDescriptor(uri,"r",cancel);
            if(fd==null) throw new IOException();
            try(InputStream input=new ParcelFileDescriptor.AutoCloseInputStream(fd)) {
                byte[] bytes=new byte[4097];
                int pos=0, size;
                while(pos<bytes.length&&(size=input.read(bytes,pos,bytes.length-pos))>0) pos+=size;
                if(pos==0 || pos==bytes.length) throw new IOException();
                return parse(new JSONObject(new String(bytes,0,pos,StandardCharsets.UTF_8)),Usage.time());
            }
        });
        try {return job.get(10,TimeUnit.SECONDS);}
        finally {
            if(!job.isDone()) {
                cancel.cancel();
                job.cancel(true);
            }
        }
    }
    static JSONObject readLinked(Context c) throws Exception {
        SharedPreferences prefs=Usage.prefs(c);
        String path=prefs.getString(DOCUMENT,null);
        if(path==null) throw new IOException();
        JSONObject data=read(c,Uri.parse(path));
        JSONObject saved=new JSONObject(prefs.getString("claude","{}"));
        if(data.getLong("asOf")<saved.optLong("asOf")) throw new IOException();
        return data;
    }
    static void release(Context c,String path) {
        if(path==null) return;
        try {c.getContentResolver().releasePersistableUriPermission(Uri.parse(path),Intent.FLAG_GRANT_READ_URI_PERMISSION);}
        catch(SecurityException ignored) { /* 문서 제공자가 이미 권한을 회수한 경우 */ }
    }
    static void save(Context c,JSONObject data,Uri file) {
        SharedPreferences p=Usage.prefs(c);
        String old=p.getString(DOCUMENT,null);
        String next=file==null?null:file.toString();
        p.edit().putString(DOCUMENT,next).putString("claude",data.toString())
                .putBoolean("auth2",true).remove("fail2")
                .putInt("visible",Usage.selection(p)|(1<<Usage.CLAUDE)).apply();
        if(old!=null&&!old.equals(next)) release(c,old);
        SyncJob.schedule(c);
        SyncJob.show(c);
    }
}
