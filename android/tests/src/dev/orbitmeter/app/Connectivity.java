package dev.orbitmeter.app;

import android.content.Context;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import javax.net.ssl.HttpsURLConnection;
import org.json.JSONObject;

final class Connectivity {
    static void https(boolean local, StringBuilder report) throws Exception {
        try(CodexNetwork n=local?CodexNetwork.open():null) {
            Proxy proxy=local?new Proxy(Proxy.Type.HTTP,new InetSocketAddress("127.0.0.1",URI.create(n.address()).getPort())):Proxy.NO_PROXY;
            HttpsURLConnection c=(HttpsURLConnection)new URL("https://auth.openai.com/").openConnection(proxy);
            c.setRequestMethod("HEAD");
            c.setInstanceFollowRedirects(false);
            c.setConnectTimeout(5500);
            c.setReadTimeout(8000);
            try {report.append("HTTPS 응답 ").append(c.getResponseCode()).append('\n');}
            finally {c.disconnect();}
        }
    }

    // 자격 증명이 없는 상태에서 공식 로그인 요청을 시작한 뒤 응답을 받으면 즉시 취소한다.
    static void check(Context c,StringBuilder report) throws Exception {
        if(new Usage(c).services[0].connected) throw new IllegalStateException();
        Process p=NativeCli.start(c,"codex","--listen","stdio://");
        try (BufferedReader in=new BufferedReader(new InputStreamReader(p.getInputStream(),StandardCharsets.UTF_8));
             PrintWriter out=new PrintWriter(new OutputStreamWriter(p.getOutputStream(),StandardCharsets.UTF_8),true)) {
            Thread t=new Thread(()->{
                try {while(p.getErrorStream().read(new byte[4096])>=0) { }}
                catch(IOException ignored) { }
            });
            t.setDaemon(true);
            t.start();
            out.println("{\"id\":1,\"method\":\"initialize\",\"params\":{\"clientInfo\":{\"name\":\"orbit_usage\",\"title\":\"Orbit\",\"version\":\"1.0.0\"}}}");
            while(true) {
                String line=in.readLine();
                if(line==null) throw new EOFException();
                JSONObject event=new JSONObject(line);
                if(event.optInt("id")==1) {
                    out.println("{\"method\":\"initialized\"}");
                    out.println("{\"id\":2,\"method\":\"account/login/start\",\"params\":{\"type\":\"chatgptDeviceCode\"}}");
                } else if(event.optInt("id")==2) {
                    if(event.has("error")) {
                        String e=event.getJSONObject("error").optString("message").toLowerCase(java.util.Locale.ROOT);
                        for(String detail:new String[]{"network","error sending","dns","certificate","failed to connect","proxy","timed out","tls","error trying","invalid peer","forbidden","403","unsupported","400","401","429"}) {
                            if(e.contains(detail)) report.append("원인 구분 ").append(detail).append('\n');
                        }
                        throw new IOException();
                    }
                    JSONObject result=event.getJSONObject("result");
                    if(!"chatgptDeviceCode".equals(result.optString("type"))) throw new IllegalStateException();
                    out.println(new JSONObject().put("id",3).put("method","account/login/cancel").put("params",
                        new JSONObject().put("loginId",result.getString("loginId"))));
                } else if(event.optInt("id")==3) {
                    if(!"canceled".equals(event.getJSONObject("result").optString("status"))) report.append("검사 프로세스 종료\n");
                    break;
                }
            }
        } finally {p.destroyForcibly();}
    }
}
