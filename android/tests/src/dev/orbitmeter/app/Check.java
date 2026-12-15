package dev.orbitmeter.app;

import android.app.Activity;
import android.app.Instrumentation;
import android.appwidget.AppWidgetManager;
import android.content.ComponentName;
import android.content.Context;
import android.net.Uri;
import android.os.Bundle;

import org.json.JSONObject;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** 기기에서 실행하는 독립 검사. 인증 코드 입력, 원본 응답 출력, 로그인 완료는 하지 않는다. */
public final class Check extends Instrumentation {
    private String mode;
    private final StringBuilder report = new StringBuilder("\n");
    private boolean passed = true;

    @Override public void onCreate(Bundle options) {
        super.onCreate(options);
        mode = options == null ? "smoke" : options.getString("mode", "smoke");
        start();
    }

    @Override public void onStart() {
        Context context = getTargetContext();
        switch (mode) {
            case "connection":
                check("저장 상태", () -> status(context));
                check("Android 인증 서버 HTTPS", () -> Connectivity.https(false, report));
                check("Orbit 경유 인증 서버 HTTPS", () -> Connectivity.https(true, report));
                check("공식 앱 서버 인증 요청", () -> timed(() -> { Connectivity.check(context, report); return true; }, 32));
                break;
            case "status":
                check("저장 상태", () -> status(context));
                break;
            case "render":
                check("렌더링", () -> RenderTest.run(this));
                break;
            case "quota":
            case "smoke":
                check("Codex 모의 응답", Check::codexData);
                check("Gemini 모의 응답", Check::geminiData);
                check("Claude Code 파일·직접 입력·만료", Check::claude);
                check("표시 항목·갱신 대상", Check::selection);
                check("잔여량 경계·반올림", Check::boundaries);
                check("잔여량 표시·만료·오류", Check::usage);
                check("초기화 남은 시간·접근성·분 단위 갱신", Check::countdown);
                if ("quota".equals(mode)) break;
                for (String name : new String[]{"codex", "agy"}) {
                    report.append(name).append(" 버전 ").append(version(context, name)).append('\n');
                }
                check("Codex 공식 로그인 · 로컬 콜백", () -> {
                    if (new Usage(context).services[0].connected) {
                        report.append("이미 연결되어 로그인 생략\n");
                    } else {
                        codexLogin(context);
                    }
                });
                check("Gemini 공식 로그인 · 코드 입력", () -> {
                    if (new Usage(context).services[1].connected) {
                        report.append("이미 연결되어 로그인 생략\n");
                    } else {
                        geminiLogin(context);
                    }
                });
                break;
            default:
                passed = false;
                report.append("알 수 없는 검사 모드\n");
        }
        Bundle result = new Bundle();
        result.putString("stream", report.toString());
        finish(passed ? Activity.RESULT_OK : Activity.RESULT_CANCELED, result);
    }

    private interface Case { void run() throws Exception; }

    private void check(String label, Case test) {
        try {
            test.run();
            report.append(label).append(" 통과\n");
        } catch (Throwable error) {
            passed = false;
            // 예외 본문, 스택, CLI 출력에는 인증 정보가 섞일 수 있다.
            report.append(label).append(" 실패 ").append(error.getClass().getSimpleName()).append('\n');
        }
    }

    private static void require(boolean ok) {
        if (!ok) throw new AssertionError();
    }

    private static <T> T timed(Callable<T> task, int seconds) throws Exception {
        FutureTask<T> future = new FutureTask<>(task);
        Thread worker = new Thread(future, "Orbit-Check");
        worker.setDaemon(true);
        worker.start();
        try {
            return future.get(seconds, TimeUnit.SECONDS);
        } finally {
            future.cancel(true);
        }
    }

    private static void terminate(Process p) {
        if (p.isAlive()) p.destroyForcibly();
        try { p.waitFor(2, TimeUnit.SECONDS); }
        catch (InterruptedException e) { Thread.currentThread().interrupt(); }
    }

