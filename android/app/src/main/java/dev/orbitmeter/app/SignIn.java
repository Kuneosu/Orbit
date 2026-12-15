package dev.orbitmeter.app;

import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.TimeUnit;
import java.util.regex.*;

final class SignIn {
    private static final Handler ui=new Handler(Looper.getMainLooper());
    static SignIn active;
    static MainActivity screen;
    static String message="";
    final int service;
    final Context context;
    private volatile Process agy;
    private Thread thread;
    private volatile boolean cancelled;
    volatile boolean needsCode;
    String url;
    private boolean opened;
    private final Runnable timeout=()->cancel(true);
    private static final Pattern GOOGLE=Pattern.compile("https://(?:accounts\\.google\\.com|antigravity\\.google|antigravity\\.google\\.com)/[^\\s\\x1B]+(?=[\\s\\x1B])");

    private SignIn(Context c,int service) {
        this.context=c.getApplicationContext();
        this.service=service;
    }
    static void start(MainActivity a,int service) {
        if(active!=null||SyncJob.busy) return;
        if(service==Usage.CLAUDE) { a.claude.show(); return; }
        message="";
        active=new SignIn(a,service);
        active.thread=new Thread(active::login,"Orbit-Login");
        ui.postDelayed(active.timeout,service==0?163000:300000);
        a.render(false);
        if(service==0) {
            try { OrbitService.begin(a); }
            catch(RuntimeException denied) { active.unavailable(); }
        } else active.launch();
    }
    void launch() {
        if(active==this && thread.getState()==Thread.State.NEW) thread.start();
    }
    void unavailable() {
        if(active!=this) return;
        cancel(false);
        message="로그인에 필요한 연결을 유지할 수 없습니다. 앱을 다시 열어 시도하세요.";
        if(screen!=null) screen.render(false);
    }

    private void login() {
        boolean result=false;
        try {
            if(service==0) Codex.login(context,str->ui.post(()->ready(str)));
            else {
                agy=Gemini.login(context);
                try {
                    if(cancelled) return;
                    InputStreamReader reader=new InputStreamReader(agy.getInputStream(),StandardCharsets.UTF_8);
                    StringBuilder text=new StringBuilder();
                    char[] part=new char[2048];
                    int n;
                    boolean found=false;
                    while((n=reader.read(part))>=0) {
                        if(found) continue;
                        text.append(part,0,n);
                        if(text.length()>65536) throw new IOException();
                        Matcher m=GOOGLE.matcher(text);
                        if(m.find()) {
                            found=true;
                            String target=m.group();
                            text.setLength(0);
                            ui.post(()->ready(target));
                        }
                    }
                    if(!found||!agy.waitFor(6,TimeUnit.SECONDS)||agy.exitValue()!=0) throw new IOException();
                } finally {
                    if(agy.isAlive()) agy.destroyForcibly();
                }
            }
            result=true;
        } catch(Exception ignored) { }
        final boolean ok=result;
        ui.post(()->complete(ok));
    }

    private void ready(String target) {
        if(this!=active||cancelled) return;
        url=target;
        needsCode=service==1;
        if(screen!=null) {
            screen.render(false);
            open();
        }
    }
    void open() {
        if(url==null||screen==null) return;
        try {
            Intent browser=new Intent(Intent.ACTION_VIEW,Uri.parse(url)).addCategory(Intent.CATEGORY_BROWSABLE);
            screen.startActivity(browser);
            opened=true;
        } catch(Exception e) {cancel(false);message="로그인에 사용할 브라우저를 확인하세요.";screen.render(false);}
    }
    void resume() {if(!opened&&url!=null) open();}
    void submit(String code) {
        if(!needsCode||agy==null||code.isEmpty()||code.contains("\n")||code.contains("\r")||code.length()>4096) return;
        needsCode=false;
        if(screen!=null) screen.render(false);
        new Thread(()->{
            try {
                OutputStream stream=agy.getOutputStream();
                stream.write((code+"\n").getBytes(StandardCharsets.UTF_8));
                stream.flush();
                stream.close();
            } catch(IOException e) { ui.post(()->complete(false)); }
        },"Orbit-Code").start();
    }
    void cancel(boolean elapsed) {
        if(active!=this) return;
        OrbitService.stopLogin(this);
        cancelled=true;
        thread.interrupt();
        if(agy!=null && agy.isAlive()) agy.destroyForcibly();
        active=null;
        url=null;
        ui.removeCallbacks(timeout);
        message=elapsed?"로그인 시간이 만료됐습니다. 다시 시도하세요.":"";
        if(screen!=null) screen.render(false);
    }
    private void complete(boolean ok) {
        if(active!=this||cancelled) return;
        active=null;url=null;
        ui.removeCallbacks(timeout);
        if(ok) {
            Usage.prefs(context).edit().putBoolean("auth"+service,true)
                    .remove("fail"+service).remove(Usage.KEYS[service]).apply();
            SyncJob.schedule(context);
            SyncJob.fetch(context);
        } else {
            OrbitService.stopLogin(this);
            message=Usage.TITLES[service]+" 로그인에 실패했습니다. "+
                (service==0&&OrbitService.restricted(context)?"데이터 절약 모드가 켜져 있습니다. Wi-Fi에서도 시도해 보세요.":"연결을 확인한 뒤 다시 시도하세요.");
            if(screen!=null) screen.render(false);
        }
    }
}
