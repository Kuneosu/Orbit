package dev.orbitmeter.app;

import android.content.Context;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

final class Gemini {
    private static final int MAX_RESPONSE_BYTES = 256 * 1024;

    private Gemini() {}

    // 대화형 로그인 수명과 인증 코드 입력은 호출 화면에서 관리한다.
    static Process login(Context c) throws IOException {
        return NativeCli.start(c, "agy", "login", "--no-browser");
    }

    static JSONObject read(Context c) throws IOException {
        try {
            // 위젯의 백그라운드 갱신 중에 로그인 요청이 열리지 않게 한다.
            run(NativeCli.start(c, "agy", "login", "--status"), 8, false);
            String raw = run(NativeCli.start(c, "agy", "usage", "--json"), 22, true);
            return parse(new JSONObject(raw), Instant.now().getEpochSecond());
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new IOException();
        } catch (Exception ignored) {
            // CLI 출력과 파싱 예외에는 계정 정보가 포함될 수 있다.
            throw new IOException();
        }
    }

    private static String run(Process process, int seconds, boolean capture) throws Exception {
        try {
            process.getOutputStream().close();
            // 두 파이프가 가득 차서 CLI가 대기하지 않도록 동시에 소비한다.
            FutureTask<String> output = drain(process.getInputStream(), capture);
            drain(process.getErrorStream(), false);
            if (!process.waitFor(seconds, TimeUnit.SECONDS) || process.exitValue() != 0) {
                throw new IOException();
            }
            return output.get(1, TimeUnit.SECONDS);
        } finally {
            if (process.isAlive()) process.destroyForcibly();
        }
    }

    private static FutureTask<String> drain(InputStream stream, boolean capture) {
        FutureTask<String> task = new FutureTask<>(() -> {
            try (InputStream input = stream) {
                ByteArrayOutputStream bytes = new ByteArrayOutputStream();
                byte[] buffer = new byte[4096];
                int count;
                while ((count = input.read(buffer)) != -1) {
                    if (!capture) continue;
                    if (bytes.size() + count > MAX_RESPONSE_BYTES) throw new IOException();
                    bytes.write(buffer, 0, count);
                }
                return bytes.toString(StandardCharsets.UTF_8.name());
            }
        });
        Thread reader = new Thread(task, "Orbit-AGY");
        reader.setDaemon(true);
        reader.start();
        return task;
    }

    static JSONObject parse(JSONObject document, long asOf) throws JSONException, IOException {
        if (!"SUCCESS".equals(document.optString("status"))) throw new IOException();
        JSONArray groups = document.getJSONObject("command").getJSONObject("data")
                .getJSONArray("groups");
        JSONArray buckets = null;
        for (int i = 0; i < groups.length(); i++) {
            JSONObject group = groups.optJSONObject(i);
            if (group == null) continue;
            String name = group.optString("name").trim();
            if ("Gemini Models".equalsIgnoreCase(name) || "Gemini".equalsIgnoreCase(name)) {
                if (buckets != null) throw new IOException();
                buckets = group.getJSONArray("buckets");
            }
        }
        if (buckets == null) throw new IOException();
        JSONArray windows = new JSONArray();
        addWindow(windows, buckets, "5h", "5시간");
        addWindow(windows, buckets, "weekly", "주간");
        if (windows.length() == 0) throw new IOException();
        return new JSONObject().put("name", "Gemini").put("source", "Antigravity")
                .put("asOf", asOf).put("windows", windows)
                .put("note", windows.length() == 2 ? "" : "한도 일부만 조회됐습니다.");
    }

    private static void addWindow(JSONArray windows, JSONArray buckets, String key, String label)
            throws JSONException {
        JSONObject match = null;
        for (int i = 0; i < buckets.length(); i++) {
            JSONObject item = buckets.optJSONObject(i);
            if (item == null || !key.equals(item.optString("window"))) continue;
            if (match != null) return;
            match = item;
        }
        if (match == null || !(match.opt("remaining_fraction") instanceof Number)) return;
        double remaining = match.optDouble("remaining_fraction");
        if (!(remaining >= 0 && remaining <= 1)) return;
        long reset = 0;
        try {
            reset = Math.max(0L, Instant.parse(match.optString("reset_time")).getEpochSecond());
        } catch (DateTimeParseException ignored) {
            // 초기화 시각이 없어도 유효한 잔여량은 표시한다.
        }
        // 원본 비율을 십진수로 계산해 반올림 경계를 보존하고, 저장 전에는 반올림하지 않는다.
        double used = BigDecimal.ONE.subtract(BigDecimal.valueOf(remaining)).movePointRight(2).doubleValue();
        if (remaining > 0 && used == 100) used = Math.nextDown(100.0);
        windows.put(new JSONObject().put("label", label)
                .put("used", used).put("reset", reset));
    }
}