    private static String version(Context context, String name) {
        try {
            Process process = NativeCli.start(context, name, "--version");
            try {
                if (!process.waitFor(5, TimeUnit.SECONDS) || process.exitValue() != 0) return "미지원";
                byte[] bytes = new byte[512];
                try (InputStream input = process.getInputStream()) {
                    int n = input.read(bytes);
                    if (n > 0) {
                        Matcher version = Pattern.compile("\\b[0-9]{1,4}\\.[0-9]{1,4}\\.[0-9]{1,4}\\b")
                                .matcher(new String(bytes, 0, n, StandardCharsets.UTF_8));
                        if (version.find()) return version.group();
                    }
                }
            } finally {
                terminate(process);
            }
        } catch (Exception ignored) { /* 버전 옵션 없이도 실제 진입은 검사한다. */ }
        return "확인 불가";
    }

    private static void codexLogin(Context context) throws Exception {
        AtomicBoolean valid = new AtomicBoolean();
        timed(() -> {
            try {
                Codex.login(context, url -> {
                    Uri uri = Uri.parse(url);
                    String redirect = uri.getQueryParameter("redirect_uri");
                    Uri callback = redirect == null ? Uri.EMPTY : Uri.parse(redirect);
                    valid.set("https".equals(uri.getScheme()) && uri.getUserInfo() == null
                            && ("auth.openai.com".equals(uri.getHost()) || "chatgpt.com".equals(uri.getHost()))
                            && ("localhost".equals(callback.getHost()) || "127.0.0.1".equals(callback.getHost())));
                    // 주소 검증 후 로그인 대기를 중단한다. 브라우저는 열지 않는다.
                    throw new IllegalStateException();
                });
            } catch (IOException expected) {
                if (!valid.get()) throw expected;
            }
            return null;
        }, 18);
        require(valid.get());
    }

    private static final Pattern GOOGLE = Pattern.compile("https://(?:accounts\\.google\\.com|antigravity\\.google|antigravity\\.google\\.com)/[^\\s]+");
    private static final Pattern CODE = Pattern.compile("(?i)(?:enter|paste|input|provide)[^\\r\\n]{0,100}(?:code|token)|(?:auth(?:orization)?|verification) code\\s*:");

    private static void geminiLogin(Context context) throws Exception {
        Process process = Gemini.login(context);
        try {
            boolean valid = timed(() -> {
                // 안내 문구 끝에는 줄바꿈이 없을 수 있다. 입력은 일절 전송하지 않는다.
                InputStreamReader input = new InputStreamReader(process.getInputStream(), StandardCharsets.UTF_8);
                StringBuilder text = new StringBuilder();
                char[] part = new char[1024];
                while (text.length() < 65536) {
                    int read = input.read(part);
                    if (read < 0) break;
                    text.append(part, 0, read);
                    Matcher url = GOOGLE.matcher(text);
                    if (url.find() && CODE.matcher(text).find(url.end())) return true;
                }
                return false;
            }, 15);
            require(valid);
        } finally {
            terminate(process);
        }
    }

    private static JSONObject codexData() throws Exception {
        JSONObject source = new JSONObject("{'rateLimitsByLimitId':{'codex':{'limitId':'codex',"
                + "'primary':null,'secondary':{'usedPercent':2,'windowDurationMins':10080,'resetsAt':9000}}}}");
        JSONObject data = Codex.parse(source, 1000);
        require(data.getJSONArray("windows").length() == 1);
        JSONObject weekly = data.getJSONArray("windows").getJSONObject(0);
        require("주간".equals(weekly.getString("label")) && weekly.getInt("used") == 2
                && weekly.getLong("reset") == 9000);
        try {
            Codex.parse(new JSONObject("{'rateLimits':{'primary':{'usedPercent':101}}}"), 1000);
            throw new AssertionError();
        } catch (IOException expected) { /* 범위 밖의 사용률은 표시하지 않는다. */ }
        return data;
    }

