package dev.orbitmeter.app;

import android.app.*;
import android.appwidget.*;
import android.content.*;
import android.graphics.Insets;
import android.os.*;
import android.view.*;
import android.widget.Toast;
import java.io.File;
import java.nio.file.Files;
import java.util.Comparator;

public final class MainActivity extends Activity {
    private final Handler ui=new Handler(Looper.getMainLooper());
    private final Runnable listener=()->render(!SyncJob.busy);
    private final Runnable clock=()->{
        if(SignIn.active==null&&!SyncJob.busy) render(false);
    };
    private Dashboard dashboard;
    final ClaudeForm claude=new ClaudeForm(this);
    private boolean initial=true;
    private String hint="";

    static View preview(Context ctx,Usage state,int widthDp) {
        Dashboard view=new Dashboard(new ContextThemeWrapper(ctx,R.style.Theme),null,widthDp);
        view.render(state,false,"");
        return view;
    }
    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().setDecorFitsSystemWindows(false);
        dashboard=new Dashboard(this,this,getResources().getConfiguration().screenWidthDp);
        dashboard.setOnApplyWindowInsetsListener((v,i)->{
            Insets in=i.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout()|WindowInsets.Type.ime());
            v.setPadding(in.left,in.top,in.right,in.bottom);
            return i;
        });
        setContentView(dashboard);
        SyncJob.schedule(this);
    }
    @Override protected void onResume() {
        super.onResume();
        SignIn.screen=this;
        SyncJob.listeners.add(listener);
        render(initial);
        initial=false;
        if(SignIn.active!=null) SignIn.active.resume();
        else if(!SyncJob.busy&&!claude.active&&new Usage(this).due()) {
            SyncJob.fetch(this);
        }
    }
    @Override protected void onPause() {
        if(SignIn.screen==this) SignIn.screen=null;
        ui.removeCallbacks(clock);
        SyncJob.listeners.remove(listener);
        super.onPause();
    }

    void render(boolean animate) {
        if(isDestroyed())return;
        Usage state=new Usage(this);
        dashboard.render(state,animate,hint);
        ui.removeCallbacks(clock);
        if(SignIn.screen==this&&SignIn.active==null&&!state.loading) {
            long next=Math.min(state.now+60,state.nextChange());
            ui.postDelayed(clock,Math.max(1,next*1000-System.currentTimeMillis()));
        }
    }
    @Override protected void onActivityResult(int request,int result,Intent data) {
        super.onActivityResult(request,result,data);
        if(request==ClaudeForm.FILE) claude.result(result,data);
    }
    void choose() {
        if(SignIn.active!=null) return;
        Usage current=new Usage(this);
        DisplaySettings options=new DisplaySettings(this,current);
        AlertDialog dialog=new AlertDialog.Builder(this)
            .setTitle("표시 설정").setView(options)
            .setNegativeButton("취소",null).setPositiveButton("적용",null).create();
        dialog.show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
            int next=options.mask();
            if(next==0) {toast("한 개 이상 선택하세요.");return;}
            boolean barcode=options.barcode();
            dialog.dismiss();
            boolean changedServices=next!=current.mask;
            if(!changedServices&&barcode==current.barcode) return;
            Usage.prefs(this).edit().putInt("visible",next).putBoolean(Usage.BARCODE,barcode).apply();
            if(changedServices) {
                SignIn.message="";
                SyncJob.schedule(this);
            }
            // 모양만 바꾼 경우에는 계정을 다시 조회하거나 예약을 바꾸지 않는다.
            SyncJob.show(this);
            if(changedServices&&!SyncJob.busy&&new Usage(this).due()) SyncJob.fetch(this);
        });
    }
    void toast(String message) {Toast.makeText(this,message,Toast.LENGTH_LONG).show();}
    void account(int i) {
        if(i==Usage.CLAUDE) {claude.show();return;}
        if(SyncJob.busy) return;
        new AlertDialog.Builder(this).setTitle(Usage.TITLES[i])
            .setItems(new String[]{"다시 로그인","이 기기에서 연결 해제"},(dialog,item)->{
                if(item==0) SignIn.start(this,i);
                else new AlertDialog.Builder(this).setTitle("연결을 해제할까요?")
                    .setMessage("Orbit에 저장된 "+Usage.TITLES[i]+" 로그인 정보와 한도 기록을 이 기기에서 삭제합니다.")
                    .setNegativeButton("취소",null).setPositiveButton("연결 해제",(d,n)->forget(i)).show();
            }).show();
    }
    void forget(int i) {
        if(SyncJob.busy||SignIn.active!=null)return;
        File root=NativeCli.home(this,i==0?"codex":"agy");
        try {
            if(root.exists()) try(java.util.stream.Stream<java.nio.file.Path> paths=Files.walk(root.toPath())) {
                for(java.nio.file.Path path:(Iterable<java.nio.file.Path>)paths.sorted(Comparator.reverseOrder())::iterator) Files.delete(path);
            }
            Usage.prefs(this).edit().remove(Usage.KEYS[i]).remove("auth"+i).remove("fail"+i).apply();
            SyncJob.schedule(this);
            SyncJob.show(this);
        } catch(Exception e) {Toast.makeText(this,"연결을 해제하지 못했습니다.",Toast.LENGTH_LONG).show();}
    }
    void pin() {
        AppWidgetManager m=AppWidgetManager.getInstance(this);
        boolean sent=false;
        try {
            if(m.isRequestPinAppWidgetSupported()) {
                Bundle options=new Bundle();
                options.putParcelable(AppWidgetManager.EXTRA_APPWIDGET_PREVIEW,
                    OrbitWidget.layout(this,new Usage(this),330,176,400000));
                sent=m.requestPinAppWidget(new ComponentName(this,OrbitWidget.class),options,null);
            }
        } catch(RuntimeException ignored) {}
        if(!sent) {
            hint="홈 화면의 빈 곳을 길게 누른 뒤 위젯에서 Orbit을 선택하세요.";
            render(false);
        }
    }
}
