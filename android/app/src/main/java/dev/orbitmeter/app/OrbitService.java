package dev.orbitmeter.app;

import android.app.*;
import android.content.*;
import android.content.pm.ServiceInfo;
import android.net.ConnectivityManager;
import android.os.*;

/** 로그인이나 위젯에서 직접 요청한 갱신에만 잠깐 연결을 유지한다. */
public final class OrbitService extends Service {
    private static final String CHANNEL="codex_login";
    private static final int NOTIFICATION=1455;
    private final Handler ui=new Handler(Looper.getMainLooper());
    private final Runnable deadline=this::expire;
    private static OrbitService running;
    private SignIn owner;

    static boolean restricted(Context c) {
        ConnectivityManager cm=c.getSystemService(ConnectivityManager.class);
        return cm.isActiveNetworkMetered() &&
            cm.getRestrictBackgroundStatus()==ConnectivityManager.RESTRICT_BACKGROUND_STATUS_ENABLED;
    }

    static void begin(Context c) {
        c.startForegroundService(new Intent(c,OrbitService.class));
    }

    @Override public int onStartCommand(Intent intent,int flags,int startId) {
        boolean refresh=intent!=null&&OrbitWidget.REFRESH.equals(intent.getAction());
        if(running==this) return START_NOT_STICKY;
        owner=SignIn.active;
        if(refresh?owner!=null||!SyncJob.hasAccount(this):owner==null||owner.service!=0) {
            stopSelf();return START_NOT_STICKY;
        }
        try {
            NotificationManager manager=getSystemService(NotificationManager.class);
            String channel=refresh?"widget_refresh":CHANNEL;
            manager.createNotificationChannel(new NotificationChannel(channel,refresh?"직접 새로고침":"Codex 로그인",NotificationManager.IMPORTANCE_LOW));
            PendingIntent open=PendingIntent.getActivity(this,1455,
                new Intent(this,MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP|Intent.FLAG_ACTIVITY_SINGLE_TOP),
                PendingIntent.FLAG_IMMUTABLE);
            Notification n=new Notification.Builder(this,channel).setSmallIcon(R.drawable.auth_status)
                .setContentTitle(refresh?"AI 잔여량 갱신 중":"Codex 로그인 중")
                .setContentText(refresh?"남은 한도를 확인하고 있습니다.":"브라우저에서 인증을 마치면 Orbit에 연결됩니다.")
                .setContentIntent(open).setOngoing(true).setShowWhen(false).setCategory(Notification.CATEGORY_PROGRESS).build();
            if(Build.VERSION.SDK_INT>=34)
                startForeground(NOTIFICATION,n,ServiceInfo.FOREGROUND_SERVICE_TYPE_SHORT_SERVICE);
            else startForeground(NOTIFICATION,n);
        } catch(RuntimeException denied) {
            if(refresh) SyncJob.manual(this);
            else owner.unavailable();
            stopSelf();
            return START_NOT_STICKY;
        }
        running=this;
        ui.removeCallbacks(deadline);
        ui.postDelayed(deadline,refresh?40000:171000);
        if(refresh) SyncJob.fetch(this);
        else owner.launch();
        return START_NOT_STICKY;
    }

    static void stopLogin(SignIn session) {
        if(running!=null && running.owner==session) running.done();
    }
    static void afterRead() {
        if(running!=null&&SignIn.active==null) running.done();
    }
    private void expire() {
        if(owner!=null&&owner==SignIn.active) owner.cancel(true);
        done();
    }
    private void done() {
        if(running!=this) return;
        running=null;
        ui.removeCallbacks(deadline);
        stopForeground(STOP_FOREGROUND_REMOVE);
        stopSelf();
    }
    @Override public void onTimeout(int id) {expire();}
    @Override public void onTimeout(int id,int type) {expire();}
    @Override public void onDestroy() {
        ui.removeCallbacks(deadline);
        if(running==this) running=null;
        super.onDestroy();
    }
    @Override public IBinder onBind(Intent i) {return null;}
}