    private static JSONObject geminiData() throws Exception {
        JSONObject source = new JSONObject("{'status':'SUCCESS','command':{'data':{'groups':["
                + "{'name':'Claude and GPT models','buckets':[{'window':'5h','remaining_fraction':0}]},"
                + "{'name':'Gemini Models','buckets':[{'window':'5h','remaining_fraction':0.875,"
                + "'reset_time':'1970-01-01T01:00:00Z'},{'window':'weekly','remaining_fraction':1}]}]}}}");
        JSONObject data = Gemini.parse(source, 1001);
        require(data.getJSONArray("windows").length() == 2);
        JSONObject hourly = data.getJSONArray("windows").getJSONObject(0);
        require("5시간".equals(hourly.getString("label")) && hourly.getDouble("used") == 12.5
                && hourly.getLong("reset") == 3600);
        require(data.getJSONArray("windows").getJSONObject(1).getDouble("used") == 0);
        try {
            Gemini.parse(source.put("status", "ERROR"), 1001);
            throw new AssertionError();
        } catch (IOException expected) { /* 오류를 사용량 0으로 처리하지 않는다. */ }
        return data;
    }

    private static void claude() throws Exception {
        JSONObject source=new JSONObject("{'as_of':1000,'rate_limits':{"
                + "'five_hour':{'used_percentage':12.5,'resets_at':3600},"
                + "'seven_day':{'used_percentage':100,'resets_at':605800}},"
                + "'session_id':'private','workspace':{'name':'example'}}");
        JSONObject saved=Claude.parse(source,1100);
        require(saved.length()==2 && saved.getLong("asOf")==1000 && !saved.toString().contains("private"));
        Usage.Service s=new Usage.Service(2,saved,false,1100,true);
        require("88%".equals(s.windows.get(0).percent())&&"0%".equals(s.windows.get(1).percent()));
        require("41분 뒤 초기화".equals(s.windows.get(0).countdown(1100)));
        require(Claude.parse(source,3600).getJSONArray("windows").length()==1);
        for(long time:new long[]{699,605800}) {
            try {Claude.parse(source,time);throw new AssertionError();}
            catch(IOException expected) { /* 미래 또는 만료된 데이터 */ }
        }
        JSONObject limits=source.getJSONObject("rate_limits");
        limits.remove("seven_day");
        require(Claude.parse(source,1000).getJSONArray("windows").length()==1);
        JSONObject item=limits.getJSONObject("five_hour");
        for(Object bad:new Object[]{-1,100.1,"80",false,JSONObject.NULL}) {
            item.put("used_percentage",bad);
            try {Claude.parse(source,1000);throw new AssertionError();}
            catch(IOException expected) { /* 잘못된 사용률 */ }
        }
        item.put("used_percentage",0);
        for(Object bad:new Object[]{0,1000,19301,1700000000000L,"1234",JSONObject.NULL}) {
            item.put("resets_at",bad);
            try {Claude.parse(source,1000);throw new AssertionError();}
            catch(IOException expected) { /* 잘못된 초기화 시각 */ }
        }
        JSONObject manual=Claude.manual(1000,new Double[]{null,2.0},new long[]{0,605800});
        Usage.Service only=new Usage.Service(2,manual,false,1000,true);
        require(only.manual && only.windows.size()==1 && "98%".equals(only.windows.get(0).percent()));
        for(long t:new long[]{1000,19001}) {
            try {Claude.manual(1000,new Double[]{2.0,null},new long[]{t,0});throw new AssertionError();}
            catch(IOException expected) { /* 수동 입력 범위 */ }
        }
    }

