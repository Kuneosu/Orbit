package dev.orbitmeter.app;

import java.io.BufferedInputStream;
import java.io.Closeable;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.Semaphore;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Android의 DNS를 사용해 Codex CLI의 HTTPS 연결만 중계한다. TLS 처리는 CLI가 맡는다. */
final class CodexNetwork implements Closeable {
    private static final int LIMIT = 6;
    private static final int IDLE_MS = 30000;
    private static final Pattern CONNECT = Pattern.compile(
            "CONNECT ((?:[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?\\.)*(?:openai|chatgpt)\\.com):443 HTTP/1\\.[01]",
            Pattern.CASE_INSENSITIVE);
    private final ServerSocket listener;
    private final Semaphore permits = new Semaphore(LIMIT);
    private final Set<Socket> sockets = new HashSet<>();

    static CodexNetwork open() throws IOException {
        CodexNetwork network = new CodexNetwork();
        runAsync(network::accept);
        return network;
    }

    private CodexNetwork() throws IOException {
        listener = new ServerSocket(0, LIMIT, InetAddress.getByName("127.0.0.1"));
    }

    String address() {
        return "http://127.0.0.1:" + listener.getLocalPort();
    }

    private static void runAsync(Runnable work) {
        Thread thread = new Thread(work, "Orbit-Codex-DNS");
        thread.setDaemon(true);
        thread.start();
    }

    private void accept() {
        try {
            while (!listener.isClosed()) {
                Socket client = listener.accept();
                if (!client.getInetAddress().isLoopbackAddress() || !permits.tryAcquire()) {
                    stop(client);
                    continue;
                }
                track(client);
                runAsync(() -> serve(client));
            }
        } catch (IOException ignored) {
            close();
        }
    }

    private void serve(Socket client) {
        Socket upstream = null;
        try {
            client.setSoTimeout(4000);
            InputStream input = new BufferedInputStream(client.getInputStream());
            String host = destination(input);
            if (host == null) {
                reply(client, "403 Forbidden");
                return;
            }
            try {
                upstream = connect(host);
            } catch (IOException failure) {
                reply(client, "502 Bad Gateway");
                return;
            }
            client.setSoTimeout(IDLE_MS);
            reply(client, "200 Connection Established");
            Socket remote = upstream;
            runAsync(() -> {
                try {
                    copy(input, remote.getOutputStream());
                    remote.shutdownOutput();
                } catch (IOException ignored) {
                    stop(remote);
                }
            });
            copy(remote.getInputStream(), client.getOutputStream());
        } catch (IOException ignored) {
            // 연결 내용과 오류에 포함될 수 있는 개인 정보를 기록하지 않는다.
        } finally {
            stop(upstream);
            stop(client);
            permits.release();
        }
    }

    private static String destination(InputStream in) throws IOException {
        // 헤더 길이에 상한을 두고 요청 본문이나 헤더를 외부에 전달하지 않는다.
        StringBuilder first = new StringBuilder();
        boolean request = true;
        int length = 0;
        long deadline = System.nanoTime() + 4_000_000_000L;
        for (int i = 0; i < 8192 && System.nanoTime() < deadline; i++) {
            int b = in.read();
            if (b == '\r') {
                if (in.read() != '\n') return null;
                i++;
                if (length == 0) {
                    Matcher match = CONNECT.matcher(first);
                    return match.matches() && match.group(1).length() <= 253 ? match.group(1) : null;
                }
                request = false;
                length = 0;
            } else {
                if (b < 32 || b > 126 || (request && length >= 288)) return null;
                if (request) first.append((char) b);
                length++;
            }
        }
        return null;
    }

    private Socket connect(String host) throws IOException {
        int attempts = 0;
        for (InetAddress address : InetAddress.getAllByName(host)) {
            if (!isPublic(address)) continue;
            if (++attempts > 3 || listener.isClosed()) break;
            Socket remote = new Socket();
            track(remote);
            try {
                // 검사한 주소로 직접 연결해 DNS 재조회에 따른 주소 변경을 막는다.
                remote.connect(new InetSocketAddress(address, 443), 3000);
                remote.setSoTimeout(IDLE_MS);
                return remote;
            } catch (IOException ignored) {
                stop(remote);
            }
        }
        throw new IOException();
    }

    private static boolean isPublic(InetAddress address) {
        if (address.isAnyLocalAddress() || address.isLoopbackAddress() || address.isLinkLocalAddress()
                || address.isSiteLocalAddress() || address.isMulticastAddress()) return false;
        byte[] ip = address.getAddress();
        if (ip.length == 16) {
            int prefix = (ip[0] & 255) << 8 | (ip[1] & 255);
            int block = (ip[2] & 255) << 8 | (ip[3] & 255);
            // 이동통신사의 표준 NAT64 주소는 내장된 IPv4도 검사한다.
            if (prefix == 0x64 && block == 0xff9b) {
                for (int i = 4; i < 12; i++) if (ip[i] != 0) return false;
            } else {
                return prefix >= 0x2000 && prefix < 0x4000 && prefix != 0x2002
                        && !(prefix == 0x2001 && (block < 0x200 || block == 0xdb8))
                        && !(prefix == 0x3fff && block < 0x1000);
            }
        }
        int a = ip[ip.length - 4] & 255, b = ip[ip.length - 3] & 255, c = ip[ip.length - 2] & 255;
        return a > 0 && a < 224 && a != 10 && a != 127
                && !(a == 100 && b >= 64 && b < 128)
                && !(a == 169 && b == 254) && !(a == 172 && b >= 16 && b < 32)
                && !(a == 192 && (b == 168 || (b == 0 && (c == 0 || c == 2)) || (b == 88 && c == 99)))
                && !(a == 198 && (b == 18 || b == 19 || (b == 51 && c == 100)))
                && !(a == 203 && b == 0 && c == 113);
    }

    private static void reply(Socket socket, String result) throws IOException {
        socket.getOutputStream().write(("HTTP/1.1 " + result + "\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
    }

    private static void copy(InputStream input, OutputStream output) throws IOException {
        byte[] buf = new byte[8192];
        int count;
        while ((count = input.read(buf)) != -1) output.write(buf, 0, count);
    }

    private synchronized void track(Socket socket) throws IOException {
        if (listener.isClosed()) {
            socket.close();
            throw new IOException();
        }
        sockets.add(socket);
    }

    private synchronized void stop(Socket socket) {
        if (socket == null) return;
        sockets.remove(socket);
        try { socket.close(); } catch (IOException ignored) {}
    }

    @Override public synchronized void close() {
        try { listener.close(); } catch (IOException ignored) {}
        for (Socket socket : new HashSet<>(sockets)) stop(socket);
    }
}
