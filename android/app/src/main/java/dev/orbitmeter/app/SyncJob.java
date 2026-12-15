package dev.orbitmeter.app;

import android.app.job.*;
import android.content.*;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import org.json.JSONObject;
import java.util.*;
import java.util.concurrent.*;

public class SyncJob extends JobService {
    static final int PERIODIC=17301, ONCE=17302;
    static volatile boolean busy=false;
    static final Set<Runnable> listeners=new CopyOnWriteArraySet<>();
    static final Handler main=new Handler(Looper.getMainLooper());
    private static final ExecutorService workers=Executors.newFixedThreadPool(Usage.KEYS.length);
    private static final ArrayList<Future<?>> tasks=new ArrayList<>();
    private static final Map<JobParameters,Runnable> jobs=new HashMap<>();
    private static boolean foreground;
    private static int generation, remaining;
    private static long startedAt;
    private static final JSONObject[] received=new JSONObject[Usage.KEYS.length];
    private static int requested;

    static void show(Context c) {
        OrbitWidget.update(c);
        for(Runnable f:listeners) f.run();
    }

    static void schedule(Context c) {
        JobScheduler js=c.getSystemService(JobScheduler.class);
        if(OrbitWidget.ids(c).length==0||!hasAccount(c)) {
            js.cancel(PERIODIC);
            return;
        }
        JobInfo old=js.getPendingJob(PERIODIC);
        boolean needsNetwork=(targets(c,false)&(1<<Usage.CLAUDE))==0;
        if(old==null||(old.getRequiredNetwork()!=null)!=needsNetwork) {
            JobInfo.Builder regular=new JobInfo.Builder(PERIODIC,new ComponentName(c,SyncJob.class))
                .setPeriodic(15*60_000L).setPersisted(true);
            if(needsNetwork) regular.setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY);
            js.schedule(regular.build());
        }
    }

    static void manual(Context c) {
        JobScheduler js=c.getSystemService(JobScheduler.class);
        if(busy || js.getPendingJob(ONCE)!=null) return;
        JobInfo.Builder b=new JobInfo.Builder(ONCE,new ComponentName(c,SyncJob.class));
        if(js.schedule(b.setExpedited(true).build())!=JobScheduler.RESULT_SUCCESS)
            js.schedule(b.setExpedited(false).setOverrideDeadline(0).build());
    }

    @Override public boolean onStartJob(JobParameters p) {
        if(SignIn.active!=null||!hasAccount(this)) return false;
        // 로컬 파일 갱신은 네트워크가 필요 없다. 데이터 절약 모드에서는 네트워크 조회를 생략한다.
        int targets=targets(this,p.getJobId()==PERIODIC);
        if(targets==0) {
            OrbitWidget.update(this);
            return false;
        }
        jobs.put(p,()->jobFinished(p,false));
        begin(getApplicationContext(),targets);
        return true;
    }

    @Override public boolean onStopJob(JobParameters p) {
        jobs.remove(p);
        if(!foreground&&jobs.isEmpty()&&busy) {
            ++generation;
            for(Future<?> task:tasks) task.cancel(true);
            tasks.clear();
            busy=false;
            show(getApplicationContext());
        }
        return false;
    }

    static boolean hasAccount(Context context) {
        return targets(context,false)!=0;
    }

    static int targets(Context c,boolean periodic) {
        SharedPreferences p=Usage.prefs(c);
        int mask=Usage.selection(p);
        for(int i=0;i<Usage.KEYS.length;i++)
            if(!p.getBoolean("auth"+i,false)) mask&=~(1<<i);
        int file=1<<Usage.CLAUDE;
        if(!p.contains(Claude.DOCUMENT)) mask&=~file;
        if(periodic&&(OrbitService.restricted(c)||
                c.getSystemService(android.net.ConnectivityManager.class).getActiveNetwork()==null)) mask&=file;
        return mask;
    }

    static void fetch(Context context) {
        int targets=targets(context,false);
        if(SignIn.active!=null||targets==0) return;
        foreground=true;
        begin(context.getApplicationContext(),targets);
    }

    private static void begin(Context c,int targets) {
        if(busy) return;
        busy=true;
        requested=targets;
        final int round=++generation;
        startedAt=SystemClock.elapsedRealtime();
        show(c);
        remaining=0;
        // 로그인 중에는 새 요청을 시작하지 않고, 동시에 들어온 요청은 한 번만 처리한다.
        for(int index=0;index<Usage.KEYS.length;index++) {
            if((targets&(1<<index))==0) continue;
            int i=index;
            remaining++;
            received[i]=null;
            tasks.add(workers.submit(()->{
                JSONObject result=null;
                try { result=i==0?Codex.read(c):i==1?Gemini.read(c):Claude.readLinked(c); }
                catch(Exception ignored) { /* 실패한 서비스는 이전 시각과 수치를 유지한다. */ }
                JSONObject value=result;
                main.post(()->{
                    if(generation!=round) return;
                    received[i]=value;
                    if(--remaining==0)
                        main.postDelayed(()->finish(c,round),Math.max(0,680-(SystemClock.elapsedRealtime()-startedAt)));
                });
            }));
        }
    }

    private static void finish(Context c,int round) {
        if(round!=generation) return;
        SharedPreferences prefs=Usage.prefs(c);
        SharedPreferences.Editor edit=prefs.edit();
        for(int i=0;i<Usage.KEYS.length;i++) {
            if((requested&(1<<i))==0||!prefs.getBoolean("auth"+i,false)) continue;
            if(received[i]!=null) edit.putString(Usage.KEYS[i],received[i].toString());
            edit.putBoolean("fail"+i,received[i]==null);
            received[i]=null;
        }
        edit.apply();
        OrbitService.afterRead();
        busy=false;
        foreground=false;
        tasks.clear();
        show(c);
        List<Runnable> callbacks=new ArrayList<>(jobs.values());
        jobs.clear();
        for(Runnable f:callbacks) f.run();
    }
}