    private static void selection() throws Exception {
        JSONObject manual=Claude.manual(1000,new Double[]{0.0,null},new long[]{1030,0});
        JSONObject[] data={codexData(),geminiData(),manual};
        require(Usage.normalize(0)==3 && Usage.normalize(12)==4);
        Usage two=new Usage(1002,data,false,3);
        require(two.nextChange()==1021 && two.fresh() && two.canRefresh());
        Usage solo=new Usage(1002,data,false,4);
        require(solo.stamp()==1000 && !solo.canRefresh() && !solo.due() && solo.nextChange()==1030);
        require(solo.description().contains("Claude Code") && !solo.description().contains("Codex"));
        require(!new Usage(1030,data,false,4).description().contains("%"));
        Usage gemini=new Usage(1002,data,false,2);
        require(gemini.stamp()==1001 && gemini.visible.length==1 && gemini.fresh());
        Usage none=new Usage(1002,new JSONObject[3],false,7);
        require(!none.canRefresh() && !none.due() && none.stamp()==0 && none.nextChange()==Long.MAX_VALUE);
    }

    private static void boundaries() throws Exception {
        double[] used = {0, 0.5, 1, 3, 37, 64, 99, 99.1, 100};
        String[] text = {"100%", ">99%", "99%", "97%", "63%", "36%", "1%", "<1%", "0%"};
        for (int i = 0; i < used.length; i++) {
            Usage.Window w = new Usage.Window("주간", used[i], 0);
            require(w.remaining() == 100 - used[i] && text[i].equals(w.percent()));
        }

        // 실제 저장과 같은 JSON 왕복을 거쳐 Gemini 잔여 비율과 표시를 함께 확인한다.
        JSONObject source = new JSONObject("{'status':'SUCCESS','command':{'data':{'groups':["
                + "{'name':'Gemini Models','buckets':[{'window':'5h'}]}]}}}");
        JSONObject bucket = source.getJSONObject("command").getJSONObject("data")
                .getJSONArray("groups").getJSONObject(0).getJSONArray("buckets").getJSONObject(0);
        double[] fractions = {0, 0.00001, 0.005, 0.01, 0.145, 0.64, 0.99, 0.995, 0.99999, 1};
        String[] labels = {"0%", "<1%", "<1%", "1%", "15%", "64%", "99%", ">99%", ">99%", "100%"};
        for (int i = 0; i < fractions.length; i++) {
            bucket.put("remaining_fraction", fractions[i]);
            JSONObject saved = new JSONObject(Gemini.parse(source, 1000).toString());
            Usage.Window w = new Usage.Service(1, saved, false, 1000, true).windows.get(0);
            require(Math.abs(w.remaining() - fractions[i] * 100) < 1e-10 && labels[i].equals(w.percent()));
        }
        for (Object value : new Object[]{-0.01, 1.01, "0", JSONObject.NULL}) {
            bucket.put("remaining_fraction", value);
            try {
                Gemini.parse(source, 1000);
                throw new AssertionError();
            } catch (IOException expected) { /* 잘못된 응답을 잔여량으로 표시하지 않는다. */ }
        }
    }

    private static void usage() throws Exception {
        JSONObject codex = codexData(), gemini = geminiData();
        Usage current = new Usage(1002, codex, gemini, false);
        require(current.fresh() && current.stamp() == 1000);
        require(current.services[0].windows.get(0).remaining() == 98);
        require(current.services[1].windows.get(0).remaining() == 87.5);
        require(current.services[1].windows.get(1).remaining() == 100);
        String description = current.description();
        require(description.startsWith("AI 잔여량") && description.contains("Codex, 주간 98% 남음")
                && description.contains("Gemini, 5시간 88% 남음") && description.contains("주간 100% 남음"));
        Usage expired = new Usage(3600, codex, gemini, false);
        require(expired.services[1].expired && expired.services[1].windows.size() == 1 && !expired.fresh());
        require(!expired.description().contains("5시간") && expired.description().contains("주간 100% 남음"));
        Usage allExpired = new Usage(9000, codex, gemini, false);
        require(allExpired.services[0].windows.isEmpty() && !allExpired.services[0].description().contains("%"));
        Usage.Service failed = new Usage.Service(0, codex, true, 1002, true);
        current.visible[0] = failed;
        require(current.status().startsWith("저장값") && failed.description().contains("98% 남음"));
        Usage.Service missing = new Usage.Service(0, new JSONObject(), true, 1002, true);
        require(missing.windows.isEmpty() && !missing.description().contains("%"));
        Usage.Service offline = new Usage.Service(1, new JSONObject(), false, 1002, false);
        require(!offline.connected && offline.windows.isEmpty() && !offline.empty().isEmpty());
    }

