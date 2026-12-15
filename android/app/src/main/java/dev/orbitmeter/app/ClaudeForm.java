package dev.orbitmeter.app;

import android.app.*;
import android.content.*;
import android.graphics.Typeface;
import android.net.Uri;
import android.text.*;
import android.view.*;
import android.widget.*;
import org.json.JSONObject;
import static android.view.ViewGroup.LayoutParams.*;

/** Claude 계정에 접근하지 않고 사용자가 선택한 한도 정보만 등록한다. */
final class ClaudeForm {
    static final int FILE=430;
    private final MainActivity a;
    boolean active;
    ClaudeForm(MainActivity activity) {a=activity;}
    private int dp(int n) {return Math.round(n*a.getResources().getDisplayMetrics().density);}

    void show() {
        if(active||SignIn.active!=null) return;
        if(SyncJob.busy) {a.toast("새로고침 후 다시 시도하세요.");return;}
        boolean saved=Usage.prefs(a).getBoolean("auth2",false);
        String[] options=saved?new String[]{"기록 직접 수정","상태줄 파일 연결","Claude 사용량 열기 ↗","등록 해제"}:
                new String[]{"직접 입력","상태줄 파일 연결","Claude 사용량 열기 ↗"};
        new AlertDialog.Builder(a).setTitle("Claude Code").setItems(options,(dialog,i)->{
            if(i==0) manual();
            else if(i==1) file();
            else if(i==2) usage();
            else forget();
        }).setNegativeButton("닫기",null).show();
    }

    private void usage() {
        try {a.startActivity(new Intent(Intent.ACTION_VIEW,Uri.parse("https://claude.ai/settings/usage")));}
        catch(ActivityNotFoundException e) {a.toast("브라우저에서 Claude 설정의 사용량을 확인하세요.");}
    }
    private void forget() {
        new AlertDialog.Builder(a).setTitle("Claude Code 등록을 해제할까요?")
            .setMessage("Orbit에 저장한 잔여량과 파일 읽기 권한을 지웁니다. 원본 파일은 유지됩니다.")
            .setNegativeButton("취소",null).setPositiveButton("등록 해제",(d,w)->{
                if(SyncJob.busy) {a.toast("새로고침 후 다시 시도하세요.");return;}
                SharedPreferences p=Usage.prefs(a);
                String old=p.getString(Claude.DOCUMENT,null);
                p.edit().remove("auth2").remove("fail2").remove("claude").remove(Claude.DOCUMENT).apply();
                Claude.release(a,old);
                SyncJob.schedule(a);
                SyncJob.show(a);
            }).show();
    }
    private void file() {
        new AlertDialog.Builder(a).setTitle("상태줄 파일 연결")
            .setMessage("Claude Code의 상태줄 도구로 만든 orbit-claude.json을 선택하세요. 파일이 바뀌면 다음 갱신 때 반영합니다.\n\n인증 파일은 선택하지 마세요. 파일을 연결하면 기존 입력값을 대체합니다.")
            .setNegativeButton("취소",null).setPositiveButton("파일 선택",(d,w)->{
                Intent pick=new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                    .setType("*/*").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION|Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
                active=true;
                try {a.startActivityForResult(pick,FILE);}
                catch(ActivityNotFoundException e) {active=false;a.toast("파일 선택기를 열 수 없습니다.");}
            }).show();
    }
    void result(int result,Intent intent) {
        active=false;
        if(result!=Activity.RESULT_OK||intent==null||intent.getData()==null)return;
        Uri file=intent.getData();
        if(!"content".equals(file.getScheme()) || (intent.getFlags()&Intent.FLAG_GRANT_READ_URI_PERMISSION)==0) {
            a.toast("읽기 권한이 있는 파일을 선택하세요.");
            return;
        }
        active=true;
        Context app=a.getApplicationContext();
        new Thread(()->{
            JSONObject value;
            try {value=Claude.read(app,file);}
            catch(Exception e) {value=null;}
            final JSONObject data=value;
            a.runOnUiThread(()->{
                active=false;
                if(a.isDestroyed()||a.isFinishing())return;
                if(data==null) {a.toast("유효한 한도가 없습니다. 최신 상태줄 JSON을 선택하세요.");return;}
                if(SyncJob.busy || SignIn.active!=null) {a.toast("갱신 후 다시 연결하세요.");return;}
                try {app.getContentResolver().takePersistableUriPermission(file,Intent.FLAG_GRANT_READ_URI_PERMISSION);}
                catch(SecurityException e) {a.toast("지속적으로 읽을 수 있는 파일을 선택하세요.");return;}
                Claude.save(app,data,file);
                a.toast("Claude Code 한도 파일을 연결했습니다.");
            });
        },"Orbit-Document").start();
    }

