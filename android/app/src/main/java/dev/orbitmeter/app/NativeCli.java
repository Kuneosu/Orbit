package dev.orbitmeter.app;

import android.content.Context;
import android.util.Base64;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import java.util.*;

// 실행 파일은 APK에 서명된 사본만 사용한다. 각 CLI의 데이터 디렉터리는 서로 분리한다.
final class NativeCli {
    static File home(Context c, String name) {
        return new File(c.getNoBackupFilesDir(), name);
    }

    static Process start(Context c, String name, String... args) throws IOException {
        File root = home(c, name);
        if (!root.isDirectory() && !root.mkdirs()) throw new IOException();
        File file = new File(c.getApplicationInfo().nativeLibraryDir, "lib"+name+".so");
        List<String> cmd = new ArrayList<>();
        cmd.add(file.getAbsolutePath());
        Collections.addAll(cmd, args);
        ProcessBuilder builder = new ProcessBuilder(cmd).directory(root);
        Map<String,String> env = builder.environment();
        env.put("HOME", root.getPath());
        env.put("XDG_CONFIG_HOME", root + "/.config");
        env.put("XDG_CACHE_HOME", root + "/.cache");
        env.put("XDG_DATA_HOME", root + "/.local/share");
        env.put("TMPDIR", c.getCacheDir().getAbsolutePath());
        env.put("TERM", "dumb");
        env.put("NO_COLOR", "1");
        env.put("LANG", "en_US.UTF-8");
        env.put("RUST_LOG", "off");
        if ("agy".equals(name)) {
            builder.redirectErrorStream(args.length > 0 && "login".equals(args[0]));
            return builder.start();
        }
        env.put("SSL_CERT_FILE", systemRoots(c).getAbsolutePath());
        env.put("NO_PROXY", "127.0.0.1,localhost,::1");
        CodexNetwork connection = CodexNetwork.open();
        env.put("HTTPS_PROXY", connection.address());
        env.put("https_proxy", connection.address());
        env.put("no_proxy", env.get("NO_PROXY"));
        try {
            Process p = builder.start();
            Thread cleanup = new Thread(() -> {
                try { p.waitFor(); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
                finally { try { ((Closeable) connection).close(); } catch(IOException ignored) {} }
            }, "Orbit-DNS");
            cleanup.setDaemon(true);
            cleanup.start();
            return p;
        } catch (IOException e) {
            connection.close();
            throw e;
        }
    }

    // Linux 런타임에도 휴대폰의 시스템 신뢰 루트만 전달한다.
    private static synchronized File systemRoots(Context c) throws IOException {
        File file = new File(c.getCacheDir(), "roots.pem");
        if (file.isFile() && file.length() > 1024 && System.currentTimeMillis()-file.lastModified()<86400000L) return file;
        try {
            KeyStore store = KeyStore.getInstance("AndroidCAStore");
            store.load(null);
            File tmp = new File(c.getCacheDir(), "roots.new");
            try (Writer out = new OutputStreamWriter(new FileOutputStream(tmp), StandardCharsets.US_ASCII)) {
                for (String key : Collections.list(store.aliases())) {
                    if (!key.startsWith("system:")) continue;
                    java.security.cert.Certificate cert = store.getCertificate(key);
                    if (cert==null) continue;
                    out.write("-----BEGIN CERTIFICATE-----\n");
                    out.write(Base64.encodeToString(cert.getEncoded(), Base64.DEFAULT));
                    out.write("-----END CERTIFICATE-----\n");
                }
            }
            if (!tmp.renameTo(file)) throw new IOException();
            return file;
        } catch (Exception e) { throw new IOException(); }
    }
}