    private static void countdown() throws Exception {
        final long now = 1002;
        final long minute = 60, hour = 60 * minute, day = 24 * hour;
        long[] resets = {
                now + 6 * day + 18 * hour + 32 * minute, now + day, now + day - 1,
                now + 4 * hour + 8 * minute, now + 2 * hour, now + hour - 1,
                now + minute, now + 59, now + 1, now, now - 1, 0, -1
        };
        String[] expected = {
                "6일 18시간 뒤 초기화", "1일 뒤 초기화", "23시간 59분 뒤 초기화",
                "4시간 8분 뒤 초기화", "2시간 뒤 초기화", "59분 뒤 초기화",
                "1분 뒤 초기화", "곧 초기화", "곧 초기화", "초기화됨", "초기화됨",
                "초기화 시간 미제공", "초기화 시간 미제공"
        };
        for (int i = 0; i < resets.length; i++) {
            Usage.Window window = new Usage.Window("주간", 2, resets[i]);
            require(expected[i].equals(window.countdown(now)));
            long change=window.nextChange(now);
            if(resets[i]<=now) require(change==Long.MAX_VALUE);
            else {
                require(change>now && change<=resets[i]);
                require(expected[i].equals(window.countdown(change-1)));
                require(!expected[i].equals(window.countdown(change)));
            }
        }

        // 동일한 응답을 다시 읽어도 조회 시각이 아닌 화면을 그리는 시점부터 계산해야 한다.
        JSONObject codex = codexData(), gemini = geminiData();
        Usage current = new Usage(now, codex, gemini, false);
        Usage later = new Usage(now + minute, codex, gemini, false);
        require(current.nextChange()==now+19);
        require(current.services[0].description().contains("2시간 13분 뒤 초기화"));
        require(current.services[1].description().contains("43분 뒤 초기화"));
        require(current.services[1].description().contains("초기화 시간 미제공"));
        require(later.services[0].description().contains("2시간 12분 뒤 초기화"));
        require(later.services[1].description().contains("42분 뒤 초기화"));
        for (Usage state : new Usage[]{current, later}) {
            for (Usage.Service service : state.services) {
                for (Usage.Window window : service.windows) {
                    require(state.description().contains(window.countdown(state.now)));
                    if (window.reset > 0) {
                        require(!state.description().contains(Usage.format(window.reset, "M/d HH:mm")));
                    }
                }
            }
        }
    }

    private void status(Context context) {
        Usage saved = new Usage(context);
        for (Usage.Service service : saved.services) {
            report.append(Usage.TITLES[service.index]).append(" 연결=").append(service.connected)
                    .append(" 조회 기록=").append(service.asOf > 0).append(" 실패=").append(service.failed)
                    .append(" 만료=").append(service.expired).append('\n');
            report.append("표시=").append((saved.mask & (1 << service.index)) != 0)
                    .append(" 유효 구간 수=").append(service.windows.size()).append('\n');
        }
        ComponentName provider = new ComponentName(context, OrbitWidget.class);
        int widgets = AppWidgetManager.getInstance(context).getAppWidgetIds(provider).length;
        report.append("등록 위젯=").append(widgets).append('\n');
    }
}
