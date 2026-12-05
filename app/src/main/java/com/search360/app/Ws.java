package com.search360.app;

import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;

import javax.net.ssl.SSLSocketFactory;

/**
 * A small RFC 6455 WebSocket client (text frames, ping/pong, close), because the app has no third-party libraries.
 * One reader thread per connection; send() is synchronized. Pure Java so it can be tested off-device.
 */
final class Ws {
    interface Listener {
        void onOpen();
        void onText(String s);
        void onClose(String reason);
    }

    private static final String GUID = "258EAFA5-E914-47DA-95CA-C5AB0DC85B11";
    private static final SecureRandom RND = new SecureRandom();

    private final String url;
    private final Listener l;
    private volatile Socket sock;
    private volatile OutputStream out;
    private volatile boolean closed;

    Ws(String url, Listener l) { this.url = url; this.l = l; }

    void connect() {
        Thread t = new Thread(this::run, "ws-reader");
        t.setDaemon(true);
        t.start();
    }

    private void run() {
        String reason = "closed";
        try {
            URI u = URI.create(url);
            boolean tls = "wss".equals(u.getScheme());
            int port = u.getPort() > 0 ? u.getPort() : (tls ? 443 : 80);
            Socket s;
            if (tls) {
                s = SSLSocketFactory.getDefault().createSocket();
                s.connect(new InetSocketAddress(u.getHost(), port), 10000);
                ((javax.net.ssl.SSLSocket) s).startHandshake();
            } else {
                s = new Socket();
                s.connect(new InetSocketAddress(u.getHost(), port), 10000);
            }
            s.setTcpNoDelay(true);
            sock = s;
            InputStream in = s.getInputStream();
            out = s.getOutputStream();
            byte[] k = new byte[16];
            RND.nextBytes(k);
            String key = b64(k);
            String path = (u.getRawPath() == null || u.getRawPath().isEmpty() ? "/" : u.getRawPath()) + (u.getRawQuery() != null ? "?" + u.getRawQuery() : "");
            String req = "GET " + path + " HTTP/1.1\r\nHost: " + u.getHost() + (u.getPort() > 0 ? ":" + u.getPort() : "") +
                "\r\nUpgrade: websocket\r\nConnection: Upgrade\r\nSec-WebSocket-Key: " + key + "\r\nSec-WebSocket-Version: 13\r\n\r\n";
            out.write(req.getBytes(StandardCharsets.UTF_8));
            out.flush();
            // response headers
            ByteArrayOutputStream hb = new ByteArrayOutputStream();
            int state = 0;
            while (state < 4) {
                int b = in.read();
                if (b < 0) throw new IOException("handshake closed");
                hb.write(b);
                if ((state % 2 == 0 && b == '\r') || (state % 2 == 1 && b == '\n')) state++; else state = b == '\r' ? 1 : 0;
                if (hb.size() > 16384) throw new IOException("handshake too long");
            }
            String head = hb.toString("ISO-8859-1");
            if (!head.startsWith("HTTP/1.1 101")) throw new IOException("handshake rejected: " + head.split("\r\n")[0]);
            String want = b64(MessageDigest.getInstance("SHA-1").digest((key + GUID).getBytes(StandardCharsets.UTF_8)));
            boolean ok = false;
            for (String line : head.split("\r\n")) if (line.toLowerCase(java.util.Locale.US).startsWith("sec-websocket-accept:") && line.substring(21).trim().equals(want)) ok = true;
            if (!ok) throw new IOException("bad accept key");
            l.onOpen();
            DataInputStream din = new DataInputStream(in);
            ByteArrayOutputStream msg = new ByteArrayOutputStream();
            boolean textMsg = true;
            while (!closed) {
                int b0 = din.read();
                if (b0 < 0) { reason = "eof"; break; }
                int b1 = din.readUnsignedByte();
                boolean fin = (b0 & 0x80) != 0;
                int op = b0 & 0x0F;
                long len = b1 & 0x7F;
                if (len == 126) len = din.readUnsignedShort(); else if (len == 127) len = din.readLong();
                if (len > 8 * 1024 * 1024) throw new IOException("frame too large");
                byte[] mask = null;
                if ((b1 & 0x80) != 0) { mask = new byte[4]; din.readFully(mask); }
                byte[] data = new byte[(int) len];
                din.readFully(data);
                if (mask != null) for (int i = 0; i < data.length; i++) data[i] ^= mask[i & 3];
                if (op == 8) { reason = "server closed"; break; }
                if (op == 9) { write(10, data); continue; }
                if (op == 10) continue;
                if (op == 1 || op == 2) { msg.reset(); textMsg = op == 1; }
                msg.write(data);
                if (fin && textMsg) { String s2 = new String(msg.toByteArray(), StandardCharsets.UTF_8); msg.reset(); l.onText(s2); }
            }
        } catch (Exception e) {
            reason = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
        } finally {
            closed = true;
            try { if (sock != null) sock.close(); } catch (Exception ignored) { }
            l.onClose(reason);
        }
    }

    private static String b64(byte[] d) {
        final String T = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/";
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < d.length; i += 3) {
            int n = (d[i] & 0xFF) << 16 | (i + 1 < d.length ? (d[i + 1] & 0xFF) << 8 : 0) | (i + 2 < d.length ? d[i + 2] & 0xFF : 0);
            sb.append(T.charAt(n >> 18 & 63)).append(T.charAt(n >> 12 & 63));
            sb.append(i + 1 < d.length ? T.charAt(n >> 6 & 63) : '=').append(i + 2 < d.length ? T.charAt(n & 63) : '=');
        }
        return sb.toString();
    }

    boolean send(String text) { return write(1, text.getBytes(StandardCharsets.UTF_8)); }

    private synchronized boolean write(int op, byte[] data) {
        OutputStream o = out;
        if (o == null || closed) return false;
        try {
            ByteArrayOutputStream f = new ByteArrayOutputStream(data.length + 14);
            f.write(0x80 | op);
            if (data.length < 126) f.write(0x80 | data.length);
            else if (data.length < 65536) { f.write(0x80 | 126); f.write(data.length >> 8); f.write(data.length & 0xFF); }
            else { f.write(0x80 | 127); for (int i = 7; i >= 0; i--) f.write((int) (((long) data.length) >> (8 * i)) & 0xFF); }
            byte[] mask = new byte[4];
            RND.nextBytes(mask);
            f.write(mask);
            byte[] m = new byte[data.length];
            for (int i = 0; i < data.length; i++) m[i] = (byte) (data[i] ^ mask[i & 3]);
            f.write(m);
            o.write(f.toByteArray());
            o.flush();
            return true;
        } catch (IOException e) { return false; }
    }

    void close() {
        if (closed) return;
        write(8, new byte[0]);
        closed = true;
        try { if (sock != null) sock.close(); } catch (Exception ignored) { }
    }
}