    private TextView label(String text,boolean heading) {
        TextView t=new TextView(a);
        t.setText(text);t.setTextSize(heading?16:14);t.setTextColor(heading?Ink.BLACK:Ink.SECOND);
        t.setPadding(0,dp(heading?14:4),0,dp(4));
        if(heading) t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }

    private EditText field(LinearLayout row,String name,String hint,boolean decimal,float weight) {
        EditText box=new EditText(a);
        box.setTextSize(16);box.setHint(hint);box.setGravity(Gravity.CENTER);
        box.setContentDescription(name);box.setSingleLine();box.setSaveEnabled(false);
        box.setInputType(InputType.TYPE_CLASS_NUMBER|(decimal?InputType.TYPE_NUMBER_FLAG_DECIMAL:0));
        box.setFilters(new InputFilter[]{new InputFilter.LengthFilter(decimal?6:2)});
        row.addView(box,new LinearLayout.LayoutParams(0,dp(50),weight));
        return box;
    }
    private static int amount(EditText box) {
        if(box==null||box.length()==0) return 0;
        return Integer.parseInt(box.getText().toString());
    }
    private void manual() {
        active=true;
        ScrollView scroll=new ScrollView(a);
        LinearLayout body=new LinearLayout(a);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(dp(22),dp(6),dp(22),dp(8));
        scroll.addView(body,MATCH_PARENT,WRAP_CONTENT);
        body.addView(label("Claude의 사용률과 초기화까지 남은 시간을 입력하세요. 위젯에는 남은 비율이 표시됩니다.",false));
        Button site=new Button(a);
        site.setText("Claude 사용량 열기 ↗");
        site.setAllCaps(false);site.setOnClickListener(v->usage());
        body.addView(site,MATCH_PARENT,WRAP_CONTENT);
        EditText[][] boxes=new EditText[2][4];
        for(int i=0;i<2;i++) {
            String period=Claude.LABELS[i];
            body.addView(label(period+" 한도",true));
            LinearLayout row=new LinearLayout(a);
            boxes[i][0]=field(row,period+" 사용률","사용 %",true,1.55f);
            if(i==1) boxes[i][1]=field(row,period+" 남은 일","일",false,1);
            boxes[i][2]=field(row,period+" 남은 시간","시간",false,1);
            boxes[i][3]=field(row,period+" 남은 분","분",false,1);
            body.addView(row,MATCH_PARENT,WRAP_CONTENT);
        }
        boolean replacing=Usage.prefs(a).getBoolean("auth2",false);
        body.addView(label(replacing?"저장하면 입력한 구간만 남고 파일 연결은 해제됩니다.":"한 구간만 입력해도 됩니다. 입력한 사용률은 직접 수정할 때 바뀝니다.",false));
        TextView error=label("",false);
        error.setVisibility(View.GONE);
        error.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        body.addView(error);
        AlertDialog dialog=new AlertDialog.Builder(a).setTitle("Claude Code · 직접 입력").setView(scroll)
                .setNegativeButton("취소",null).setPositiveButton("저장",null).create();
        dialog.setOnDismissListener(d->active=false);
        dialog.show();
        dialog.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
            if(SyncJob.busy) {a.toast("새로고침 후 다시 저장하세요.");return;}
            Double[] used=new Double[2];long[] reset=new long[2];
            long now=Usage.time();
            String message="한 구간 이상의 사용률과 남은 시간을 입력하세요.";
            try {
                for(int i=0;i<2;i++) {
                    EditText[] row=boxes[i];
                    String percent=row[0].getText().toString().trim();
                    int day=amount(row[1]),hour=amount(row[2]),minute=amount(row[3]);
                    if(percent.isEmpty()&&day==0&&hour==0&&minute==0) continue;
                    message=Claude.LABELS[i]+" 사용률은 0~100 사이로 입력하세요.";
                    double value=Double.parseDouble(percent.replace(',','.'));
                    if(!(value>=0&&value<=100)) throw new IllegalArgumentException();
                    used[i]=value;
                    long duration=day*86400L+hour*3600L+minute*60L;
                    message=Claude.LABELS[i]+" 초기화까지 1분~"+(i==0?"5시간":"7일")+" 이내로 입력하세요.";
                    if(duration==0||duration>Claude.PERIODS[i]||hour>23||minute>59) throw new IllegalArgumentException();
                    reset[i]=now+duration;
                }
                JSONObject data=Claude.manual(now,used,reset);
                Claude.save(a,data,null);
                dialog.dismiss();
            } catch(Exception invalid) {
                error.setText(message);error.setVisibility(View.VISIBLE);
                scroll.post(()->scroll.fullScroll(View.FOCUS_DOWN));
            }
        });
    }
}
