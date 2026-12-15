package dev.orbitmeter.app;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.appwidget.*;
import android.content.*;
import android.os.Bundle;
import android.util.SizeF;
import android.view.View;
import android.widget.RemoteViews;
import java.util.*;

public class OrbitWidget extends AppWidgetProvider {
    static final String REFRESH="dev.orbitmeter.app.REFRESH";
    private static final String COUNTDOWN="dev.orbitmeter.app.COUNTDOWN";
    static int[] ids(Context c) {
        return AppWidgetManager.getInstance(c).getAppWidgetIds(new ComponentName(c,OrbitWidget.class));
    }
    @Override public void onUpdate(Context c,AppWidgetManager manager,int[] ids) {
        update(c);
        SyncJob.schedule(c);
        if(!OrbitService.restricted(c)&&new Usage(c).due()) SyncJob.manual(c);
    }
    @Override public void onDisabled(Context c) {
        scheduleCountdown(c,Long.MAX_VALUE);
        SyncJob.schedule(c);
    }
    // 기기를 깨우거나 추가 네트워크 조회를 하지 않고 저장한 한도의 시간 표시만 바꾼다.
    private static void scheduleCountdown(Context c,long next) {
        AlarmManager alarms=c.getSystemService(AlarmManager.class);
        PendingIntent tick=PendingIntent.getBroadcast(c,0,
            new Intent(c,OrbitWidget.class).setAction(COUNTDOWN),PendingIntent.FLAG_IMMUTABLE);
        if(next==Long.MAX_VALUE) alarms.cancel(tick);
        else alarms.set(AlarmManager.RTC,next*1000L,tick);
    }
    @Override public void onAppWidgetOptionsChanged(Context c,AppWidgetManager m,int id,Bundle options) {
        update(c);
    }
    @Override public void onReceive(Context c, Intent it) {
        if(COUNTDOWN.equals(it.getAction())) {
            update(c);
        } else if(Intent.ACTION_TIME_CHANGED.equals(it.getAction()) || Intent.ACTION_TIMEZONE_CHANGED.equals(it.getAction()) ||
           Intent.ACTION_BOOT_COMPLETED.equals(it.getAction()) || Intent.ACTION_MY_PACKAGE_REPLACED.equals(it.getAction())) {
            if(ids(c).length>0) onUpdate(c,AppWidgetManager.getInstance(c),ids(c));
        } else super.onReceive(c,it);
    }
    static void update(Context c) {
        AppWidgetManager manager=AppWidgetManager.getInstance(c);
        Usage u=new Usage(c);
        int[] widgets=ids(c);
        scheduleCountdown(c,widgets.length==0?Long.MAX_VALUE:u.nextChange());
        for(int id:widgets) {
            Bundle b=manager.getAppWidgetOptions(id);
            List<SizeF> sizes=b.getParcelableArrayList(AppWidgetManager.OPTION_APPWIDGET_SIZES);
            int w=b.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH,320);
            int h=b.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT,164);
            if(w<100) w=320;
            if(h<60) h=164;
            try {
                if(sizes==null||sizes.size()<=1) {
                    if(sizes!=null&&!sizes.isEmpty()) {w=Math.round(sizes.get(0).getWidth());h=Math.round(sizes.get(0).getHeight());}
                    manager.updateAppWidget(id,layout(c,u,w,h,1100000));
                } else {
                    Map<SizeF,RemoteViews> all=new LinkedHashMap<>();
                    for(SizeF size:sizes) {
                        if(all.size()==6) break;
                        if(size.getWidth()>=100 && size.getHeight()>=60)
                            all.put(size,layout(c,u,size.getWidth(),size.getHeight(),1650000/Math.min(sizes.size(),6)));
                    }
                    manager.updateAppWidget(id,new RemoteViews(all));
                }
            } catch(IllegalArgumentException tooLarge) {
                manager.updateAppWidget(id,layout(c,u,w,h,280000));
            }
        }
    }
    static RemoteViews layout(Context c,Usage u,float width,float height,int limit) {
        RemoteViews rv=new RemoteViews(c.getPackageName(),R.layout.widget);
        rv.setImageViewBitmap(R.id.art,Panel.bitmap(c,u,Math.max(width,150),Math.max(height,78),limit));
        rv.setContentDescription(R.id.art,u.description());
        rv.setViewVisibility(R.id.spinner,u.loading ? View.VISIBLE : View.GONE);
        PendingIntent open=PendingIntent.getActivity(c,0,new Intent(c,MainActivity.class)
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP|Intent.FLAG_ACTIVITY_SINGLE_TOP),PendingIntent.FLAG_IMMUTABLE);
        rv.setOnClickPendingIntent(R.id.art,open);
        PendingIntent refresh=PendingIntent.getForegroundService(c,1,new Intent(c,OrbitService.class)
            .setAction(REFRESH),PendingIntent.FLAG_IMMUTABLE);
        rv.setOnClickPendingIntent(R.id.refresh,u.canRefresh()?refresh:open);
        return rv;
    }
}
