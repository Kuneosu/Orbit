package dev.orbitmeter.app;

import android.content.Context;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

final class Codex {
    private Codex() {}

    static JSONObject read(Context c) throws Exception {
        return run(c, null, 20);
    }

    static void login(Context c, Consumer<String> onUrl) throws Exception {
        if (onUrl == null) throw new IOException();
        run(c, onUrl, 180);
    }

    private static JSONObject run(Context c, Consumer<String> onUrl, int seconds) throws IOException {
        try {
            if (Thread.currentThread().isInterrupted()) throw new InterruptedException();
            Process process = NativeCli.start(c, "codex", "--listen", "stdio://");
            FutureTask<JSONObject> request = new FutureTask<>(() -> exchange(process, onUrl));
            try {
                // 로그는 저장하지 않고 파이프가 막히지 않도록 비운다.
                startThread(() -> {
                    try (InputStream stream = process.getErrorStream()) {
                        byte[] buffer = new byte[4096];
                        while (stream.read(buffer) != -1) { /* 폐기 */ }
                    } catch (IOException ignored) { /* 프로세스 종료 */ }
                });
                startThread(request);
                return request.get(seconds, TimeUnit.SECONDS);
            } finally {
                request.cancel(true);
                if (process.isAlive()) process.destroyForcibly();
            }
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new IOException();
        } catch (Exception ignored) {
            // 원본 응답이나 로그인 URL이 예외 메시지로 전달되지 않게 한다.
            throw new IOException();
        }
    }

    private static void startThread(Runnable task) {
        Thread thread = new Thread(task, "Orbit-Codex");
        thread.setDaemon(true);
        thread.start();
    }

    private static JSONObject exchange(Process process, Consumer<String> onUrl) throws Exception {
        try (BufferedReader in = new BufferedReader(new InputStreamReader(
                     process.getInputStream(), StandardCharsets.UTF_8));
             BufferedWriter out = new BufferedWriter(new OutputStreamWriter(
                     process.getOutputStream(), StandardCharsets.UTF_8))) {
            JSONObject client = new JSONObject().put("name", "orbit_usage")
                    .put("title", "Orbit").put("version", "1.0.0");
            send(out, 1, "initialize", new JSONObject().put("clientInfo", client));
            result(in, 1);
            send(out, 0, "initialized", new JSONObject());
            if (onUrl == null) {
                send(out, 2, "account/rateLimits/read", null);
                JSONObject limits = result(in, 2);
                return parse(limits, Instant.now().getEpochSecond());
            }

            // 로그인 서버가 인증 콜백을 처리하고 자격 증명을 직접 관리한다.
            send(out, 3, "account/login/start", new JSONObject().put("type", "chatgpt")
                    .put("useHostedLoginSuccessPage", true));
            JSONObject started = result(in, 3);
            String loginId = started.getString("loginId");
            String url = started.getString("authUrl");
            URI uri = new URI(url);
            if (!"chatgpt".equals(started.optString("type")) || loginId.isEmpty()
                    || !"https".equalsIgnoreCase(uri.getScheme()) || uri.getUserInfo() != null
                    || (uri.getPort() != -1 && uri.getPort() != 443)
                    || !("auth.openai.com".equalsIgnoreCase(uri.getHost())
                    || "chatgpt.com".equalsIgnoreCase(uri.getHost()))) throw new IOException();
            if (Thread.currentThread().isInterrupted()) throw new InterruptedException();
            onUrl.accept(url);
            while (true) {
                JSONObject event = next(in);
                if (!"account/login/completed".equals(event.optString("method"))) continue;
                JSONObject params = event.getJSONObject("params");
                if (!loginId.equals(params.optString("loginId"))) continue;
                if (!Boolean.TRUE.equals(params.opt("success"))) throw new IOException();
                return null;
            }
        }
    }

    private static void send(BufferedWriter out, int id, String method, JSONObject params)
            throws IOException, JSONException {
        JSONObject message = new JSONObject().put("method", method);
        if (id != 0) message.put("id", id);
        if (params != null) message.put("params", params);
        out.write(message.toString());
        out.write('\n');
        out.flush();
    }

    private static JSONObject next(BufferedReader in) throws Exception {
        if (Thread.currentThread().isInterrupted()) throw new InterruptedException();
        String line = in.readLine();
        if (line == null || line.length() > 2_000_000) throw new IOException();
        return new JSONObject(line);
    }

    private static JSONObject result(BufferedReader in, int id) throws Exception {
        while (true) {
            JSONObject response = next(in);
            if (response.optInt("id", -1) != id || response.has("method")) continue;
            return response.getJSONObject("result");
        }
    }

    static JSONObject parse(JSONObject result, long asOf) throws IOException, JSONException {
        JSONObject byId = result.optJSONObject("rateLimitsByLimitId");
        JSONObject limits = byId != null && byId.has("codex")
                ? byId.getJSONObject("codex") : result.getJSONObject("rateLimits");
        if (!limits.isNull("limitId") && !"codex".equals(limits.optString("limitId"))) {
            throw new IOException();
        }
        JSONArray windows = new JSONArray();
        for (String key : new String[]{"primary", "secondary"}) {
            JSONObject window = limits.optJSONObject(key);
            if (window == null || !(window.opt("usedPercent") instanceof Number)) continue;
            double used = window.optDouble("usedPercent");
            if (!(used >= 0 && used <= 100)) continue;
            long reset = Math.max(0L, window.optLong("resetsAt", 0));
            if (reset > 0 && reset <= asOf) continue;
            String label = label(window.optInt("windowDurationMins", 0), key);
            windows.put(new JSONObject().put("label", label).put("used", used).put("reset", reset));
        }
        if (windows.length() == 0) throw new IOException();
        return new JSONObject().put("name", "Codex").put("source", "OpenAI")
                .put("asOf", asOf).put("windows", windows).put("note", "");
    }

    private static String label(int minutes, String key) {
        if (minutes <= 0) return "primary".equals(key) ? "기본" : "추가";
        if (minutes == 10080) return "주간";
        if (minutes % 1440 == 0) return (minutes / 1440) + "일";
        if (minutes % 60 == 0) return (minutes / 60) + "시간";
        return minutes + "분";
    }
}
