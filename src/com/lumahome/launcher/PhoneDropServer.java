package com.lumahome.launcher;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.net.Uri;
import android.net.nsd.NsdManager;
import android.net.nsd.NsdServiceInfo;
import android.net.wifi.WifiManager;
import android.os.Handler;
import android.os.Looper;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.DatagramPacket;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.MulticastSocket;
import java.net.NetworkInterface;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Launcher-scoped LAN-only HTTP server for Zero-Login QR Phone Wallpaper Drop.
 * Runs while the launcher is active, independently of the QR panel.
 */
final class PhoneDropServer {
    static final int MAX_GALLERY_ITEMS = 30;
    private static final String MDNS_GROUP_IP = "224.0.0.251";
    private static final int MDNS_PORT = 5353;
    private static final int MAX_SLOTS = 12;
    private static final int MAX_UPLOAD_BYTES = 15 * 1024 * 1024;
    private static final String TOKEN_CHARS = "abcdefghjkmnpqrstuvwxyz23456789";

    interface Listener {
        void onPhoneConnected();
        void onWallpaperReceived(String fileUri, int sessionCount);
        void onWallpaperSelected(String fileUri);
        void onWallpaperDeleted(String fileUri);
        void onSlideshowChanged(int minutes);
        default void onIdentityChanged() {}
        default String onStudioStateRequested() { return "{}"; }
        default String onStudioAction(Map<String, String> params) { return "{\"ok\":false,\"error\":\"Not supported\"}"; }
        default String onBackupExportRequested() { return "{}"; }
        default String onBackupImportRequested(String json) { return "{\"ok\":false,\"error\":\"Not supported\"}"; }
    }

    private final Context context;
    private final LauncherStore store;
    private final Handler uiHandler = new Handler(Looper.getMainLooper());
    private final Listener listener;
    private volatile int tvSlot = 0;
    private volatile String token = "Luma";
    private volatile String mdnsHostname = "luma-tv.local";
    private final AtomicBoolean running = new AtomicBoolean(false);
    private final AtomicBoolean phoneSeen = new AtomicBoolean(false);
    private final AtomicInteger sessionUploads = new AtomicInteger(0);
    private final ExecutorService pool = Executors.newFixedThreadPool(6);

    private int[] wallpaperSize() {
        android.util.DisplayMetrics fallback=context.getResources().getDisplayMetrics();
        int targetW = Math.max(1,fallback.widthPixels), targetH = Math.max(1,fallback.heightPixels);
        try {
            android.view.WindowManager wm = (android.view.WindowManager) context.getSystemService(Context.WINDOW_SERVICE);
            if (wm != null) {
                android.view.Display display = wm.getDefaultDisplay();
                if (display != null) {
                    android.util.DisplayMetrics realMetrics = new android.util.DisplayMetrics();
                    display.getRealMetrics(realMetrics);
                    if(realMetrics.widthPixels>0 && realMetrics.heightPixels>0){targetW=realMetrics.widthPixels;targetH=realMetrics.heightPixels;}
                    if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.M) {
                        android.view.Display.Mode mode = display.getMode();
                        if (mode != null) {
                            if(mode.getPhysicalWidth()>0 && mode.getPhysicalHeight()>0){targetW=mode.getPhysicalWidth();targetH=mode.getPhysicalHeight();}
                        }
                    }
                }
            }
        } catch (Throwable ignored) {}
        android.app.ActivityManager am = (android.app.ActivityManager) context.getSystemService(Context.ACTIVITY_SERVICE);
        boolean isLowRam = am != null && am.isLowRamDevice();
        int maxW = isLowRam ? 1920 : 3840;
        int maxH = isLowRam ? 1080 : 2160;
        float scale=Math.min(1f,Math.min((float)maxW/targetW,(float)maxH/targetH));
        return new int[]{ Math.max(1,Math.round(targetW*scale)), Math.max(1,Math.round(targetH*scale)) };
    }

    private ServerSocket serverSocket;
    private volatile String lanIp;
    private volatile int boundPort;
    private NsdManager nsdManager;
    private NsdManager.RegistrationListener nsdListener;
    private MulticastSocket mdnsSocket;
    private WifiManager.MulticastLock multicastLock;
    private volatile boolean mdnsRunning;

    PhoneDropServer(Context context, LauncherStore store, Listener listener) {
        this.context = context.getApplicationContext();
        this.store = store;
        this.listener = listener;
        applySlot(0, false);
    }

    private static String slotToken(int slot) {
        return slot <= 0 ? "Luma" : ("Luma" + slot);
    }

    private static String slotMdnsHost(int slot) {
        return slot <= 0 ? "luma-tv.local" : ("luma-tv-" + slot + ".local");
    }

    private static String slotServiceName(int slot) {
        return slot <= 0 ? "Luma Home" : ("Luma Home " + slot);
    }

    private void applySlot(int slot, boolean notifyUi) {
        int clamped = Math.max(0, Math.min(MAX_SLOTS, slot));
        boolean changed = (clamped != this.tvSlot);
        this.tvSlot = clamped;
        this.token = slotToken(clamped);
        this.mdnsHostname = slotMdnsHost(clamped);
        if (changed && notifyUi) {
            stopNsdRegistration();
            startNsdRegistration();
            uiHandler.post(listener::onIdentityChanged);
        }
    }

    String getCleanCode() {
        return token;
    }

    boolean start() {
        lanIp = findLanIpv4();
        if (lanIp == null) return false;
        int[] candidatePorts = {8484, 8485, 8486, 0};
        for (int p : candidatePorts) {
            try {
                ServerSocket ss = new ServerSocket();
                ss.setReuseAddress(true);
                ss.bind(new InetSocketAddress(p));
                serverSocket = ss;
                boundPort = ss.getLocalPort();
                break;
            } catch (IOException ignored) {}
        }
        if (serverSocket == null) return false;
        running.set(true);
        pool.execute(this::acceptLoop);
        startNsdRegistration();
        startMdnsResponder();
        return true;
    }

    void stop() {
        running.set(false);
        stopMdnsResponder();
        stopNsdRegistration();
        if (serverSocket != null) {
            try { serverSocket.close(); } catch (IOException ignored) {}
            serverSocket = null;
        }
        pool.shutdownNow();
    }

    boolean isRunning() {
        return running.get() && serverSocket != null && !serverSocket.isClosed();
    }

    boolean isPhoneConnected() {
        return phoneSeen.get();
    }

    boolean refreshAddress() {
        String current = findLanIpv4();
        boolean changed = !java.util.Objects.equals(current, lanIp);
        lanIp = current;
        if (changed && current != null && running.get()) {
            pool.execute(() -> broadcastMdnsRecord(120));
        }
        return changed;
    }

    String getUrl() {
        if (lanIp == null) return "";
        return "http://" + lanIp + ":" + boundPort + "/?t=" + token;
    }

    String getDisplayAddress() {
        return lanIp == null ? "" : (lanIp + ":" + boundPort);
    }

    String getMdnsDisplayAddress() {
        return (lanIp == null || boundPort <= 0) ? "" : (mdnsHostname + ":" + boundPort);
    }

    String getMdnsUrl() {
        if (lanIp == null || boundPort <= 0) return "";
        return "http://" + mdnsHostname + ":" + boundPort + "/?t=" + token;
    }

    private synchronized void startNsdRegistration() {
        stopNsdRegistration();
        try {
            NsdManager mgr = (NsdManager) context.getSystemService(Context.NSD_SERVICE);
            if (mgr == null || boundPort <= 0) return;
            NsdServiceInfo info = new NsdServiceInfo();
            info.setServiceName(slotServiceName(tvSlot));
            info.setServiceType("_http._tcp.");
            info.setPort(boundPort);
            NsdManager.RegistrationListener reg = new NsdManager.RegistrationListener() {
                @Override public void onServiceRegistered(NsdServiceInfo si) {}
                @Override public void onRegistrationFailed(NsdServiceInfo si, int err) {}
                @Override public void onServiceUnregistered(NsdServiceInfo si) {}
                @Override public void onUnregistrationFailed(NsdServiceInfo si, int err) {}
            };
            mgr.registerService(info, NsdManager.PROTOCOL_DNS_SD, reg);
            nsdManager = mgr;
            nsdListener = reg;
        } catch (Throwable ignored) {}
    }

    private synchronized void stopNsdRegistration() {
        try {
            if (nsdManager != null && nsdListener != null) {
                nsdManager.unregisterService(nsdListener);
            }
        } catch (Throwable ignored) {}
        nsdListener = null;
        nsdManager = null;
    }

    private void startMdnsResponder() {
        if (mdnsRunning) return;
        mdnsRunning = true;
        pool.execute(() -> {
            try {
                WifiManager wm = (WifiManager) context.getApplicationContext().getSystemService(Context.WIFI_SERVICE);
                if (wm != null) {
                    WifiManager.MulticastLock lock = wm.createMulticastLock("LumaMdnsLock");
                    lock.setReferenceCounted(false);
                    lock.acquire();
                    multicastLock = lock;
                }
            } catch (Throwable ignored) {}

            try {
                InetAddress group = InetAddress.getByName(MDNS_GROUP_IP);
                MulticastSocket sock = new MulticastSocket(null);
                sock.setReuseAddress(true);
                sock.bind(new InetSocketAddress(MDNS_PORT));
                sock.setTimeToLive(255);
                sock.joinGroup(group);
                mdnsSocket = sock;

                // Probe network for other Luma Home TVs so multiple TVs claim Luma, Luma1, Luma2...
                int freeSlot = probeFreeSlot(sock, group);
                applySlot(freeSlot, true);

                // Announce our claimed luma-tv[-N].local immediately
                broadcastMdnsRecord(120);

                byte[] buf = new byte[1536];
                DatagramPacket pkt = new DatagramPacket(buf, buf.length);
                while (mdnsRunning && running.get() && !sock.isClosed()) {
                    pkt.setLength(buf.length);
                    sock.receive(pkt);
                    int len = pkt.getLength();
                    if (len < 12) continue;
                    int flags = ((buf[2] & 0xFF) << 8) | (buf[3] & 0xFF);
                    boolean isResponse = (flags & 0x8000) != 0;

                    if (isResponse) {
                        // Peer collision check: if another TV answers with our exact mdnsHostname
                        String peerIp = pkt.getAddress() != null ? pkt.getAddress().getHostAddress() : "";
                        if (peerIp != null && !peerIp.isEmpty() && !peerIp.equals(lanIp)) {
                            String answeredName = extractFirstAResponseName(buf, len);
                            if (mdnsHostname.equalsIgnoreCase(answeredName)
                                    && lanIp != null && lanIp.compareTo(peerIp) > 0
                                    && tvSlot < MAX_SLOTS) {
                                applySlot(tvSlot + 1, true);
                                broadcastMdnsRecord(120);
                            }
                        }
                        continue;
                    }

                    int qdCount = ((buf[4] & 0xFF) << 8) | (buf[5] & 0xFF);
                    if (qdCount <= 0 || qdCount > 32) continue;

                    int pos = 12;
                    boolean matched = false;
                    boolean unicastRequested = false;
                    for (int q = 0; q < qdCount && pos < len; q++) {
                        StringBuilder qname = new StringBuilder();
                        int nextPos = parseDnsName(buf, len, pos, qname, 0);
                        if (nextPos < 0 || nextPos + 4 > len) break;
                        int qtype = ((buf[nextPos] & 0xFF) << 8) | (buf[nextPos + 1] & 0xFF);
                        int qclass = ((buf[nextPos + 2] & 0xFF) << 8) | (buf[nextPos + 3] & 0xFF);
                        pos = nextPos + 4;
                        if (mdnsHostname.equalsIgnoreCase(qname.toString()) && (qtype == 1 || qtype == 255)) {
                            matched = true;
                            if ((qclass & 0x8000) != 0) unicastRequested = true;
                        }
                    }
                    if (matched) {
                        byte[] resp = buildMdnsAResponse(mdnsHostname, lanIp, 120);
                        if (resp != null) {
                            InetAddress dest = unicastRequested ? pkt.getAddress() : group;
                            int destPort = unicastRequested ? pkt.getPort() : MDNS_PORT;
                            try {
                                sock.send(new DatagramPacket(resp, resp.length, dest, destPort));
                            } catch (IOException ignored) {}
                        }
                    }
                }
            } catch (Throwable ignored) {
            } finally {
                mdnsRunning = false;
            }
        });
    }

    private int probeFreeSlot(MulticastSocket sock, InetAddress group) {
        boolean[] occupied = new boolean[MAX_SLOTS + 1];
        try {
            int probeCount = Math.min(6, MAX_SLOTS);
            for (int k = 0; k <= probeCount; k++) {
                byte[] query = buildMdnsAQuery(slotMdnsHost(k));
                if (query != null) {
                    sock.send(new DatagramPacket(query, query.length, group, MDNS_PORT));
                }
            }
            sock.setSoTimeout(80);
            long deadline = System.currentTimeMillis() + 260L;
            byte[] buf = new byte[1536];
            while (mdnsRunning && running.get() && System.currentTimeMillis() < deadline) {
                try {
                    DatagramPacket pkt = new DatagramPacket(buf, buf.length);
                    sock.receive(pkt);
                    int len = pkt.getLength();
                    if (len < 12) continue;
                    int flags = ((buf[2] & 0xFF) << 8) | (buf[3] & 0xFF);
                    if ((flags & 0x8000) == 0) continue; // Only interested in responses from peers
                    String peerIp = pkt.getAddress() != null ? pkt.getAddress().getHostAddress() : "";
                    if (peerIp == null || peerIp.isEmpty() || peerIp.equals(lanIp)) continue;
                    String ansName = extractFirstAResponseName(buf, len);
                    if (ansName == null) continue;
                    for (int k = 0; k <= MAX_SLOTS; k++) {
                        if (slotMdnsHost(k).equalsIgnoreCase(ansName)) {
                            occupied[k] = true;
                            break;
                        }
                    }
                } catch (java.net.SocketTimeoutException ignored) {
                    // Continue until deadline
                }
            }
        } catch (Throwable ignored) {
        } finally {
            try { sock.setSoTimeout(0); } catch (Throwable ignored) {}
        }
        for (int k = 0; k <= MAX_SLOTS; k++) {
            if (!occupied[k]) return k;
        }
        return 0;
    }

    private static byte[] buildMdnsAQuery(String hostName) {
        try {
            ByteArrayOutputStream out = new ByteArrayOutputStream(64);
            // ID=0, Flags=0 (Query), QD=1, AN=0, NS=0, AR=0
            out.write(0x00); out.write(0x00);
            out.write(0x00); out.write(0x00);
            out.write(0x00); out.write(0x01);
            out.write(0x00); out.write(0x00);
            out.write(0x00); out.write(0x00);
            out.write(0x00); out.write(0x00);
            for (String label : hostName.split("\\.")) {
                byte[] lb = label.getBytes(StandardCharsets.US_ASCII);
                out.write(lb.length);
                out.write(lb);
            }
            out.write(0x00);
            // Type A (1), Class IN + QU (0x8001)
            out.write(0x00); out.write(0x01);
            out.write(0x80); out.write(0x01);
            return out.toByteArray();
        } catch (IOException e) {
            return null;
        }
    }

    private static String extractFirstAResponseName(byte[] buf, int len) {
        if (len < 12) return null;
        int qdCount = ((buf[4] & 0xFF) << 8) | (buf[5] & 0xFF);
        int anCount = ((buf[6] & 0xFF) << 8) | (buf[7] & 0xFF);
        if (anCount <= 0 || anCount > 32) return null;
        int pos = 12;
        for (int q = 0; q < qdCount && pos < len; q++) {
            int nextPos = parseDnsName(buf, len, pos, new StringBuilder(), 0);
            if (nextPos < 0 || nextPos + 4 > len) return null;
            pos = nextPos + 4;
        }
        for (int a = 0; a < anCount && pos < len; a++) {
            StringBuilder name = new StringBuilder();
            int nextPos = parseDnsName(buf, len, pos, name, 0);
            if (nextPos < 0 || nextPos + 10 > len) return null;
            int type = ((buf[nextPos] & 0xFF) << 8) | (buf[nextPos + 1] & 0xFF);
            long ttl = ((long) (buf[nextPos + 4] & 0xFF) << 24)
                    | ((long) (buf[nextPos + 5] & 0xFF) << 16)
                    | ((long) (buf[nextPos + 6] & 0xFF) << 8)
                    | (buf[nextPos + 7] & 0xFF);
            int rdLen = ((buf[nextPos + 8] & 0xFF) << 8) | (buf[nextPos + 9] & 0xFF);
            pos = nextPos + 10 + rdLen;
            if (type == 1 && ttl > 0 && rdLen == 4) {
                return name.toString();
            }
        }
        return null;
    }

    private void broadcastMdnsRecord(int ttlSeconds) {
        try {
            MulticastSocket sock = mdnsSocket;
            if (sock == null || sock.isClosed()) return;
            byte[] resp = buildMdnsAResponse(mdnsHostname, lanIp, ttlSeconds);
            if (resp == null) return;
            InetAddress group = InetAddress.getByName(MDNS_GROUP_IP);
            sock.send(new DatagramPacket(resp, resp.length, group, MDNS_PORT));
        } catch (Throwable ignored) {}
    }

    private void stopMdnsResponder() {
        mdnsRunning = false;
        try {
            if (mdnsSocket != null) {
                mdnsSocket.close();
                mdnsSocket = null;
            }
        } catch (Throwable ignored) {}
        try {
            if (multicastLock != null && multicastLock.isHeld()) {
                multicastLock.release();
            }
            multicastLock = null;
        } catch (Throwable ignored) {}
    }

    private static int parseDnsName(byte[] buf, int len, int offset, StringBuilder out, int depth) {
        if (depth > 8 || offset < 0 || offset >= len) return -1;
        int pos = offset;
        int endPos = -1;
        while (pos < len) {
            int labelLen = buf[pos] & 0xFF;
            if (labelLen == 0) {
                return endPos >= 0 ? endPos : (pos + 1);
            }
            if ((labelLen & 0xC0) == 0xC0) {
                if (pos + 1 >= len) return -1;
                int ptr = ((labelLen & 0x3F) << 8) | (buf[pos + 1] & 0xFF);
                if (endPos < 0) endPos = pos + 2;
                pos = ptr;
                depth++;
                if (depth > 8 || pos >= len) return -1;
                continue;
            }
            pos++;
            if (pos + labelLen > len) return -1;
            if (out.length() > 0) out.append('.');
            for (int i = 0; i < labelLen; i++) {
                out.append((char) (buf[pos + i] & 0xFF));
            }
            pos += labelLen;
        }
        return -1;
    }

    private static byte[] buildMdnsAResponse(String hostName, String ipStr, int ttlSeconds) {
        if (hostName == null || hostName.isEmpty() || ipStr == null || ipStr.isEmpty()) return null;
        String[] octs = ipStr.split("\\.");
        if (octs.length != 4) return null;
        byte[] ipBytes = new byte[4];
        try {
            for (int i = 0; i < 4; i++) {
                int v = Integer.parseInt(octs[i]);
                if (v < 0 || v > 255) return null;
                ipBytes[i] = (byte) v;
            }
        } catch (NumberFormatException e) {
            return null;
        }
        try {
            ByteArrayOutputStream out = new ByteArrayOutputStream(64);
            // DNS Header: ID=0, Flags=0x8400 (Response + Authoritative), QD=0, AN=1, NS=0, AR=0
            out.write(0x00); out.write(0x00);
            out.write(0x84); out.write(0x00);
            out.write(0x00); out.write(0x00);
            out.write(0x00); out.write(0x01);
            out.write(0x00); out.write(0x00);
            out.write(0x00); out.write(0x00);
            // QNAME: luma-tv[-N].local
            for (String label : hostName.split("\\.")) {
                byte[] lb = label.getBytes(StandardCharsets.US_ASCII);
                out.write(lb.length);
                out.write(lb);
            }
            out.write(0x00);
            // Type A (1), Class IN + Cache-Flush (0x8001)
            out.write(0x00); out.write(0x01);
            out.write(0x80); out.write(0x01);
            // TTL (4 bytes)
            out.write((ttlSeconds >>> 24) & 0xFF);
            out.write((ttlSeconds >>> 16) & 0xFF);
            out.write((ttlSeconds >>> 8) & 0xFF);
            out.write(ttlSeconds & 0xFF);
            // RDLENGTH=4 + IPv4 bytes
            out.write(0x00); out.write(0x04);
            out.write(ipBytes);
            return out.toByteArray();
        } catch (IOException e) {
            return null;
        }
    }

    static File wallpapersDir(Context context) {
        File dir = new File(context.getFilesDir(), "wallpapers");
        if (!dir.exists()) dir.mkdirs();
        return dir;
    }

    static List<File> listSavedFiles(Context context, LauncherStore store) {
        File dir = wallpapersDir(context);
        List<String> uris = store.list("wallpaper_gallery");
        List<File> out = new ArrayList<>();
        List<String> cleaned = new ArrayList<>();
        boolean changed = false;
        for (String u : uris) {
            try {
                File f = new File(Uri.parse(u).getPath());
                if (f.exists() && f.isFile() && f.getParentFile() != null
                        && f.getParentFile().getCanonicalPath().equals(dir.getCanonicalPath())) {
                    out.add(f);
                    cleaned.add(f.toURI().toString());
                } else {
                    changed = true;
                }
            } catch (Exception e) {
                changed = true;
            }
        }
        if (changed) store.list("wallpaper_gallery", cleaned);
        return out;
    }

    private void acceptLoop() {
        while (running.get()) {
            try {
                final Socket client = serverSocket.accept();
                client.setSoTimeout(15000);
                pool.execute(() -> handleClient(client));
            } catch (IOException e) {
                if (!running.get()) break;
            }
        }
    }

    private void handleClient(Socket socket) {
        try (Socket s = socket;
             InputStream rawIn = new BufferedInputStream(s.getInputStream(), 16384);
             OutputStream rawOut = new BufferedOutputStream(s.getOutputStream(), 16384)) {

            String requestLine = readAsciiLine(rawIn);
            if (requestLine == null || requestLine.isEmpty()) return;
            String[] parts = requestLine.split(" ");
            if (parts.length < 2) return;
            String method = parts[0].toUpperCase(Locale.ROOT);
            String fullTarget = parts[1];

            int contentLength = 0;
            while (true) {
                String line = readAsciiLine(rawIn);
                if (line == null || line.isEmpty()) break;
                int colon = line.indexOf(':');
                if (colon > 0) {
                    String hName = line.substring(0, colon).trim().toLowerCase(Locale.ROOT);
                    String hVal = line.substring(colon + 1).trim();
                    if ("content-length".equals(hName)) {
                        try { contentLength = Integer.parseInt(hVal); } catch (NumberFormatException ignored) {}
                    }
                }
            }

            String path = fullTarget;
            String query = "";
            int qIdx = fullTarget.indexOf('?');
            if (qIdx >= 0) {
                path = fullTarget.substring(0, qIdx);
                query = fullTarget.substring(qIdx + 1);
            }
            Map<String, String> params = parseQuery(query);

            if ("/favicon.ico".equals(path)) {
                sendBytes(rawOut, "204 No Content", "image/x-icon", new byte[0], null);
                return;
            }

            if ("OPTIONS".equals(method)) {
                sendBytesCors(rawOut, "204 No Content", "text/plain; charset=utf-8", new byte[0], "no-store");
                return;
            }

            if (!token.equalsIgnoreCase(params.get("t"))) {
                byte[] msg = ("<!doctype html><html><body style='background:#0B101A;color:#fff;font-family:sans-serif;"
                        + "padding:32px;text-align:center'><h2>Luma TV Not Matched</h2>"
                        + "<p style='color:#9aa4b2'>Please scan the current QR code shown on your Luma Home TV screen.</p>"
                        + "</body></html>").getBytes(StandardCharsets.UTF_8);
                sendBytesCors(rawOut, "403 Forbidden", "text/html; charset=utf-8", msg, "no-store");
                return;
            }

            if (phoneSeen.compareAndSet(false, true)) {
                uiHandler.post(listener::onPhoneConnected);
            }

            if ("GET".equals(method) && "/api/ping".equals(path)) {
                String pingJson = "{\"ok\":true,\"app\":\"luma-home\",\"code\":\"" + escapeJson(token)
                        + "\",\"ip\":\"" + escapeJson(lanIp != null ? lanIp : "")
                        + "\",\"port\":" + boundPort
                        + ",\"mdns\":\"" + escapeJson(mdnsHostname) + "\"}";
                sendBytesCors(rawOut, "200 OK", "application/json; charset=utf-8",
                        pingJson.getBytes(StandardCharsets.UTF_8), "no-store");
                return;
            }

            if ("GET".equals(method) && ("/".equals(path) || "/index.html".equals(path))) {
                byte[] html = buildWebAppHtml().getBytes(StandardCharsets.UTF_8);
                sendBytes(rawOut, "200 OK", "text/html; charset=utf-8", html, "no-store");
                return;
            }

            if ("GET".equals(method) && "/api/list".equals(path)) {
                String json = buildGalleryJson();
                sendBytes(rawOut, "200 OK", "application/json; charset=utf-8",
                        json.getBytes(StandardCharsets.UTF_8), "no-store");
                return;
            }

            if ("GET".equals(method) && "/api/thumb".equals(path)) {
                File f = resolveSafeWallpaperFile(params.get("id"));
                if (f == null || !f.exists()) {
                    sendJsonError(rawOut, "404 Not Found", "Not found");
                    return;
                }
                sendFile(rawOut, "200 OK", "image/jpeg", f, "public, max-age=86400");
                return;
            }

            if ("POST".equals(method) && "/api/upload".equals(path)) {
                if (contentLength <= 0 || contentLength > MAX_UPLOAD_BYTES) {
                    sendJsonError(rawOut, "413 Payload Too Large", "Invalid image size");
                    return;
                }
                byte[] body = readExactBytes(rawIn, contentLength);
                String savedUri = saveUploadedWallpaper(body);
                if (savedUri == null) {
                    sendJsonError(rawOut, "400 Bad Request", "Unsupported image format");
                    return;
                }
                int count = sessionUploads.incrementAndGet();
                uiHandler.post(() -> listener.onWallpaperReceived(savedUri, count));
                String fileName = new File(Uri.parse(savedUri).getPath()).getName();
                String ok = "{\"ok\":true,\"id\":\"" + escapeJson(fileName) + "\",\"count\":" + count + "}";
                sendBytes(rawOut, "200 OK", "application/json; charset=utf-8",
                        ok.getBytes(StandardCharsets.UTF_8), "no-store");
                return;
            }

            if ("POST".equals(method) && "/api/select".equals(path)) {
                File f = resolveSafeWallpaperFile(params.get("id"));
                if (f == null || !f.exists()) {
                    sendJsonError(rawOut, "404 Not Found", "Wallpaper not found");
                    return;
                }
                final String uri = f.toURI().toString();
                uiHandler.post(() -> listener.onWallpaperSelected(uri));
                sendBytes(rawOut, "200 OK", "application/json; charset=utf-8",
                        "{\"ok\":true}".getBytes(StandardCharsets.UTF_8), "no-store");
                return;
            }

            if ("POST".equals(method) && "/api/delete".equals(path)) {
                File f = resolveSafeWallpaperFile(params.get("id"));
                if (f == null) {
                    sendJsonError(rawOut, "404 Not Found", "Wallpaper not found");
                    return;
                }
                final String uri = f.toURI().toString();
                uiHandler.post(() -> listener.onWallpaperDeleted(uri));
                sendBytes(rawOut, "200 OK", "application/json; charset=utf-8",
                        "{\"ok\":true}".getBytes(StandardCharsets.UTF_8), "no-store");
                return;
            }

            if ("POST".equals(method) && "/api/slideshow".equals(path)) {
                int min = 0;
                try { min = Integer.parseInt(params.getOrDefault("min", "0")); } catch (Exception ignored) {}
                final int clamped = (min == 5 || min == 15 || min == 30 || min == 60 || min == 360) ? min : 0;
                uiHandler.post(() -> listener.onSlideshowChanged(clamped));
                sendBytes(rawOut, "200 OK", "application/json; charset=utf-8",
                        ("{\"ok\":true,\"slideshowMin\":" + clamped + "}").getBytes(StandardCharsets.UTF_8), "no-store");
                return;
            }

            if ("GET".equals(method) && "/api/studio".equals(path)) {
                String json = invokeOnUi(() -> listener.onStudioStateRequested(), "{}");
                sendBytes(rawOut, "200 OK", "application/json; charset=utf-8",
                        json.getBytes(StandardCharsets.UTF_8), "no-store");
                return;
            }

            if ("POST".equals(method) && "/api/studio".equals(path)) {
                if (contentLength > 0 && contentLength <= 16384) {
                    byte[] body = readExactBytes(rawIn, contentLength);
                    String form = new String(body, StandardCharsets.UTF_8);
                    params.putAll(parseQuery(form));
                }
                final Map<String, String> actionParams = new HashMap<>(params);
                String json = invokeOnUi(() -> listener.onStudioAction(actionParams), "{\"ok\":false}");
                sendBytes(rawOut, "200 OK", "application/json; charset=utf-8",
                        json.getBytes(StandardCharsets.UTF_8), "no-store");
                return;
            }

            if ("GET".equals(method) && "/api/backup/export".equals(path)) {
                String json = invokeOnUi(() -> listener.onBackupExportRequested(), "{}");
                sendAttachment(rawOut, "200 OK", "application/json; charset=utf-8",
                        "luma-home-backup.json", json.getBytes(StandardCharsets.UTF_8));
                return;
            }

            if ("POST".equals(method) && "/api/backup/import".equals(path)) {
                if (contentLength <= 0 || contentLength > 512 * 1024) {
                    sendJsonError(rawOut, "400 Bad Request", "Invalid backup file size");
                    return;
                }
                byte[] body = readExactBytes(rawIn, contentLength);
                final String backupJson = new String(body, StandardCharsets.UTF_8);
                String res = invokeOnUi(() -> listener.onBackupImportRequested(backupJson),
                        "{\"ok\":false,\"error\":\"Backup restore failed\"}");
                sendBytes(rawOut, "200 OK", "application/json; charset=utf-8",
                        res.getBytes(StandardCharsets.UTF_8), "no-store");
                return;
            }

            sendJsonError(rawOut, "404 Not Found", "Unknown endpoint");
        } catch (Exception ignored) {}
    }

    private synchronized String saveUploadedWallpaper(byte[] rawBytes) {
        if (rawBytes == null || rawBytes.length < 32) return null;
        int[] size=wallpaperSize();
        int targetWidth=size[0],targetHeight=size[1];
        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.length, bounds);
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null;

        boolean isJpeg = (rawBytes[0] & 0xFF) == 0xFF && (rawBytes[1] & 0xFF) == 0xD8;
        byte[] finalJpeg = null;

        if (isJpeg && bounds.outWidth == targetWidth && bounds.outHeight == targetHeight && rawBytes.length <= 3_500_000) {
            finalJpeg = rawBytes;
        } else {
            int sample = 1;
            while ((bounds.outWidth / (sample * 2)) >= targetWidth && (bounds.outHeight / (sample * 2)) >= targetHeight) {
                sample *= 2;
            }
            BitmapFactory.Options opts = new BitmapFactory.Options();
            opts.inSampleSize = Math.max(1, sample);
            opts.inPreferredConfig = Bitmap.Config.RGB_565;
            opts.inDither = true;
            Bitmap decoded = BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.length, opts);
            if (decoded == null) return null;
            Bitmap target = null;
            try {
                target = Bitmap.createBitmap(targetWidth, targetHeight, Bitmap.Config.RGB_565);
                Canvas cv = new Canvas(target);
                cv.drawColor(0xFF0B101A);
                float scale = Math.max((float)targetWidth / decoded.getWidth(), (float)targetHeight / decoded.getHeight());
                float dw = decoded.getWidth() * scale;
                float dh = decoded.getHeight() * scale;
                RectF dst = new RectF((targetWidth - dw) / 2f, (targetHeight - dh) / 2f, (targetWidth + dw) / 2f, (targetHeight + dh) / 2f);
                cv.drawBitmap(decoded, null, dst, new Paint(Paint.FILTER_BITMAP_FLAG));
                decoded.recycle();
                decoded = null;
                ByteArrayOutputStream bos = new ByteArrayOutputStream(512 * 1024);
                target.compress(Bitmap.CompressFormat.JPEG, 92, bos);
                finalJpeg = bos.toByteArray();
            } finally {
                if (decoded != null && !decoded.isRecycled()) decoded.recycle();
                if (target != null && !target.isRecycled()) target.recycle();
            }
        }

        File dir = wallpapersDir(context);
        String name = "wp-" + System.currentTimeMillis() + "-" + (100 + new SecureRandom().nextInt(900)) + ".jpg";
        File outFile = new File(dir, name);
        try (FileOutputStream fos = new FileOutputStream(outFile)) {
            fos.write(finalJpeg);
            fos.flush();
        } catch (IOException e) {
            return null;
        }

        String newUri = outFile.toURI().toString();
        List<String> gallery = new ArrayList<>();
        for (File existing : listSavedFiles(context, store)) {
            gallery.add(existing.toURI().toString());
        }
        gallery.add(0, newUri);

        while (gallery.size() > MAX_GALLERY_ITEMS) {
            String removedUri = gallery.remove(gallery.size() - 1);
            try {
                File old = new File(Uri.parse(removedUri).getPath());
                if (old.exists()) old.delete();
            } catch (Exception ignored) {}
        }
        store.list("wallpaper_gallery", gallery);
        return newUri;
    }

    private String buildGalleryJson() {
        List<File> files = listSavedFiles(context, store);
        String activeBg = store.value("background", "app_glow");
        String activeUri = "photo".equals(activeBg) ? store.value("background_image", "") : "";
        String activeId = "";
        if (!activeUri.isEmpty()) {
            try { activeId = new File(Uri.parse(activeUri).getPath()).getName(); } catch (Exception ignored) {}
        }
        int slideshowMin = store.number("wallpaper_interval_min", 0);
        StringBuilder sb = new StringBuilder(512);
        sb.append("{\"active\":\"").append(escapeJson(activeId)).append("\",");
        sb.append("\"slideshowMin\":").append(slideshowMin).append(",\"items\":[");
        for (int i = 0; i < files.size(); i++) {
            File f = files.get(i);
            if (i > 0) sb.append(',');
            sb.append("{\"id\":\"").append(escapeJson(f.getName())).append("\",\"kb\":")
              .append(Math.max(1, f.length() / 1024)).append('}');
        }
        sb.append("]}");
        return sb.toString();
    }

    private File resolveSafeWallpaperFile(String id) {
        if (id == null || id.isEmpty() || !id.matches("^[A-Za-z0-9._-]+$")) return null;
        File dir = wallpapersDir(context);
        File candidate = new File(dir, id);
        try {
            if (!candidate.getParentFile().getCanonicalPath().equals(dir.getCanonicalPath())) return null;
        } catch (IOException e) {
            return null;
        }
        return candidate;
    }

    private static String findLanIpv4() {
        String fallback = null;
        try {
            Enumeration<NetworkInterface> nets = NetworkInterface.getNetworkInterfaces();
            if (nets == null) return null;
            for (NetworkInterface nif : Collections.list(nets)) {
                if (!nif.isUp() || nif.isLoopback() || nif.isVirtual()) continue;
                String name = nif.getName().toLowerCase(Locale.ROOT);
                if (name.startsWith("dummy") || name.startsWith("tun") || name.startsWith("ppp") || name.startsWith("rmnet")) continue;
                for (InetAddress addr : Collections.list(nif.getInetAddresses())) {
                    if (addr instanceof Inet4Address && !addr.isLoopbackAddress() && addr.isSiteLocalAddress()) {
                        String ip = addr.getHostAddress();
                        if (name.startsWith("wlan") || name.startsWith("eth") || name.startsWith("en")) {
                            return ip;
                        }
                        if (fallback == null) fallback = ip;
                    }
                }
            }
        } catch (Exception ignored) {}
        return fallback;
    }

    private static String randomToken(int len) {
        SecureRandom rng = new SecureRandom();
        StringBuilder sb = new StringBuilder(len);
        for (int i = 0; i < len; i++) {
            sb.append(TOKEN_CHARS.charAt(rng.nextInt(TOKEN_CHARS.length())));
        }
        return sb.toString();
    }

    private static String readAsciiLine(InputStream in) throws IOException {
        ByteArrayOutputStream buf = new ByteArrayOutputStream(128);
        int c;
        while ((c = in.read()) != -1) {
            if (c == '\n') break;
            if (c != '\r' && buf.size() < 4096) buf.write(c);
        }
        if (c == -1 && buf.size() == 0) return null;
        return new String(buf.toByteArray(), StandardCharsets.US_ASCII);
    }

    private static byte[] readExactBytes(InputStream in, int length) throws IOException {
        byte[] data = new byte[length];
        int off = 0;
        while (off < length) {
            int n = in.read(data, off, length - off);
            if (n < 0) throw new IOException("Premature EOF");
            off += n;
        }
        return data;
    }

    private static byte[] readFileBytes(File f) throws IOException {
        byte[] buf = new byte[(int) f.length()];
        try (FileInputStream fis = new FileInputStream(f)) {
            int off = 0;
            while (off < buf.length) {
                int n = fis.read(buf, off, buf.length - off);
                if (n < 0) break;
                off += n;
            }
        }
        return buf;
    }

    private static Map<String, String> parseQuery(String q) {
        Map<String, String> map = new HashMap<>();
        if (q == null || q.isEmpty()) return map;
        for (String pair : q.split("&")) {
            int eq = pair.indexOf('=');
            try {
                if (eq > 0) {
                    map.put(URLDecoder.decode(pair.substring(0, eq), "UTF-8"),
                            URLDecoder.decode(pair.substring(eq + 1), "UTF-8"));
                } else if (!pair.isEmpty()) {
                    map.put(URLDecoder.decode(pair, "UTF-8"), "");
                }
            } catch (Exception ignored) {}
        }
        return map;
    }

    private static void sendJsonError(OutputStream out, String status, String msg) throws IOException {
        byte[] body = ("{\"ok\":false,\"error\":\"" + escapeJson(msg) + "\"}").getBytes(StandardCharsets.UTF_8);
        sendBytes(out, status, "application/json; charset=utf-8", body, "no-store");
    }

    private static void sendBytes(OutputStream out, String status, String contentType, byte[] body, String cache) throws IOException {
        sendBytesInternal(out, status, contentType, body, cache, false);
    }

    private static void sendFile(OutputStream out, String status, String contentType, File file, String cache) throws IOException {
        long len = file.length();
        StringBuilder hdr = new StringBuilder(256);
        hdr.append("HTTP/1.1 ").append(status).append("\r\n");
        hdr.append("Content-Type: ").append(contentType).append("\r\n");
        hdr.append("Content-Length: ").append(len).append("\r\n");
        if (cache != null) hdr.append("Cache-Control: ").append(cache).append("\r\n");
        hdr.append("Connection: close\r\n\r\n");
        out.write(hdr.toString().getBytes(StandardCharsets.US_ASCII));
        byte[] buf = new byte[16384];
        try (FileInputStream fis = new FileInputStream(file)) {
            int n;
            while ((n = fis.read(buf)) > 0) {
                out.write(buf, 0, n);
            }
        }
        out.flush();
    }

    private static void sendBytesCors(OutputStream out, String status, String contentType, byte[] body, String cache) throws IOException {
        sendBytesInternal(out, status, contentType, body, cache, true, null);
    }

    private static void sendAttachment(OutputStream out, String status, String contentType, String filename, byte[] body) throws IOException {
        sendBytesInternal(out, status, contentType, body, "no-store", false,
                "attachment; filename=\"" + filename + "\"");
    }

    private static void sendBytesInternal(OutputStream out, String status, String contentType, byte[] body, String cache, boolean cors) throws IOException {
        sendBytesInternal(out, status, contentType, body, cache, cors, null);
    }

    private static void sendBytesInternal(OutputStream out, String status, String contentType, byte[] body, String cache, boolean cors, String disposition) throws IOException {
        StringBuilder hdr = new StringBuilder(360);
        hdr.append("HTTP/1.1 ").append(status).append("\r\n");
        hdr.append("Content-Type: ").append(contentType).append("\r\n");
        hdr.append("Content-Length: ").append(body.length).append("\r\n");
        if (cache != null) hdr.append("Cache-Control: ").append(cache).append("\r\n");
        if (disposition != null) hdr.append("Content-Disposition: ").append(disposition).append("\r\n");
        if (cors) {
            hdr.append("Access-Control-Allow-Origin: *\r\n");
            hdr.append("Access-Control-Allow-Methods: GET, POST, OPTIONS\r\n");
            hdr.append("Access-Control-Allow-Headers: Content-Type\r\n");
            hdr.append("Access-Control-Allow-Private-Network: true\r\n");
        }
        hdr.append("Connection: close\r\n\r\n");
        out.write(hdr.toString().getBytes(StandardCharsets.US_ASCII));
        if (body.length > 0) out.write(body);
        out.flush();
    }

    private interface UiSupplier {
        String get();
    }

    private String invokeOnUi(UiSupplier supplier, String fallback) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            try { return supplier.get(); } catch (Throwable t) { return fallback; }
        }
        final String[] holder = {fallback};
        final java.util.concurrent.CountDownLatch latch = new java.util.concurrent.CountDownLatch(1);
        uiHandler.post(() -> {
            try {
                holder[0] = supplier.get();
            } catch (Throwable ignored) {
            } finally {
                latch.countDown();
            }
        });
        try {
            latch.await(2500, java.util.concurrent.TimeUnit.MILLISECONDS);
        } catch (InterruptedException ignored) {}
        return holder[0];
    }

    private static String escapeJson(String s) {
        if (s == null) return "";
        return s.replace("\\", "\\\\").replace("\"", "\\\"");
    }

    private String buildWebAppHtml() {
        int[] size = wallpaperSize();
        return "<!doctype html>\n"
            + "<html lang='en'><head><meta charset='utf-8'>\n"
            + "<meta name='viewport' content='width=device-width,initial-scale=1,maximum-scale=1,user-scalable=no,viewport-fit=cover'>\n"
            + "<meta name='theme-color' content='#F5F5F7'>\n"
            + "<title>Luma Studio</title>\n"
            + "<style>\n"
            + ":root{\n"
            + "  --bg:#F5F5F7; --card:#FFFFFF; --subtle:#F2F2F7; --track:#E5E5EA;\n"
            + "  --ink:#1D1D1F; --ink2:#6E6E73; --ink3:#86868B;\n"
            + "  --accent:#0071E3; --accent-soft:rgba(0,113,227,.10); --accent-ring:rgba(0,113,227,.26);\n"
            + "  --green:#34C759; --green-soft:rgba(52,199,89,.12); --amber:#FF9F0A; --red:#FF3B30;\n"
            + "  --line:rgba(0,0,0,.07); --shadow:0 2px 14px rgba(0,0,0,.045),0 1px 2px rgba(0,0,0,.03);\n"
            + "}\n"
            + "*{box-sizing:border-box;-webkit-tap-highlight-color:transparent}\n"
            + "html,body{margin:0;padding:0;width:100%;max-width:100%;overflow-x:hidden;background:var(--bg);color:var(--ink);\n"
            + "  font-family:-apple-system,BlinkMacSystemFont,'SF Pro Display','SF Pro Text','Segoe UI',Roboto,Helvetica,Arial,sans-serif;\n"
            + "  -webkit-font-smoothing:antialiased;-moz-osx-font-smoothing:grayscale}\n"
            + "body{min-height:100vh;padding-bottom:76px}\n"
            + ".topbar{position:sticky;top:0;z-index:40;background:rgba(245,245,247,.86);backdrop-filter:saturate(180%) blur(20px);-webkit-backdrop-filter:saturate(180%) blur(20px);\n"
            + "  border-bottom:1px solid var(--line);padding:12px 14px 10px}\n"
            + ".topbar-in{max-width:520px;margin:0 auto;width:100%}\n"
            + ".brand-row{display:flex;align-items:center;justify-content:space-between;gap:8px;margin-bottom:11px}\n"
            + ".brand{display:flex;align-items:center;gap:10px;min-width:0;flex:1}\n"
            + ".brand-mark{width:34px;height:34px;border-radius:10px;background:linear-gradient(145deg,#1D1D1F,#3A3A3C);color:#fff;\n"
            + "  display:flex;align-items:center;justify-content:center;box-shadow:0 4px 10px rgba(0,0,0,.14);flex-shrink:0}\n"
            + ".brand-t{font-size:17.5px;font-weight:700;letter-spacing:-.025em;line-height:1.15;color:var(--ink)}\n"
            + ".brand-s{font-size:12px;color:var(--ink2);font-weight:500;margin-top:1px;display:flex;align-items:center;gap:5px;white-space:nowrap;overflow:hidden;text-overflow:ellipsis}\n"
            + ".top-actions{display:flex;align-items:center;gap:6px;flex-shrink:0}\n"
            + ".badge{display:inline-flex;align-items:center;gap:6px;padding:5px 10px;border-radius:99px;\n"
            + "  background:var(--card);border:1px solid var(--line);color:var(--ink);font-size:12px;font-weight:600;\n"
            + "  box-shadow:0 1px 3px rgba(0,0,0,.04);transition:.2s;cursor:default;white-space:nowrap}\n"
            + ".badge.warn{background:#FFF8EB;border-color:rgba(255,159,10,.35);color:#9A5B00}\n"
            + ".badge.err{background:#FFF2F1;border-color:rgba(255,59,48,.35);color:#C62828;cursor:pointer}\n"
            + ".dot{width:7px;height:7px;border-radius:50%;background:var(--green);box-shadow:0 0 0 3px var(--green-soft);animation:pulse 2.2s infinite}\n"
            + ".badge.warn .dot{background:var(--amber);box-shadow:0 0 0 3px rgba(255,159,10,.18)}\n"
            + ".badge.err .dot{background:var(--red);box-shadow:0 0 0 3px rgba(255,59,48,.16);animation:none}\n"
            + "@keyframes pulse{0%,100%{opacity:1;transform:scale(1)}50%{opacity:.55;transform:scale(.88)}}\n"
            + ".mdns-btn{display:none;align-items:center;gap:4px;padding:5px 9px;border-radius:99px;border:1px solid var(--accent-ring);\n"
            + "  background:var(--accent-soft);color:var(--accent);font-size:11px;font-weight:600;text-decoration:none;white-space:nowrap}\n"
            + ".tabs{display:grid;grid-template-columns:repeat(3,minmax(0,1fr));gap:3px;padding:3px;border-radius:12px;background:#E8E8ED;width:100%}\n"
            + ".tab{display:flex;align-items:center;justify-content:center;gap:5px;padding:8px 4px;border-radius:9.5px;border:none;min-width:0;\n"
            + "  background:transparent;color:var(--ink2);font-size:12.5px;font-weight:600;cursor:pointer;transition:.2s cubic-bezier(.4,0,.2,1);white-space:nowrap}\n"
            + ".tab svg{width:14px;height:14px;opacity:.72;transition:.2s;flex-shrink:0}\n"
            + ".tab.on{background:var(--card);color:var(--ink);box-shadow:0 2px 6px rgba(0,0,0,.09),0 1px 1px rgba(0,0,0,.04)}\n"
            + ".tab.on svg{opacity:1;color:var(--accent)}\n"
            + ".wrap{max-width:520px;width:100%;margin:0 auto;padding:14px 14px 0}\n"
            + ".pane{display:none;animation:fadeIn .2s ease}.pane.on{display:block}\n"
            + "@keyframes fadeIn{from{opacity:0;transform:translateY(4px)}to{opacity:1;transform:none}}\n"
            + ".reconn{display:none;margin-bottom:16px;padding:14px 16px;border-radius:18px;background:var(--card);\n"
            + "  border:1px solid rgba(255,159,10,.38);box-shadow:var(--shadow)}\n"
            + ".reconn.show{display:block}\n"
            + ".reconn-top{display:flex;align-items:center;justify-content:space-between;gap:12px}\n"
            + ".reconn-t{font-size:14px;font-weight:700;color:var(--ink)}\n"
            + ".reconn-s{font-size:12.5px;color:var(--ink2);margin-top:2px;line-height:1.35}\n"
            + ".reconn-btn{padding:8px 14px;border-radius:99px;border:none;background:var(--accent);color:#fff;\n"
            + "  font-size:12.5px;font-weight:600;cursor:pointer;flex-shrink:0}\n"
            + ".reconn-btn:disabled{opacity:.55}\n"
            + ".reconn-bar{height:4px;border-radius:99px;background:var(--track);overflow:hidden;margin-top:11px}\n"
            + ".reconn-fg{height:100%;width:0%;background:linear-gradient(90deg,var(--amber),var(--accent),var(--green));transition:width .18s}\n"
            + ".sec-hdr{display:flex;align-items:baseline;justify-content:space-between;padding:0 6px;margin:20px 0 8px}\n"
            + ".sec-hdr:first-child{margin-top:2px}\n"
            + ".sec-title{font-size:11.5px;font-weight:600;letter-spacing:.05em;text-transform:uppercase;color:var(--ink3)}\n"
            + ".sec-meta{font-size:12px;font-weight:600;color:var(--accent)}\n"
            + ".studio-card{background:var(--card);border-radius:20px;padding:15px;border:1px solid var(--line);box-shadow:var(--shadow);width:100%;min-width:0}\n"
            + ".sub-label{font-size:12px;font-weight:600;color:var(--ink2);margin:14px 0 8px;display:flex;justify-content:space-between;align-items:center}\n"
            + ".sub-label:first-child{margin-top:0}\n"
            + ".sub-val{font-variant-numeric:tabular-nums;color:var(--accent);font-weight:700}\n"
            + ".divider{height:1px;background:var(--line);margin:14px 0}\n"
            + ".scene-grid{display:grid;grid-template-columns:repeat(2,minmax(0,1fr));gap:9px;width:100%}\n"
            + ".scene-btn{position:relative;text-align:left;padding:12px;border-radius:16px;border:1.5px solid var(--line);min-width:0;\n"
            + "  background:#FAFAFC;color:var(--ink);cursor:pointer;transition:.18s cubic-bezier(.4,0,.2,1)}\n"
            + ".scene-btn:active,.pill:active,.seg button:active,.shape-btn:active,.drop-btn:active,.mini-btn:active,.act-btn:active{transform:scale(.97)}\n"
            + ".scene-btn.on{background:#FFFFFF;border-color:var(--accent);box-shadow:0 4px 16px rgba(0,113,227,.14)}\n"
            + ".scene-swatch{width:100%;height:24px;border-radius:8px;margin-bottom:9px;position:relative;overflow:hidden;border:1px solid rgba(0,0,0,.06)}\n"
            + ".sw-day{background:linear-gradient(135deg,#60A5FA 0%,#FDE68A 62%,#FB923C 100%)}\n"
            + ".sw-cin{background:linear-gradient(135deg,#0B0E17 0%,#1E293B 65%,#334155 100%)}\n"
            + ".sw-stu{background:linear-gradient(135deg,#7C2D12 0%,#D97706 58%,#FDE68A 100%)}\n"
            + ".sw-cyb{background:linear-gradient(135deg,#1E1B4B 0%,#0284C7 55%,#38BDF8 100%)}\n"
            + ".scene-check{position:absolute;top:9px;right:9px;width:20px;height:20px;border-radius:50%;background:var(--accent);color:#fff;\n"
            + "  display:none;align-items:center;justify-content:center;font-size:11px;font-weight:700;box-shadow:0 2px 6px rgba(0,113,227,.35)}\n"
            + ".scene-btn.on .scene-check{display:flex}\n"
            + ".scene-t{font-size:14px;font-weight:700;letter-spacing:-.015em;margin-bottom:2px;color:var(--ink)}\n"
            + ".scene-d{font-size:11px;color:var(--ink2);line-height:1.35}\n"
            + ".btn-row{display:grid;grid-template-columns:repeat(2,minmax(0,1fr));gap:8px;margin-top:12px;width:100%}\n"
            + ".act-btn{display:flex;align-items:center;justify-content:center;gap:6px;padding:10px 10px;border-radius:12px;min-width:0;\n"
            + "  border:1px solid var(--line);background:var(--subtle);color:var(--ink);font-size:12.5px;font-weight:600;cursor:pointer;transition:.16s;white-space:nowrap}\n"
            + ".act-btn.primary{background:var(--accent);border-color:transparent;color:#fff}\n"
            + ".act-btn.danger{color:var(--red)}\n"
            + ".sel{width:100%;max-width:190px;padding:7px 10px;border-radius:10px;border:1px solid var(--line);background:var(--subtle);\n"
            + "  color:var(--ink);font-size:12.5px;font-weight:600;outline:none;cursor:pointer}\n"
            + ".sel.wide{max-width:none;padding:10px 12px;font-size:13.5px}\n"
            + ".sel:focus{background:#fff;border-color:var(--accent);box-shadow:0 0 0 3px var(--accent-soft)}\n"
            + ".preset-row{display:flex;align-items:center;justify-content:space-between;gap:8px;padding:9px 0;border-bottom:1px solid var(--line)}\n"
            + ".preset-row:last-child{border-bottom:none;padding-bottom:2px}\n"
            + ".preset-meta{min-width:0;flex:1}\n"
            + ".preset-name{font-size:13.5px;font-weight:700;color:var(--ink);white-space:nowrap;overflow:hidden;text-overflow:ellipsis}\n"
            + ".preset-sub{font-size:11px;color:var(--ink2);white-space:nowrap;overflow:hidden;text-overflow:ellipsis;margin-top:1px}\n"
            + ".kmap-row{display:flex;align-items:center;justify-content:space-between;gap:10px;padding:10px 0;border-bottom:1px solid var(--line)}\n"
            + ".kmap-row:first-child{padding-top:2px}\n"
            + ".kmap-row:last-child{border-bottom:none;padding-bottom:2px}\n"
            + ".kmap-info{min-width:0;flex:1}\n"
            + ".kmap-lbl{font-size:13.5px;font-weight:600;color:var(--ink)}\n"
            + ".kmap-hint{font-size:11px;color:var(--ink2);margin-top:1px}\n"
            + ".seg{display:flex;gap:3px;padding:3px;border-radius:11px;background:var(--subtle);width:100%}\n"
            + ".seg button{flex:1;min-width:0;padding:8px 4px;border-radius:8.5px;border:none;background:transparent;color:var(--ink2);\n"
            + "  font-size:12px;font-weight:600;cursor:pointer;transition:.18s;white-space:nowrap;overflow:hidden;text-overflow:ellipsis}\n"
            + ".seg button.on{background:var(--card);color:var(--ink);box-shadow:0 1px 5px rgba(0,0,0,.09)}\n"
            + ".pills{display:flex;flex-wrap:wrap;gap:7px}\n"
            + ".pill{display:inline-flex;align-items:center;gap:6px;padding:7px 11.5px;border-radius:99px;\n"
            + "  border:1px solid var(--line);background:var(--subtle);color:var(--ink);font-size:12.5px;font-weight:600;cursor:pointer;transition:.16s}\n"
            + ".pill.on{background:var(--accent);border-color:var(--accent);color:#fff;box-shadow:0 3px 10px rgba(0,113,227,.24)}\n"
            + ".pdot{width:9px;height:9px;border-radius:50%;flex-shrink:0;border:1px solid rgba(0,0,0,.12)}\n"
            + ".pill.on .pdot{border-color:rgba(255,255,255,.7)}\n"
            + ".shape-grid{display:grid;grid-template-columns:repeat(3,minmax(0,1fr));gap:6px;width:100%}\n"
            + ".shape-btn{display:flex;align-items:center;gap:5px;padding:8px 7px;border-radius:11px;border:1px solid var(--line);min-width:0;width:100%;\n"
            + "  background:#FAFAFC;color:var(--ink);font-size:11.5px;font-weight:600;cursor:pointer;transition:.16s}\n"
            + ".shape-btn svg{width:15px;height:15px;flex-shrink:0;color:var(--ink2)}\n"
            + ".shape-btn span{overflow:hidden;text-overflow:ellipsis;white-space:nowrap;min-width:0}\n"
            + ".shape-btn.on{background:var(--accent-soft);border-color:var(--accent);color:var(--accent)}\n"
            + ".shape-btn.on svg{color:var(--accent)}\n"
            + ".slider-wrap{padding:4px 0 2px}\n"
            + "input[type=range]{-webkit-appearance:none;appearance:none;width:100%;height:5px;border-radius:99px;background:var(--track);outline:none}\n"
            + "input[type=range]::-webkit-slider-thumb{-webkit-appearance:none;appearance:none;width:24px;height:24px;border-radius:50%;\n"
            + "  background:#fff;border:1px solid rgba(0,0,0,.1);box-shadow:0 2px 8px rgba(0,0,0,.20);cursor:pointer}\n"
            + ".toggle-row{display:flex;align-items:center;justify-content:space-between;gap:12px;padding:12px 0;border-bottom:1px solid var(--line)}\n"
            + ".toggle-row > div:first-child{min-width:0;flex:1}\n"
            + ".toggle-row:first-child{padding-top:2px}\n"
            + ".toggle-row:last-child{border-bottom:none;padding-bottom:2px}\n"
            + ".toggle-lbl{font-size:14.5px;font-weight:600;color:var(--ink);letter-spacing:-.01em}\n"
            + ".toggle-sub{font-size:12px;color:var(--ink2);margin-top:2px;line-height:1.3}\n"
            + ".switch{position:relative;display:inline-block;width:51px;height:31px;flex-shrink:0}\n"
            + ".switch input{opacity:0;width:0;height:0}\n"
            + ".slider{position:absolute;cursor:pointer;inset:0;background:#E5E5EA;border-radius:31px;transition:.24s cubic-bezier(.4,0,.2,1)}\n"
            + ".slider:before{position:absolute;content:'';height:27px;width:27px;left:2px;bottom:2px;background:#fff;border-radius:50%;\n"
            + "  transition:.24s cubic-bezier(.4,0,.2,1);box-shadow:0 2px 6px rgba(0,0,0,.18),0 0 1px rgba(0,0,0,.08)}\n"
            + "input:checked + .slider{background:var(--green)}\n"
            + "input:checked + .slider:before{transform:translateX(20px)}\n"
            + ".snd-group{margin-top:11px}\n"
            + ".snd-group:first-of-type{margin-top:4px}\n"
            + ".snd-cat{font-size:10.5px;font-weight:700;letter-spacing:.06em;text-transform:uppercase;color:var(--ink3);margin-bottom:6px}\n"
            + ".drop-btn{display:flex;flex-direction:column;align-items:center;justify-content:center;width:100%;margin-top:14px;\n"
            + "  padding:28px 18px;border-radius:18px;border:1.5px dashed rgba(0,113,227,.34);background:#F8FBFF;\n"
            + "  color:var(--ink);cursor:pointer;text-align:center;transition:.18s}\n"
            + ".drop-btn:hover{background:#F0F7FF;border-color:var(--accent)}\n"
            + ".drop-badge{width:48px;height:48px;border-radius:14px;background:var(--accent-soft);color:var(--accent);\n"
            + "  display:flex;align-items:center;justify-content:center;margin-bottom:10px}\n"
            + ".drop-title{font-size:16px;font-weight:700;letter-spacing:-.015em;color:var(--ink)}\n"
            + ".drop-hint{font-size:12.5px;color:var(--ink2);margin-top:4px;line-height:1.4}\n"
            + ".prog{display:none;margin-top:14px}\n"
            + ".bar-bg{height:6px;border-radius:99px;background:var(--track);overflow:hidden}\n"
            + ".bar-fg{height:100%;width:0%;background:linear-gradient(90deg,var(--accent),var(--green));transition:width .2s}\n"
            + ".prog-txt{font-size:12.5px;color:var(--ink2);margin-top:7px;text-align:center;font-weight:600}\n"
            + ".grid{display:grid;grid-template-columns:repeat(2,minmax(0,1fr));gap:10px;margin-top:4px;width:100%}\n"
            + ".card{position:relative;aspect-ratio:16/9;border-radius:14px;overflow:hidden;border:2px solid transparent;\n"
            + "  background:var(--subtle);cursor:pointer;transition:.18s;box-shadow:0 2px 8px rgba(0,0,0,.07)}\n"
            + ".card:active{transform:scale(.97)}\n"
            + ".card.active{border-color:var(--accent);box-shadow:0 4px 16px rgba(0,113,227,.22)}\n"
            + ".card img{width:100%;height:100%;object-fit:cover;display:block}\n"
            + ".live-tag{position:absolute;left:7px;bottom:7px;padding:3px 9px;border-radius:99px;\n"
            + "  background:rgba(255,255,255,.92);backdrop-filter:blur(8px);color:var(--ink);font-size:10.5px;font-weight:700;\n"
            + "  box-shadow:0 2px 8px rgba(0,0,0,.18)}\n"
            + ".del-btn{position:absolute;top:6px;right:6px;width:26px;height:26px;border-radius:50%;border:none;\n"
            + "  background:rgba(29,29,31,.72);backdrop-filter:blur(6px);color:#fff;font-size:15px;line-height:26px;text-align:center;cursor:pointer}\n"
            + ".empty{color:var(--ink3);font-size:13.5px;text-align:center;padding:20px 8px 10px;line-height:1.45}\n"
            + ".inp-row{display:flex;gap:8px}\n"
            + ".inp{flex:1;min-width:0;padding:11px 14px;border-radius:12px;border:1px solid var(--line);background:var(--subtle);\n"
            + "  color:var(--ink);font-size:14px;outline:none;transition:.18s}\n"
            + ".inp:focus{background:#fff;border-color:var(--accent);box-shadow:0 0 0 3px var(--accent-soft)}\n"
            + ".app-row{display:flex;align-items:center;justify-content:space-between;gap:8px;padding:11px 0;border-bottom:1px solid var(--line)}\n"
            + ".app-row:first-child{padding-top:2px}\n"
            + ".app-row:last-child{border-bottom:none;padding-bottom:2px}\n"
            + ".app-name{font-size:14.5px;font-weight:600;color:var(--ink);flex:1;min-width:0;overflow:hidden;text-overflow:ellipsis;white-space:nowrap;\n"
            + "  display:flex;align-items:center;gap:7px}\n"
            + ".pin-dot{width:7px;height:7px;border-radius:50%;background:var(--accent);flex-shrink:0}\n"
            + ".app-btns{display:flex;gap:5px;flex-shrink:0}\n"
            + ".mini-btn{padding:6px 10px;border-radius:9px;border:1px solid var(--line);background:var(--subtle);\n"
            + "  color:var(--ink);font-size:12px;font-weight:600;cursor:pointer;transition:.15s}\n"
            + ".mini-btn.pin{border-color:transparent;background:var(--accent-soft);color:var(--accent)}\n"
            + ".mini-btn.primary{border-color:transparent;background:var(--accent);color:#fff;padding:0 16px;border-radius:12px;font-size:13.5px}\n"
            + ".toast{position:fixed;left:50%;bottom:24px;transform:translateX(-50%) translateY(8px);padding:11px 20px;border-radius:99px;\n"
            + "  background:rgba(29,29,31,.92);backdrop-filter:blur(16px);-webkit-backdrop-filter:blur(16px);color:#fff;font-size:13.5px;\n"
            + "  font-weight:600;box-shadow:0 12px 28px rgba(0,0,0,.22);opacity:0;pointer-events:none;transition:.22s cubic-bezier(.4,0,.2,1);z-index:99;white-space:nowrap}\n"
            + ".toast.show{opacity:1;transform:translateX(-50%) translateY(0)}\n"
            + "</style></head><body>\n"
            + "<div class='topbar'><div class='topbar-in'>\n"
            + "  <div class='brand-row'>\n"
            + "    <div class='brand'>\n"
            + "      <div class='brand-mark'><svg width='18' height='18' viewBox='0 0 24 24' fill='none' stroke='currentColor' stroke-width='2' stroke-linecap='round' stroke-linejoin='round'><path d='M12 3l2.2 6.8L21 12l-6.8 2.2L12 21l-2.2-6.8L3 12l6.8-2.2z'/></svg></div>\n"
            + "      <div><div class='brand-t'>Luma Studio</div><div class='brand-s'><span>" + escapeJson(token) + "</span><span>·</span><span>Live TV Control</span></div></div>\n"
            + "    </div>\n"
            + "    <div class='top-actions'>\n"
            + "      <a id='mdnsBtn' class='mdns-btn' href='#'>" + escapeJson(mdnsHostname) + " ↗</a>\n"
            + "      <div id='connBadge' class='badge' onclick='if(this.classList.contains(\"err\"))findTvOnNetwork(true)'><span class='dot'></span><span id='connTxt'>Live</span></div>\n"
            + "    </div>\n"
            + "  </div>\n"
            + "  <div class='tabs'>\n"
            + "    <button id='tabBtn0' class='tab on' onclick='switchTab(0)'><svg viewBox='0 0 24 24' fill='none' stroke='currentColor' stroke-width='2' stroke-linecap='round' stroke-linejoin='round'><circle cx='12' cy='12' r='3'/><path d='M12 2v3m0 14v3M4.93 4.93l2.12 2.12m9.9 9.9l2.12 2.12M2 12h3m14 0h3M4.93 19.07l2.12-2.12m9.9-9.9l2.12-2.12'/></svg>Studio</button>\n"
            + "    <button id='tabBtn1' class='tab' onclick='switchTab(1)'><svg viewBox='0 0 24 24' fill='none' stroke='currentColor' stroke-width='2' stroke-linecap='round' stroke-linejoin='round'><rect x='3' y='5' width='18' height='14' rx='3'/><circle cx='8.5' cy='10.5' r='1.5'/><path d='M21 16l-5-5-7 7'/></svg>Wallpapers</button>\n"
            + "    <button id='tabBtn2' class='tab' onclick='switchTab(2)'><svg viewBox='0 0 24 24' fill='none' stroke='currentColor' stroke-width='2' stroke-linecap='round' stroke-linejoin='round'><rect x='3' y='3' width='7' height='7' rx='2'/><rect x='14' y='3' width='7' height='7' rx='2'/><rect x='3' y='14' width='7' height='7' rx='2'/><rect x='14' y='14' width='7' height='7' rx='2'/></svg>TV &amp; Remote</button>\n"
            + "  </div>\n"
            + "</div></div>\n"
            + "<div class='wrap'>\n"
            + "  <div id='reconnBox' class='reconn'>\n"
            + "    <div class='reconn-top'>\n"
            + "      <div><div id='reconnTitle' class='reconn-t'>Connection to TV lost</div><div id='reconnSub' class='reconn-s'>Tap Find TV to scan your local Wi-Fi automatically.</div></div>\n"
            + "      <button id='reconnBtn' class='reconn-btn' onclick='findTvOnNetwork(true)'>Find TV</button>\n"
            + "    </div>\n"
            + "    <div class='reconn-bar'><div id='reconnFg' class='reconn-fg'></div></div>\n"
            + "  </div>\n"
            + "  <div id='pane0' class='pane on'>\n"
            + "    <div class='sec-hdr'><span class='sec-title'>Living-Room Scenes &amp; Presets</span><span id='sceneActiveLbl' class='sec-meta'></span></div>\n"
            + "    <div class='studio-card'>\n"
            + "      <div class='scene-grid' id='sceneGrid'>\n"
            + "        <button class='scene-btn' data-s='daylight' onclick=\"applyScene('daylight')\"><div class='scene-swatch sw-day'></div><span class='scene-check'>✓</span><div class='scene-t'>Daylight</div><div class='scene-d'>Dynamic sky · Warm glass</div></button>\n"
            + "        <button class='scene-btn' data-s='cinema' onclick=\"applyScene('cinema')\"><div class='scene-swatch sw-cin'></div><span class='scene-check'>✓</span><div class='scene-t'>Cinema OLED</div><div class='scene-d'>Pitch black · Smoked glass</div></button>\n"
            + "        <button class='scene-btn' data-s='study' onclick=\"applyScene('study')\"><div class='scene-swatch sw-stu'></div><span class='scene-check'>✓</span><div class='scene-t'>Warm Study</div><div class='scene-d'>Ember glow · Rosewood audio</div></button>\n"
            + "        <button class='scene-btn' data-s='cyber' onclick=\"applyScene('cyber')\"><div class='scene-swatch sw-cyb'></div><span class='scene-check'>✓</span><div class='scene-t'>Liquid Cyber</div><div class='scene-d'>Refraction glass · Crystal audio</div></button>\n"
            + "      </div>\n"
            + "      <div class='divider'></div>\n"
            + "      <div class='sub-label'><span>Saved Custom Presets</span><span id='presetCountLbl' class='sub-val'>0</span></div>\n"
            + "      <div class='inp-row' style='margin-bottom:8px'>\n"
            + "        <input id='presetNameInp' class='inp' placeholder='Preset name (e.g. Movie Night)'>\n"
            + "        <button class='mini-btn primary' onclick='saveNamedPreset()'>Save</button>\n"
            + "      </div>\n"
            + "      <div id='presetsList'></div>\n"
            + "      <div class='divider'></div>\n"
            + "      <div class='toggle-row'>\n"
            + "        <div><div class='toggle-lbl'>Day / Night Auto-Shift</div><div class='toggle-sub'>Daylight at 06:00 · Cinema OLED at 19:30</div></div>\n"
            + "        <label class='switch'><input id='autoSceneSw' type='checkbox' onchange=\"toggleFlag('scene_auto_day_night')\"><span class='slider'></span></label>\n"
            + "      </div>\n"
            + "    </div>\n"
            + "    <div class='sec-hdr'><span class='sec-title'>Atmosphere &amp; Theme</span></div>\n"
            + "    <div class='studio-card'>\n"
            + "      <div class='sub-label'><span>Background</span></div>\n"
            + "      <div class='pills' id='bgPills'>\n"
            + "        <button class='pill' data-v='app_glow' onclick=\"setPref('background','app_glow')\"><span class='pdot' style='background:linear-gradient(135deg,#38BDF8,#A78BFA)'></span>App Glow</button>\n"
            + "        <button class='pill' data-v='sky' onclick=\"setPref('background','sky')\"><span class='pdot' style='background:linear-gradient(135deg,#60A5FA,#F59E0B)'></span>Dynamic Sky</button>\n"
            + "        <button class='pill' data-v='ember' onclick=\"setPref('background','ember')\"><span class='pdot' style='background:#EA580C'></span>Ember</button>\n"
            + "        <button class='pill' data-v='midnight' onclick=\"setPref('background','midnight')\"><span class='pdot' style='background:#4F46E5'></span>Midnight</button>\n"
            + "        <button class='pill' data-v='ocean' onclick=\"setPref('background','ocean')\"><span class='pdot' style='background:#0284C7'></span>Ocean</button>\n"
            + "        <button class='pill' data-v='forest' onclick=\"setPref('background','forest')\"><span class='pdot' style='background:#059669'></span>Forest</button>\n"
            + "        <button class='pill' data-v='solid_black' onclick=\"setPref('background','solid_black')\"><span class='pdot' style='background:#111'></span>OLED Black</button>\n"
            + "        <button class='pill' data-v='photo' onclick=\"setPref('background','photo')\"><span class='pdot' style='background:linear-gradient(135deg,#EC4899,#F59E0B)'></span>Phone Photo</button>\n"
            + "      </div>\n"
            + "      <div class='sub-label'><span>Menu Palette</span></div>\n"
            + "      <div class='seg' id='themePills'>\n"
            + "        <button data-v='wallpaper' onclick=\"setPref('theme','wallpaper')\">From Wallpaper</button>\n"
            + "        <button data-v='warm' onclick=\"setPref('theme','warm')\">Warm Glass</button>\n"
            + "        <button data-v='cool' onclick=\"setPref('theme','cool')\">Cool Slate</button>\n"
            + "      </div>\n"
            + "      <div class='sub-label'><span>Adaptive Menu Tint</span><span id='tintVal' class='sub-val'>75%</span></div>\n"
            + "      <div class='slider-wrap'><input id='tintRange' type='range' min='0' max='100' step='5' value='75' onchange=\"setNum('color_intensity',this.value)\" oninput=\"document.getElementById('tintVal').textContent=this.value+'%'\"></div>\n"
            + "      <div class='divider'></div>\n"
            + "      <div class='sub-label'><span>Background Treatment</span></div>\n"
            + "      <div id='treatmentPills'>\n"
            + "        <div class='snd-group'><div class='snd-cat'>Optical &amp; Depth</div><div class='pills'>\n"
            + "          <button class='pill' data-v='none' onclick=\"setPref('background_treatment','none')\">None</button>\n"
            + "          <button class='pill' data-v='dim' onclick=\"setPref('background_treatment','dim')\">Classic Dim</button>\n"
            + "          <button class='pill' data-v='blur' onclick=\"setPref('background_treatment','blur')\">Frosted Silk</button>\n"
            + "          <button class='pill' data-v='depth_split' onclick=\"setPref('background_treatment','depth_split')\">Depth Split</button>\n"
            + "          <button class='pill' data-v='vignette' onclick=\"setPref('background_treatment','vignette')\">Cinema Vignette</button>\n"
            + "          <button class='pill' data-v='scrim' onclick=\"setPref('background_treatment','scrim')\">Horizon Scrim</button>\n"
            + "          <button class='pill' data-v='studio' onclick=\"setPref('background_treatment','studio')\">Studio Glass</button>\n"
            + "        </div></div>\n"
            + "        <div class='snd-group'><div class='snd-cat'>Lighting &amp; Stage</div><div class='pills'>\n"
            + "          <button class='pill' data-v='letterbox' onclick=\"setPref('background_treatment','letterbox')\">Letterbox Cinema</button>\n"
            + "          <button class='pill' data-v='spotlight' onclick=\"setPref('background_treatment','spotlight')\">Spotlight Focus</button>\n"
            + "          <button class='pill' data-v='ambient_wash' onclick=\"setPref('background_treatment','ambient_wash')\">Ambient Wash</button>\n"
            + "          <button class='pill' data-v='aurora_veil' onclick=\"setPref('background_treatment','aurora_veil')\">Aurora Veil</button>\n"
            + "          <button class='pill' data-v='radial_halo' onclick=\"setPref('background_treatment','radial_halo')\">Gallery Halo</button>\n"
            + "        </div></div>\n"
            + "        <div class='snd-group'><div class='snd-cat'>Film &amp; Color Grades</div><div class='pills'>\n"
            + "          <button class='pill' data-v='noir' onclick=\"setPref('background_treatment','noir')\">Monochrome Noir</button>\n"
            + "          <button class='pill' data-v='editorial' onclick=\"setPref('background_treatment','editorial')\">Muted Editorial</button>\n"
            + "          <button class='pill' data-v='midnight' onclick=\"setPref('background_treatment','midnight')\">Midnight Indigo</button>\n"
            + "          <button class='pill' data-v='amber' onclick=\"setPref('background_treatment','amber')\">Warm Amber</button>\n"
            + "          <button class='pill' data-v='emerald' onclick=\"setPref('background_treatment','emerald')\">Forest Emerald</button>\n"
            + "          <button class='pill' data-v='duotone' onclick=\"setPref('background_treatment','duotone')\">Obsidian Duotone</button>\n"
            + "          <button class='pill' data-v='teal_orange' onclick=\"setPref('background_treatment','teal_orange')\">Hollywood Blockbuster</button>\n"
            + "          <button class='pill' data-v='kodachrome' onclick=\"setPref('background_treatment','kodachrome')\">Vintage Slide</button>\n"
            + "          <button class='pill' data-v='polaroid' onclick=\"setPref('background_treatment','polaroid')\">Instant Matte</button>\n"
            + "          <button class='pill' data-v='sepia' onclick=\"setPref('background_treatment','sepia')\">Archival Sepia</button>\n"
            + "          <button class='pill' data-v='cyber_neon' onclick=\"setPref('background_treatment','cyber_neon')\">Neo-Tokyo Neon</button>\n"
            + "          <button class='pill' data-v='bleach_bypass' onclick=\"setPref('background_treatment','bleach_bypass')\">Bleach Bypass</button>\n"
            + "          <button class='pill' data-v='velvia' onclick=\"setPref('background_treatment','velvia')\">Chroma Vivid</button>\n"
            + "          <button class='pill' data-v='vintage_fade' onclick=\"setPref('background_treatment','vintage_fade')\">Sun-Faded 70s</button>\n"
            + "        </div></div>\n"
            + "        <div class='snd-group'><div class='snd-cat'>Negative &amp; Artistic</div><div class='pills'>\n"
            + "          <button class='pill' data-v='negative' onclick=\"setPref('background_treatment','negative')\">Color Negative</button>\n"
            + "          <button class='pill' data-v='mono_negative' onclick=\"setPref('background_treatment','mono_negative')\">Silver Negative</button>\n"
            + "          <button class='pill' data-v='cyanotype' onclick=\"setPref('background_treatment','cyanotype')\">Prussian Cyanotype</button>\n"
            + "          <button class='pill' data-v='infrared' onclick=\"setPref('background_treatment','infrared')\">Aerochrome Infrared</button>\n"
            + "        </div></div>\n"
            + "      </div>\n"
            + "      <div class='sub-label'><span>Treatment Intensity</span><span id='treatVal' class='sub-val'>0%</span></div>\n"
            + "      <div class='slider-wrap'><input id='treatRange' type='range' min='0' max='100' step='5' value='0' onchange=\"setNum('dimming',this.value)\" oninput=\"document.getElementById('treatVal').textContent=this.value+'%'\"></div>\n"
            + "      <div class='divider'></div>\n"
            + "      <div class='toggle-row'>\n"
            + "        <div><div class='toggle-lbl'>High Contrast Mode</div><div class='toggle-sub'>Crisp borders, bright labels &amp; vivid focus</div></div>\n"
            + "        <label class='switch'><input id='contrastSw' type='checkbox' onchange=\"toggleFlag('contrast')\"><span class='slider'></span></label>\n"
            + "      </div>\n"
            + "    </div>\n"
            + "    <div class='sec-hdr'><span class='sec-title'>Glass, Focus &amp; Optics</span></div>\n"
            + "    <div class='studio-card'>\n"
            + "      <div class='sub-label'><span>Surface Material</span></div>\n"
            + "      <div class='seg' id='surfaceStylePills'>\n"
            + "        <button data-v='glass' onclick=\"setPref('ui_surface_style','glass')\">Refraction</button>\n"
            + "        <button data-v='matte' onclick=\"setPref('ui_surface_style','matte')\">Matte Satin</button>\n"
            + "        <button data-v='solid' onclick=\"setPref('ui_surface_style','solid')\">Solid Obsidian</button>\n"
            + "      </div>\n"
            + "      <div class='sub-label'><span>Glass Frost Depth</span><span id='frostVal' class='sub-val'>0%</span></div>\n"
            + "      <div class='slider-wrap'><input id='frostRange' type='range' min='0' max='100' value='0' onchange=\"setNum('glass_frost',this.value)\" oninput=\"document.getElementById('frostVal').textContent=this.value+'%'\"></div>\n"
            + "      <div class='sub-label'><span>Specular Sheen</span></div>\n"
            + "      <div class='seg' id='sheenPills'>\n"
            + "        <button data-v='0' onclick=\"setNum('glass_sheen',0)\">None</button>\n"
            + "        <button data-v='1' onclick=\"setNum('glass_sheen',1)\">Subtle</button>\n"
            + "        <button data-v='2' onclick=\"setNum('glass_sheen',2)\">Balanced</button>\n"
            + "        <button data-v='3' onclick=\"setNum('glass_sheen',3)\">Bright</button>\n"
            + "      </div>\n"
            + "      <div class='divider'></div>\n"
            + "      <div class='toggle-row'>\n"
            + "        <div><div class='toggle-lbl'>Live Transition Glass</div><div class='toggle-sub'>Dynamic optical refraction across wallpaper shifts</div></div>\n"
            + "        <label class='switch'><input id='liveGlassSw' type='checkbox' onchange=\"toggleFlag('live_glass_transition')\"><span class='slider'></span></label>\n"
            + "      </div>\n"
            + "      <div class='toggle-row'>\n"
            + "        <div><div class='toggle-lbl'>Dock Spring Lens</div><div class='toggle-sub'>Fluid magnifying focus lens across dock icons</div></div>\n"
            + "        <label class='switch'><input id='dockSpringSw' type='checkbox' onchange=\"toggleFlag('dock_spring_lens')\"><span class='slider'></span></label>\n"
            + "      </div>\n"
            + "      <div class='divider'></div>\n"
            + "      <div class='sub-label'><span>Focus Motion Style</span></div>\n"
            + "      <div id='motionStylePills'>\n"
            + "        <div class='snd-group'><div class='snd-cat'>Travelling Physics</div><div class='pills'>\n"
            + "          <button class='pill' data-v='liquid' onclick=\"setPref('focus_motion_style','liquid')\">Liquid Spring</button>\n"
            + "          <button class='pill' data-v='tilt' onclick=\"setPref('focus_motion_style','tilt')\">Spatial Tilt</button>\n"
            + "          <button class='pill' data-v='mercury' onclick=\"setPref('focus_motion_style','mercury')\">Liquid Mercury</button>\n"
            + "          <button class='pill' data-v='silk' onclick=\"setPref('focus_motion_style','silk')\">Silk Drift</button>\n"
            + "          <button class='pill' data-v='arc' onclick=\"setPref('focus_motion_style','arc')\">Horizon Arc</button>\n"
            + "          <button class='pill' data-v='detent' onclick=\"setPref('focus_motion_style','detent')\">Tactile Detent</button>\n"
            + "          <button class='pill' data-v='levitate' onclick=\"setPref('focus_motion_style','levitate')\">Breathing Levitation</button>\n"
            + "          <button class='pill' data-v='whip' onclick=\"setPref('focus_motion_style','whip')\">Kinetic Whip</button>\n"
            + "          <button class='pill' data-v='magnetic' onclick=\"setPref('focus_motion_style','magnetic')\">Magnetic</button>\n"
            + "          <button class='pill' data-v='crisp' onclick=\"setPref('focus_motion_style','crisp')\">Crisp Glide</button>\n"
            + "        </div></div>\n"
            + "        <div class='snd-group'><div class='snd-cat'>Stationary &amp; Minimal</div><div class='pills'>\n"
            + "          <button class='pill' data-v='bloom' onclick=\"setPref('focus_motion_style','bloom')\">Aura Bloom</button>\n"
            + "          <button class='pill' data-v='soft' onclick=\"setPref('focus_motion_style','soft')\">Soft Lift</button>\n"
            + "          <button class='pill' data-v='classic' onclick=\"setPref('focus_motion_style','classic')\">Classic</button>\n"
            + "          <button class='pill' data-v='instant' onclick=\"setPref('focus_motion_style','instant')\">Instant</button>\n"
            + "        </div></div>\n"
            + "      </div>\n"
            + "      <div class='divider'></div>\n"
            + "      <div class='sub-label'><span>Focus Border Style</span></div>\n"
            + "      <div class='pills' id='borderFitPills'>\n"
            + "        <button class='pill' data-v='spaced' onclick=\"setPref('focus_border_fit','spaced')\">Spaced</button>\n"
            + "        <button class='pill' data-v='flush' onclick=\"setPref('focus_border_fit','flush')\">Flush</button>\n"
            + "        <button class='pill' data-v='double' onclick=\"setPref('focus_border_fit','double')\">Double Halo</button>\n"
            + "        <button class='pill' data-v='frosted' onclick=\"setPref('focus_border_fit','frosted')\">Frosted</button>\n"
            + "        <button class='pill' data-v='neon' onclick=\"setPref('focus_border_fit','neon')\">Neon Aura</button>\n"
            + "        <button class='pill' data-v='corners' onclick=\"setPref('focus_border_fit','corners')\">Corners</button>\n"
            + "        <button class='pill' data-v='dashed' onclick=\"setPref('focus_border_fit','dashed')\">Stitch</button>\n"
            + "        <button class='pill' data-v='prism' onclick=\"setPref('focus_border_fit','prism')\">Prism</button>\n"
            + "        <button class='pill' data-v='pill' onclick=\"setPref('focus_border_fit','pill')\">Minimal Pill</button>\n"
            + "      </div>\n"
            + "      <div class='sub-label'><span>Focus Glass Lens</span></div>\n"
            + "      <div class='seg' id='focusGlassPills'>\n"
            + "        <button data-v='full' onclick=\"setPref('focus_glass_style','full')\">Specular</button>\n"
            + "        <button data-v='rim' onclick=\"setPref('focus_glass_style','rim')\">Clean Rim</button>\n"
            + "        <button data-v='none' onclick=\"setPref('focus_glass_style','none')\">Glow Only</button>\n"
            + "      </div>\n"
            + "      <div class='sub-label'><span>Tile Focus Zoom</span></div>\n"
            + "      <div class='seg' id='focusZoomPills'>\n"
            + "        <button data-v='0' onclick=\"setNum('focus_zoom_mode',0)\">Subtle</button>\n"
            + "        <button data-v='1' onclick=\"setNum('focus_zoom_mode',1)\">Balanced</button>\n"
            + "        <button data-v='2' onclick=\"setNum('focus_zoom_mode',2)\">Bold</button>\n"
            + "      </div>\n"
            + "      <div class='sub-label'><span>Focus Glide Speed</span><span id='springSpeedVal' class='sub-val'>100%</span></div>\n"
            + "      <div class='slider-wrap'><input id='springSpeedRange' type='range' min='50' max='150' step='10' value='100' onchange=\"setNum('focus_spring_speed',this.value)\" oninput=\"document.getElementById('springSpeedVal').textContent=this.value+'%'\"></div>\n"
            + "    </div>\n"
            + "    <div class='sec-hdr'><span class='sec-title'>App Icons &amp; Home Rows</span></div>\n"
            + "    <div class='studio-card'>\n"
            + "      <div class='sub-label'><span>Icon Finish</span></div>\n"
            + "      <div class='pills' id='iconStylePills'>\n"
            + "        <button class='pill' data-v='brand' onclick=\"setPref('icon_style','brand')\">Brand</button>\n"
            + "        <button class='pill' data-v='minimalist' onclick=\"setPref('icon_style','minimalist')\">Minimalist</button>\n"
            + "        <button class='pill' data-v='glass' onclick=\"setPref('icon_style','glass')\">Glass</button>\n"
            + "        <button class='pill' data-v='dark' onclick=\"setPref('icon_style','dark')\">Dark</button>\n"
            + "        <button class='pill' data-v='paper' onclick=\"setPref('icon_style','paper')\">Paper</button>\n"
            + "        <button class='pill' data-v='monochrome' onclick=\"setPref('icon_style','monochrome')\">Monochrome</button>\n"
            + "        <button class='pill' data-v='outlined' onclick=\"setPref('icon_style','outlined')\">Outlined</button>\n"
            + "        <button class='pill' data-v='original' onclick=\"setPref('icon_style','original')\">Original</button>\n"
            + "      </div>\n"
            + "      <div class='sub-label'><span>Icon Shape</span></div>\n"
            + "      <div class='shape-grid' id='iconShapePills'>\n"
            + "        <button class='shape-btn' data-v='squircle' onclick=\"setPref('icon_shape','squircle')\"><svg viewBox='0 0 24 24' fill='none' stroke='currentColor' stroke-width='2'><rect x='3' y='3' width='18' height='18' rx='6'/></svg><span>Squircle</span></button>\n"
            + "        <button class='shape-btn' data-v='circle' onclick=\"setPref('icon_shape','circle')\"><svg viewBox='0 0 24 24' fill='none' stroke='currentColor' stroke-width='2'><circle cx='12' cy='12' r='9'/></svg><span>Circle</span></button>\n"
            + "        <button class='shape-btn' data-v='rounded' onclick=\"setPref('icon_shape','rounded')\"><svg viewBox='0 0 24 24' fill='none' stroke='currentColor' stroke-width='2'><rect x='3' y='3' width='18' height='18' rx='4'/></svg><span>Rounded</span></button>\n"
            + "        <button class='shape-btn' data-v='square' onclick=\"setPref('icon_shape','square')\"><svg viewBox='0 0 24 24' fill='none' stroke='currentColor' stroke-width='2'><rect x='3' y='3' width='18' height='18' rx='1.5'/></svg><span>Square</span></button>\n"
            + "        <button class='shape-btn' data-v='superellipse' onclick=\"setPref('icon_shape','superellipse')\"><svg viewBox='0 0 24 24' fill='none' stroke='currentColor' stroke-width='2'><path d='M12 3C18.5 3 21 5.5 21 12C21 18.5 18.5 21 12 21C5.5 21 3 18.5 3 12C3 5.5 5.5 3 12 3Z'/></svg><span>Superellipse</span></button>\n"
            + "        <button class='shape-btn' data-v='teardrop' onclick=\"setPref('icon_shape','teardrop')\"><svg viewBox='0 0 24 24' fill='none' stroke='currentColor' stroke-width='2'><path d='M12 3A9 9 0 0 0 3 12A9 9 0 0 0 12 21H19.5A1.5 1.5 0 0 0 21 19.5V12A9 9 0 0 0 12 3Z'/></svg><span>Teardrop</span></button>\n"
            + "        <button class='shape-btn' data-v='petal' onclick=\"setPref('icon_shape','petal')\"><svg viewBox='0 0 24 24' fill='none' stroke='currentColor' stroke-width='2'><path d='M5 3H14A7 7 0 0 1 21 10V19A2 2 0 0 1 19 21H10A7 7 0 0 1 3 14V5A2 2 0 0 1 5 3Z'/></svg><span>Petal</span></button>\n"
            + "        <button class='shape-btn' data-v='scallop' onclick=\"setPref('icon_shape','scallop')\"><svg viewBox='0 0 24 24' fill='none' stroke='currentColor' stroke-width='1.9'><path d='M12 2.5L14.5 4.8L17.9 4.5L18.9 7.8L21.5 10L20.5 13.3L21.5 16.5L18.4 18.1L17 21.1L13.7 20.5L12 22L10.3 20.5L7 21.1L5.6 18.1L2.5 16.5L3.5 13.3L2.5 10L5.1 7.8L6.1 4.5L9.5 4.8Z'/></svg><span>Scallop</span></button>\n"
            + "        <button class='shape-btn' data-v='hexagon' onclick=\"setPref('icon_shape','hexagon')\"><svg viewBox='0 0 24 24' fill='none' stroke='currentColor' stroke-width='2'><polygon points='12 2.5 20.2 7.2 20.2 16.8 12 21.5 3.8 16.8 3.8 7.2'/></svg><span>Hexagon</span></button>\n"
            + "        <button class='shape-btn' data-v='octagon' onclick=\"setPref('icon_shape','octagon')\"><svg viewBox='0 0 24 24' fill='none' stroke='currentColor' stroke-width='2'><polygon points='8.2 3 15.8 3 21 8.2 21 15.8 15.8 21 8.2 21 3 15.8 3 8.2'/></svg><span>Octagon</span></button>\n"
            + "        <button class='shape-btn' data-v='shield' onclick=\"setPref('icon_shape','shield')\"><svg viewBox='0 0 24 24' fill='none' stroke='currentColor' stroke-width='2'><path d='M5 4H19V12.5C19 17 15.5 19.8 12 21.2C8.5 19.8 5 17 5 12.5Z'/></svg><span>Shield</span></button>\n"
            + "        <button class='shape-btn' data-v='cushion' onclick=\"setPref('icon_shape','cushion')\"><svg viewBox='0 0 24 24' fill='none' stroke='currentColor' stroke-width='2'><path d='M12 3Q20.5 3.5 21 12Q20.5 20.5 12 21Q3.5 20.5 3 12Q3.5 3.5 12 3Z'/></svg><span>Cushion</span></button>\n"
            + "        <button class='shape-btn' data-v='landscape' onclick=\"setPref('icon_shape','landscape')\"><svg viewBox='0 0 24 24' fill='none' stroke='currentColor' stroke-width='2'><rect x='2' y='6' width='20' height='12' rx='3.5'/></svg><span>Landscape</span></button>\n"
            + "        <button class='shape-btn' data-v='poster' onclick=\"setPref('icon_shape','poster')\"><svg viewBox='0 0 24 24' fill='none' stroke='currentColor' stroke-width='2'><rect x='6' y='2.5' width='12' height='19' rx='3.5'/></svg><span>Poster</span></button>\n"
            + "        <button class='shape-btn' data-v='frameless' onclick=\"setPref('icon_shape','frameless')\"><svg viewBox='0 0 24 24' fill='none' stroke='currentColor' stroke-width='2' stroke-dasharray='3 3'><rect x='4' y='4' width='16' height='16' rx='5'/></svg><span>Frameless</span></button>\n"
            + "      </div>\n"
            + "      <div class='sub-label'><span>Icon Scale</span></div>\n"
            + "      <div class='seg' id='iconSizePills'>\n"
            + "        <button data-v='85' onclick=\"setNum('icon_size_pct',85)\">85%</button>\n"
            + "        <button data-v='100' onclick=\"setNum('icon_size_pct',100)\">100%</button>\n"
            + "        <button data-v='115' onclick=\"setNum('icon_size_pct',115)\">115%</button>\n"
            + "        <button data-v='130' onclick=\"setNum('icon_size_pct',130)\">130%</button>\n"
            + "      </div>\n"
            + "      <div class='divider'></div>\n"
            + "      <div class='toggle-row'>\n"
            + "        <div><div class='toggle-lbl'>Recent Shortcuts Row</div><div class='toggle-sub'>16:9 recently opened apps below Home</div></div>\n"
            + "        <label class='switch'><input id='recentsSw' type='checkbox' onchange=\"toggleFlag('recents')\"><span class='slider'></span></label>\n"
            + "      </div>\n"
            + "      <div class='toggle-row'>\n"
            + "        <div><div class='toggle-lbl'>Bottom Glass Dock</div><div class='toggle-sub'>Quick utility dock below Home rows</div></div>\n"
            + "        <label class='switch'><input id='dockSw' type='checkbox' onchange=\"toggleFlag('show_dock')\"><span class='slider'></span></label>\n"
            + "      </div>\n"
            + "      <div class='toggle-row'>\n"
            + "        <div><div class='toggle-lbl'>Focus Glow Halo</div><div class='toggle-sub'>Soft ambient glow behind the focused app</div></div>\n"
            + "        <label class='switch'><input id='glowSw' type='checkbox' onchange=\"toggleFlag('ambient_glow')\"><span class='slider'></span></label>\n"
            + "      </div>\n"
            + "      <div class='toggle-row'>\n"
            + "        <div><div class='toggle-lbl'>Always Show App Names</div><div class='toggle-sub'>Keep labels visible under Home icons</div></div>\n"
            + "        <label class='switch'><input id='labelsSw' type='checkbox' onchange=\"toggleFlag('labels')\"><span class='slider'></span></label>\n"
            + "      </div>\n"
            + "      <div class='divider'></div>\n"
            + "      <button class='act-btn' style='width:100%' onclick=\"studioAct({op:'copy_home_to_all'})\">Sync Home Style → All Apps</button>\n"
            + "    </div>\n"
            + "    <div class='sec-hdr'><span class='sec-title'>Clock &amp; Acoustic Profile</span></div>\n"
            + "    <div class='studio-card'>\n"
            + "      <div class='sub-label'><span>Clock Typography</span></div>\n"
            + "      <div class='pills' id='clockStylePills'>\n"
            + "        <button class='pill' data-v='modern' onclick=\"setPref('clock_style','modern')\">Modern</button>\n"
            + "        <button class='pill' data-v='editorial' onclick=\"setPref('clock_style','editorial')\">Editorial Serif</button>\n"
            + "        <button class='pill' data-v='condensed' onclick=\"setPref('clock_style','condensed')\">Cinema</button>\n"
            + "        <button class='pill' data-v='mono' onclick=\"setPref('clock_style','mono')\">Monospace</button>\n"
            + "        <button class='pill' data-v='thin' onclick=\"setPref('clock_style','thin')\">Ultra Light</button>\n"
            + "      </div>\n"
            + "      <div class='divider'></div>\n"
            + "      <div class='sub-label'><span>UI Sound Profile</span></div>\n"
            + "      <div id='soundPackPills'>\n"
            + "        <div class='snd-group'><div class='snd-cat'>Silent</div><div class='pills'><button class='pill' data-v='none' onclick=\"setPref('ui_sounds_pack','none')\">None (Silent)</button></div></div>\n"
            + "        <div class='snd-group'><div class='snd-cat'>Crystal &amp; Glass</div><div class='pills'>\n"
            + "          <button class='pill' data-v='glass' onclick=\"setPref('ui_sounds_pack','glass')\">Liquid Glass</button>\n"
            + "          <button class='pill' data-v='ice' onclick=\"setPref('ui_sounds_pack','ice')\">Arctic Frost</button>\n"
            + "          <button class='pill' data-v='ceramic' onclick=\"setPref('ui_sounds_pack','ceramic')\">Porcelain</button>\n"
            + "          <button class='pill' data-v='prism' onclick=\"setPref('ui_sounds_pack','prism')\">Prism Chime</button>\n"
            + "        </div></div>\n"
            + "        <div class='snd-group'><div class='snd-cat'>Organic &amp; Wood</div><div class='pills'>\n"
            + "          <button class='pill' data-v='wood' onclick=\"setPref('ui_sounds_pack','wood')\">Warm Wood</button>\n"
            + "          <button class='pill' data-v='bamboo' onclick=\"setPref('ui_sounds_pack','bamboo')\">Bamboo</button>\n"
            + "          <button class='pill' data-v='kalimba' onclick=\"setPref('ui_sounds_pack','kalimba')\">Kalimba</button>\n"
            + "          <button class='pill' data-v='harp' onclick=\"setPref('ui_sounds_pack','harp')\">Silk Harp</button>\n"
            + "          <button class='pill' data-v='pebble' onclick=\"setPref('ui_sounds_pack','pebble')\">River Stone</button>\n"
            + "        </div></div>\n"
            + "        <div class='snd-group'><div class='snd-cat'>Tactile &amp; Mechanical</div><div class='pills'>\n"
            + "          <button class='pill' data-v='pulse' onclick=\"setPref('ui_sounds_pack','pulse')\">Velvet Pulse</button>\n"
            + "          <button class='pill' data-v='mechanical' onclick=\"setPref('ui_sounds_pack','mechanical')\">Tactile Switch</button>\n"
            + "          <button class='pill' data-v='horology' onclick=\"setPref('ui_sounds_pack','horology')\">Swiss Crown</button>\n"
            + "          <button class='pill' data-v='shutter' onclick=\"setPref('ui_sounds_pack','shutter')\">Leica Shutter</button>\n"
            + "        </div></div>\n"
            + "        <div class='snd-group'><div class='snd-cat'>Console &amp; Synth</div><div class='pills'>\n"
            + "          <button class='pill' data-v='console' onclick=\"setPref('ui_sounds_pack','console')\">Living Room</button>\n"
            + "          <button class='pill' data-v='rhodes' onclick=\"setPref('ui_sounds_pack','rhodes')\">Velvet Keys</button>\n"
            + "          <button class='pill' data-v='analog' onclick=\"setPref('ui_sounds_pack','analog')\">Analog Warmth</button>\n"
            + "          <button class='pill' data-v='arcade' onclick=\"setPref('ui_sounds_pack','arcade')\">Micro Retro</button>\n"
            + "        </div></div>\n"
            + "        <div class='snd-group'><div class='snd-cat'>Zen &amp; Ambient</div><div class='pills'>\n"
            + "          <button class='pill' data-v='dew' onclick=\"setPref('ui_sounds_pack','dew')\">Dewdrop</button>\n"
            + "          <button class='pill' data-v='temple' onclick=\"setPref('ui_sounds_pack','temple')\">Bronze Bowl</button>\n"
            + "          <button class='pill' data-v='sonar' onclick=\"setPref('ui_sounds_pack','sonar')\">Deep Aurora</button>\n"
            + "        </div></div>\n"
            + "      </div>\n"
            + "    </div>\n"
            + "  </div>\n"
            + "  <div id='pane1' class='pane'>\n"
            + "    <div class='sec-hdr'><span class='sec-title'>Send Photos to TV</span></div>\n"
            + "    <div class='studio-card'>\n"
            + "      <div class='sub-label'><span>TV Framing</span></div>\n"
            + "      <div class='seg'>\n"
            + "        <button id='fitCover' class='on' onclick=\"setFit('cover')\">Fill TV (16:9)</button>\n"
            + "        <button id='fitContain' onclick=\"setFit('contain')\">Full Photo + Blur</button>\n"
            + "      </div>\n"
            + "      <input id='picker' type='file' accept='image/*' multiple hidden onchange='handleFiles(this.files)'>\n"
            + "      <div class='drop-btn' onclick=\"document.getElementById('picker').click()\">\n"
            + "        <div class='drop-badge'><svg width='24' height='24' viewBox='0 0 24 24' fill='none' stroke='currentColor' stroke-width='2' stroke-linecap='round' stroke-linejoin='round'><path d='M21 15v4a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2v-4'/><polyline points='17 8 12 3 7 8'/><line x1='12' y1='3' x2='12' y2='15'/></svg></div>\n"
            + "        <div class='drop-title'>Choose Photos to Send</div>\n"
            + "        <div class='drop-hint'>Camera Roll, Photos, or Files · Applies instantly on TV</div>\n"
            + "      </div>\n"
            + "      <div id='prog' class='prog'>\n"
            + "        <div class='bar-bg'><div id='bar' class='bar-fg'></div></div>\n"
            + "        <div id='progTxt' class='prog-txt'>Preparing…</div>\n"
            + "      </div>\n"
            + "    </div>\n"
            + "    <div class='sec-hdr'><span class='sec-title'>Slideshow Cadence</span></div>\n"
            + "    <div class='studio-card'>\n"
            + "      <div class='pills' id='slidePills'>\n"
            + "        <button class='pill' data-m='0' onclick='setSlide(0)'>Off</button>\n"
            + "        <button class='pill' data-m='5' onclick='setSlide(5)'>5 min</button>\n"
            + "        <button class='pill' data-m='15' onclick='setSlide(15)'>15 min</button>\n"
            + "        <button class='pill' data-m='30' onclick='setSlide(30)'>30 min</button>\n"
            + "        <button class='pill' data-m='60' onclick='setSlide(60)'>1 hr</button>\n"
            + "        <button class='pill' data-m='360' onclick='setSlide(360)'>6 hr</button>\n"
            + "      </div>\n"
            + "    </div>\n"
            + "    <div class='sec-hdr'><span class='sec-title'>TV Photo Library</span><span class='sec-meta'><span id='galCount'>0</span> saved</span></div>\n"
            + "    <div class='studio-card'>\n"
            + "      <div id='gallery'></div>\n"
            + "    </div>\n"
            + "  </div>\n"
            + "  <div id='pane2' class='pane'>\n"
            + "    <div class='sec-hdr'><span class='sec-title'>TV Remote Key Mapping</span><span class='sec-meta'>Global &amp; In-App</span></div>\n"
            + "    <div class='studio-card'>\n"
            + "      <div class='toggle-row'>\n"
            + "        <div><div class='toggle-lbl'>Work Globally Across All TV Apps</div><div class='toggle-sub'>Remap buttons even inside Netflix, YouTube &amp; HDMI apps</div></div>\n"
            + "        <label class='switch'><input id='keyMapGlobalSw' type='checkbox' onchange=\"toggleFlag('key_map_global')\"><span class='slider'></span></label>\n"
            + "      </div>\n"
            + "      <div class='divider'></div>\n"
            + "      <div id='keyMapList'></div>\n"
            + "      <div class='divider'></div>\n"
            + "      <button class='act-btn danger' style='width:100%' onclick='clearKeyMaps()'>Reset All Remote Keys</button>\n"
            + "    </div>\n"
            + "    <div class='sec-hdr'><span class='sec-title'>Idle Screensaver</span></div>\n"
            + "    <div class='studio-card'>\n"
            + "      <div class='sub-label'><span>Screensaver Style</span></div>\n"
            + "      <div class='seg' id='ssStylePills'>\n"
            + "        <button data-v='cinema' onclick=\"setPref('screensaver_style','cinema')\">Cinema Frame</button>\n"
            + "        <button data-v='minimal' onclick=\"setPref('screensaver_style','minimal')\">Minimal OLED</button>\n"
            + "      </div>\n"
            + "      <div class='sub-label'><span>Start After</span></div>\n"
            + "      <div class='pills' id='ssIdlePills'>\n"
            + "        <button class='pill' data-v='0' onclick=\"setNum('idle_clock_minutes',0)\">Off</button>\n"
            + "        <button class='pill' data-v='2' onclick=\"setNum('idle_clock_minutes',2)\">2 min</button>\n"
            + "        <button class='pill' data-v='5' onclick=\"setNum('idle_clock_minutes',5)\">5 min</button>\n"
            + "        <button class='pill' data-v='10' onclick=\"setNum('idle_clock_minutes',10)\">10 min</button>\n"
            + "        <button class='pill' data-v='15' onclick=\"setNum('idle_clock_minutes',15)\">15 min</button>\n"
            + "        <button class='pill' data-v='30' onclick=\"setNum('idle_clock_minutes',30)\">30 min</button>\n"
            + "      </div>\n"
            + "      <div class='sub-label'><span>Clock Position</span></div>\n"
            + "      <div class='seg' id='ssClockPosPills'>\n"
            + "        <button data-v='bottom_left' onclick=\"setPref('screensaver_clock_pos','bottom_left')\">Left</button>\n"
            + "        <button data-v='bottom_right' onclick=\"setPref('screensaver_clock_pos','bottom_right')\">Right</button>\n"
            + "        <button data-v='center' onclick=\"setPref('screensaver_clock_pos','center')\">Center</button>\n"
            + "        <button data-v='hidden' onclick=\"setPref('screensaver_clock_pos','hidden')\">Hidden</button>\n"
            + "      </div>\n"
            + "      <div class='sub-label'><span>Clock Glass Material</span></div>\n"
            + "      <div class='seg' id='ssClockSurfPills'>\n"
            + "        <button data-v='glass' onclick=\"setPref('screensaver_clock_surface_style','glass')\">Liquid</button>\n"
            + "        <button data-v='matte' onclick=\"setPref('screensaver_clock_surface_style','matte')\">Frosted</button>\n"
            + "        <button data-v='solid' onclick=\"setPref('screensaver_clock_surface_style','solid')\">Solid</button>\n"
            + "        <button data-v='system' onclick=\"setPref('screensaver_clock_surface_style','system')\">Match</button>\n"
            + "      </div>\n"
            + "      <div class='sub-label'><span>Photo Film &amp; Color Grade</span></div>\n"
            + "      <select id='ssGradeSel' class='sel wide' onchange=\"setPref('screensaver_photo_grade',this.value)\">\n"
            + "        <option value='match'>Match Home Treatment</option>\n"
            + "        <option value='none'>Natural (No Filter)</option>\n"
            + "        <optgroup label='Film &amp; Color Grades'>\n"
            + "          <option value='noir'>Monochrome Noir</option>\n"
            + "          <option value='editorial'>Muted Editorial</option>\n"
            + "          <option value='midnight'>Midnight Indigo</option>\n"
            + "          <option value='amber'>Warm Amber</option>\n"
            + "          <option value='emerald'>Forest Emerald</option>\n"
            + "          <option value='duotone'>Obsidian Duotone</option>\n"
            + "          <option value='teal_orange'>Hollywood Blockbuster</option>\n"
            + "          <option value='kodachrome'>Vintage Slide</option>\n"
            + "          <option value='polaroid'>Instant Matte</option>\n"
            + "          <option value='sepia'>Archival Sepia</option>\n"
            + "          <option value='cyber_neon'>Neo-Tokyo Neon</option>\n"
            + "          <option value='bleach_bypass'>Bleach Bypass</option>\n"
            + "          <option value='velvia'>Chroma Vivid</option>\n"
            + "          <option value='vintage_fade'>Sun-Faded 70s</option>\n"
            + "        </optgroup>\n"
            + "        <optgroup label='Negative &amp; Artistic'>\n"
            + "          <option value='negative'>Color Negative</option>\n"
            + "          <option value='mono_negative'>Silver Negative</option>\n"
            + "          <option value='cyanotype'>Prussian Cyanotype</option>\n"
            + "          <option value='infrared'>Aerochrome Infrared</option>\n"
            + "        </optgroup>\n"
            + "      </select>\n"
            + "      <div class='sub-label'><span>Night Dimming</span><span id='ssDimVal' class='sub-val'>15%</span></div>\n"
            + "      <div class='slider-wrap'><input id='ssDimRange' type='range' min='0' max='75' step='5' value='15' onchange=\"setNum('screensaver_dimming',this.value)\" oninput=\"document.getElementById('ssDimVal').textContent=this.value+'%'\"></div>\n"
            + "      <div class='divider'></div>\n"
            + "      <div class='toggle-row'>\n"
            + "        <div><div class='toggle-lbl'>Live Weather on Clock</div><div class='toggle-sub'>Show current temperature &amp; condition on screensaver</div></div>\n"
            + "        <label class='switch'><input id='ssWeatherSw' type='checkbox' onchange=\"toggleFlag('screensaver_show_weather')\"><span class='slider'></span></label>\n"
            + "      </div>\n"
            + "      <div class='divider'></div>\n"
            + "      <button class='act-btn primary' style='width:100%' onclick=\"studioAct({op:'preview_screensaver'})\">Preview Screensaver on TV</button>\n"
            + "    </div>\n"
            + "    <div class='sec-hdr'><span class='sec-title'>Quick Settings Overlay</span></div>\n"
            + "    <div class='studio-card'>\n"
            + "      <div class='sub-label'><span>Panel Layout</span></div>\n"
            + "      <div class='pills' id='qsLayoutPills'>\n"
            + "        <button class='pill' data-v='control_center' onclick=\"setPref('qs_layout','control_center')\">Control Center</button>\n"
            + "        <button class='pill' data-v='bento' onclick=\"setPref('qs_layout','bento')\">Bento Grid</button>\n"
            + "        <button class='pill' data-v='blade' onclick=\"setPref('qs_layout','blade')\">Side Blade</button>\n"
            + "        <button class='pill' data-v='compact' onclick=\"setPref('qs_layout','compact')\">Compact Strip</button>\n"
            + "        <button class='pill' data-v='expanded' onclick=\"setPref('qs_layout','expanded')\">Expanded 3×3</button>\n"
            + "      </div>\n"
            + "      <div class='sub-label'><span>Screen Edge</span></div>\n"
            + "      <div class='seg' id='qsPosPills'>\n"
            + "        <button data-v='right' onclick=\"setPref('qs_position','right')\">Right Edge</button>\n"
            + "        <button data-v='left' onclick=\"setPref('qs_position','left')\">Left Edge</button>\n"
            + "      </div>\n"
            + "      <div class='sub-label'><span>Overlay Surface</span></div>\n"
            + "      <div class='seg' id='qsStylePills'>\n"
            + "        <button data-v='liquid_glass' onclick=\"setPref('qs_style','liquid_glass')\">Liquid</button>\n"
            + "        <button data-v='frosted' onclick=\"setPref('qs_style','frosted')\">Frosted</button>\n"
            + "        <button data-v='adaptive' onclick=\"setPref('qs_style','adaptive')\">Adaptive</button>\n"
            + "        <button data-v='solid_dark' onclick=\"setPref('qs_style','solid_dark')\">Solid</button>\n"
            + "      </div>\n"
            + "      <div class='sub-label'><span>Overlay Frost Depth</span><span id='qsFrostVal' class='sub-val'>45%</span></div>\n"
            + "      <div class='slider-wrap'><input id='qsFrostRange' type='range' min='10' max='78' step='2' value='45' onchange=\"setNum('qs_frost',this.value)\" oninput=\"document.getElementById('qsFrostVal').textContent=this.value+'%'\"></div>\n"
            + "      <div class='divider'></div>\n"
            + "      <div class='toggle-row'>\n"
            + "        <div><div class='toggle-lbl'>Floating Glass Pane</div><div class='toggle-sub'>Rounded inset margin instead of edge-flush dock</div></div>\n"
            + "        <label class='switch'><input id='qsFloatSw' type='checkbox' onchange=\"toggleFlag('qs_floating')\"><span class='slider'></span></label>\n"
            + "      </div>\n"
            + "      <div class='toggle-row'>\n"
            + "        <div><div class='toggle-lbl'>Live Brightness Control</div><div class='toggle-sub'>Quick brightness bar inside overlay</div></div>\n"
            + "        <label class='switch'><input id='qsBrightSw' type='checkbox' onchange=\"toggleFlag('qs_live_brightness')\"><span class='slider'></span></label>\n"
            + "      </div>\n"
            + "      <div class='toggle-row'>\n"
            + "        <div><div class='toggle-lbl'>Status Pills</div><div class='toggle-sub'>Wi-Fi, Bluetooth &amp; time summary chips</div></div>\n"
            + "        <label class='switch'><input id='qsPillsSw' type='checkbox' onchange=\"toggleFlag('qs_status_pills')\"><span class='slider'></span></label>\n"
            + "      </div>\n"
            + "      <div class='toggle-row'>\n"
            + "        <div><div class='toggle-lbl'>Backdrop Scrim Dim</div><div class='toggle-sub'>Softly dim video behind Quick Settings</div></div>\n"
            + "        <label class='switch'><input id='qsScrimSw' type='checkbox' onchange=\"toggleFlag('qs_scrim')\"><span class='slider'></span></label>\n"
            + "      </div>\n"
            + "      <div class='divider'></div>\n"
            + "      <button class='act-btn' style='width:100%' onclick=\"studioAct({op:'preview_qs'})\">Toggle Quick Settings on TV</button>\n"
            + "    </div>\n"
            + "    <div class='sec-hdr'><span class='sec-title'>Backup &amp; Restore</span><span class='sec-meta'>Full JSON Config</span></div>\n"
            + "    <div class='studio-card'>\n"
            + "      <div class='toggle-sub' style='margin-bottom:12px'>Export your entire Luma Home configuration — presets, treatments, icons, Quick Settings, screensaver &amp; remote key mappings — or restore from a saved file.</div>\n"
            + "      <input id='backupFileInp' type='file' accept='.json,application/json' hidden onchange='importBackupFile(this.files)'>\n"
            + "      <div class='btn-row' style='margin-top:0'>\n"
            + "        <button class='act-btn primary' onclick='exportBackup()'>Download Backup</button>\n"
            + "        <button class='act-btn' onclick=\"document.getElementById('backupFileInp').click()\">Restore Backup</button>\n"
            + "      </div>\n"
            + "    </div>\n"
            + "    <div class='sec-hdr'><span class='sec-title'>Weather Location</span></div>\n"
            + "    <div class='studio-card'>\n"
            + "      <div class='inp-row'>\n"
            + "        <input id='cityInp' class='inp' placeholder='Auto-detect or enter city (e.g. Nairobi, London)'>\n"
            + "        <button class='mini-btn primary' onclick='saveCity()'>Save</button>\n"
            + "      </div>\n"
            + "    </div>\n"
            + "    <div class='sec-hdr'><span class='sec-title'>Home Row Apps</span><span class='sec-meta'>Pin, Reorder &amp; Rename</span></div>\n"
            + "    <div class='studio-card'>\n"
            + "      <div id='appsList'></div>\n"
            + "    </div>\n"
            + "  </div>\n"
            + "</div>\n"
            + "<div id='toast' class='toast'></div>\n"
            + "<script>\n"
            + "const TOKEN='" + escapeJson(token) + "';\n"
            + "const TV_IP='" + escapeJson(lanIp != null ? lanIp : "") + "';\n"
            + "const TV_PORT=" + boundPort + ";\n"
            + "const MDNS_HOST='" + escapeJson(mdnsHostname) + "';\n"
            + "const KEY_ACTIONS=[\n"
            + "  ['','Default (Unmapped)'],\n"
            + "  ['action:home','Go to Luma Home'],\n"
            + "  ['action:all_apps','Open All Apps'],\n"
            + "  ['action:quick_settings','Toggle Quick Settings'],\n"
            + "  ['action:luma_settings','Open Luma Settings'],\n"
            + "  ['action:screensaver','Start Screensaver'],\n"
            + "  ['action:inputs','HDMI Inputs Switcher'],\n"
            + "  ['action:toggle_dim','Toggle Night Dimmer'],\n"
            + "  ['action:toggle_sounds','Mute / Unmute UI Sounds'],\n"
            + "  ['action:cycle_scene','Cycle Next Scene / Preset']\n"
            + "];\n"
            + "try{if(TV_IP)localStorage.setItem('luma_last_ip',TV_IP);localStorage.setItem('luma_last_port',String(TV_PORT));}catch(e){}\n"
            + "let fitMode='cover';\n"
            + "let studioState={};\n"
            + "let scanningTv=false;\n"
            + "let failCount=0;\n"
            + "function escHtml(s){return String(s||'').replace(/&/g,'&amp;').replace(/</g,'&lt;').replace(/>/g,'&gt;').replace(/\"/g,'&quot;');}\n"
            + "function setConnUi(state,title,sub,pct){\n"
            + "  const b=document.getElementById('connBadge'),t=document.getElementById('connTxt'),r=document.getElementById('reconnBox');\n"
            + "  const rt=document.getElementById('reconnTitle'),rs=document.getElementById('reconnSub'),fg=document.getElementById('reconnFg'),btn=document.getElementById('reconnBtn');\n"
            + "  if(state==='ok'){\n"
            + "    b.className='badge'; t.textContent='Live'; r.classList.remove('show'); failCount=0;\n"
            + "  }else if(state==='search'){\n"
            + "    b.className='badge warn'; t.textContent='Searching…'; r.classList.add('show');\n"
            + "    rt.textContent=title||'Searching local network…'; rs.textContent=sub||'Checking mDNS & Wi-Fi devices';\n"
            + "    if(pct!==undefined) fg.style.width=Math.max(4,Math.min(100,pct))+'%';\n"
            + "    btn.disabled=true; btn.textContent='Scanning…';\n"
            + "  }else{\n"
            + "    b.className='badge err'; t.textContent='Offline'; r.classList.add('show');\n"
            + "    rt.textContent=title||'TV not found on this Wi-Fi'; rs.textContent=sub||'Make sure your TV is awake on the same Wi-Fi, or rescan the QR code.';\n"
            + "    fg.style.width='0%'; btn.disabled=false; btn.textContent='Find TV';\n"
            + "  }\n"
            + "}\n"
            + "async function probeOrigin(origin,timeoutMs){\n"
            + "  const ac=typeof AbortController!=='undefined'?new AbortController():null;\n"
            + "  const tid=ac?setTimeout(()=>ac.abort(),timeoutMs||800):null;\n"
            + "  try{\n"
            + "    const r=await fetch(origin+'/api/ping?t='+TOKEN,{mode:'cors',cache:'no-store',signal:ac?ac.signal:undefined});\n"
            + "    if(tid)clearTimeout(tid);\n"
            + "    if(!r.ok)return null;\n"
            + "    const d=await r.json();\n"
            + "    if(d&&d.ok&&d.app==='luma-home')return {origin,info:d};\n"
            + "  }catch(e){if(tid)clearTimeout(tid);}\n"
            + "  return null;\n"
            + "}\n"
            + "async function probeBatch(origins,timeoutMs){\n"
            + "  let found=null;\n"
            + "  await Promise.all(origins.map(async o=>{\n"
            + "    if(found)return;\n"
            + "    const res=await probeOrigin(o,timeoutMs);\n"
            + "    if(res&&!found)found=res;\n"
            + "  }));\n"
            + "  return found;\n"
            + "}\n"
            + "function onFoundTv(res){\n"
            + "  scanningTv=false;\n"
            + "  try{if(res.info&&res.info.ip)localStorage.setItem('luma_last_ip',res.info.ip);}catch(e){}\n"
            + "  if(res.origin===location.origin){\n"
            + "    setConnUi('ok'); showToast('Reconnected to Luma TV!'); loadStudio(); loadGallery();\n"
            + "  }else{\n"
            + "    setConnUi('search','Found Luma TV!','Switching to '+res.origin.replace('http://','')+'…',100);\n"
            + "    setTimeout(()=>{location.replace(res.origin+'/?t='+TOKEN);},260);\n"
            + "  }\n"
            + "}\n"
            + "async function findTvOnNetwork(manual){\n"
            + "  if(scanningTv)return;\n"
            + "  scanningTv=true;\n"
            + "  setConnUi('search','Searching for Luma TV…','Trying '+MDNS_HOST+' & recent ports…',10);\n"
            + "  const ports=[TV_PORT,8484,8485,8486].filter((v,i,a)=>v>0&&a.indexOf(v)===i);\n"
            + "  const phase1=[location.origin];\n"
            + "  ports.forEach(p=>phase1.push('http://'+MDNS_HOST+':'+p));\n"
            + "  const baseHost=location.hostname;\n"
            + "  ports.forEach(p=>{const u='http://'+baseHost+':'+p;if(phase1.indexOf(u)<0)phase1.push(u);});\n"
            + "  let hit=await probeBatch(phase1,1100);\n"
            + "  if(hit){onFoundTv(hit);return;}\n"
            + "  let seedIp=/^\\d+\\.\\d+\\.\\d+\\.\\d+$/.test(baseHost)?baseHost:TV_IP;\n"
            + "  if(!seedIp){try{seedIp=localStorage.getItem('luma_last_ip')||'';}catch(e){}}\n"
            + "  const m=seedIp&&seedIp.match(/^(\\d+\\.\\d+\\.\\d+)\\.(\\d+)$/);\n"
            + "  if(m){\n"
            + "    const prefix=m[1], lastOct=parseInt(m[2],10);\n"
            + "    const order=[];\n"
            + "    for(let d=1;d<=24;d++){\n"
            + "      if(lastOct+d<=254)order.push(lastOct+d);\n"
            + "      if(lastOct-d>=1)order.push(lastOct-d);\n"
            + "    }\n"
            + "    for(let o=1;o<=254;o++){if(o!==lastOct&&order.indexOf(o)<0)order.push(o);}\n"
            + "    const scanPort=ports[0]||8484;\n"
            + "    const batchSize=28;\n"
            + "    for(let i=0;i<order.length;i+=batchSize){\n"
            + "      const pct=18+Math.round((i/order.length)*80);\n"
            + "      setConnUi('search','Scanning Wi-Fi for Luma TV…','Checking '+prefix+'.x ('+pct+'%)',pct);\n"
            + "      const chunk=order.slice(i,i+batchSize).map(o=>'http://'+prefix+'.'+o+':'+scanPort);\n"
            + "      hit=await probeBatch(chunk,700);\n"
            + "      if(hit){onFoundTv(hit);return;}\n"
            + "    }\n"
            + "  }\n"
            + "  scanningTv=false;\n"
            + "  setConnUi('err','Luma TV not found','Ensure your TV is awake on the same Wi-Fi, then tap Find TV or rescan QR.');\n"
            + "}\n"
            + "async function checkConnection(autoFind){\n"
            + "  if(scanningTv)return;\n"
            + "  const hit=await probeOrigin(location.origin,2200);\n"
            + "  if(hit){\n"
            + "    if(failCount>0){setConnUi('ok');loadStudio();loadGallery();}\n"
            + "    failCount=0;\n"
            + "  }else{\n"
            + "    failCount++;\n"
            + "    if(autoFind||failCount>=2)findTvOnNetwork(false);\n"
            + "  }\n"
            + "}\n"
            + "async function probeMdnsLink(){\n"
            + "  if(location.hostname===MDNS_HOST)return;\n"
            + "  const mdnsOrigin='http://'+MDNS_HOST+':'+TV_PORT;\n"
            + "  const hit=await probeOrigin(mdnsOrigin,1500);\n"
            + "  if(hit){\n"
            + "    const btn=document.getElementById('mdnsBtn');\n"
            + "    btn.href=mdnsOrigin+'/?t='+TOKEN;\n"
            + "    btn.style.display='inline-flex';\n"
            + "  }\n"
            + "}\n"
            + "function switchTab(idx){\n"
            + "  for(let i=0;i<3;i++){\n"
            + "    document.getElementById('tabBtn'+i).className='tab'+(i===idx?' on':'');\n"
            + "    document.getElementById('pane'+i).className='pane'+(i===idx?' on':'');\n"
            + "  }\n"
            + "}\n"
            + "function setFit(m){\n"
            + "  fitMode=m;\n"
            + "  document.getElementById('fitCover').className=m==='cover'?'on':'';\n"
            + "  document.getElementById('fitContain').className=m==='contain'?'on':'';\n"
            + "}\n"
            + "function showToast(msg){\n"
            + "  const t=document.getElementById('toast');\n"
            + "  t.textContent=msg; t.classList.add('show');\n"
            + "  clearTimeout(window._tt); window._tt=setTimeout(()=>t.classList.remove('show'),2200);\n"
            + "}\n"
            + "async function studioAct(params,toastMsg){\n"
            + "  const body=Object.keys(params).map(k=>encodeURIComponent(k)+'='+encodeURIComponent(params[k])).join('&');\n"
            + "  try{\n"
            + "    const r=await fetch('/api/studio?t='+TOKEN,{method:'POST',headers:{'Content-Type':'application/x-www-form-urlencoded'},body});\n"
            + "    if(r.ok){\n"
            + "      setConnUi('ok');\n"
            + "      const d=await r.json();\n"
            + "      if(d.state)renderStudio(d.state);\n"
            + "      if(toastMsg||d.message)showToast(toastMsg||d.message);\n"
            + "    }\n"
            + "  }catch(e){findTvOnNetwork(false);}\n"
            + "}\n"
            + "function applyScene(s){studioAct({op:'scene',scene:s});}\n"
            + "function setPref(k,v){studioAct({op:'set',key:k,val:v},'Updated on TV');}\n"
            + "function setNum(k,v){studioAct({op:'num',key:k,val:v},'Updated on TV');}\n"
            + "function toggleFlag(k){studioAct({op:'toggle',key:k},'Updated on TV');}\n"
            + "function saveNamedPreset(){\n"
            + "  const inp=document.getElementById('presetNameInp');\n"
            + "  const name=inp?inp.value.trim():'';\n"
            + "  studioAct({op:'save_preset',name});\n"
            + "  if(inp)inp.value='';\n"
            + "}\n"
            + "function setKeyMap(code,action){studioAct({op:'set_key_map',code:String(code),action:action||''});}\n"
            + "function clearKeyMaps(){if(confirm('Reset all TV remote button mappings to default?'))studioAct({op:'clear_key_maps'});}\n"
            + "function exportBackup(){\n"
            + "  const a=document.createElement('a');\n"
            + "  a.href='/api/backup/export?t='+TOKEN;\n"
            + "  a.download='luma-home-backup.json';\n"
            + "  document.body.appendChild(a); a.click(); a.remove();\n"
            + "  showToast('Downloading Luma backup…');\n"
            + "}\n"
            + "async function importBackupFile(files){\n"
            + "  if(!files||!files.length)return;\n"
            + "  try{\n"
            + "    const txt=await files[0].text();\n"
            + "    const r=await fetch('/api/backup/import?t='+TOKEN,{method:'POST',headers:{'Content-Type':'application/json'},body:txt});\n"
            + "    const d=await r.json();\n"
            + "    if(d&&d.ok){\n"
            + "      if(d.state)renderStudio(d.state);\n"
            + "      showToast(d.message||'Backup restored on TV');\n"
            + "    }else{\n"
            + "      showToast((d&&d.error)||'Invalid backup file');\n"
            + "    }\n"
            + "  }catch(e){showToast('Could not restore backup file');}\n"
            + "  document.getElementById('backupFileInp').value='';\n"
            + "}\n"
            + "function saveCity(){const v=document.getElementById('cityInp').value.trim();studioAct({op:'city',city:v},v?'Weather set to '+v:'Weather set to Auto-detect');}\n"
            + "function renameApp(pkg,cur){const n=prompt('Rename app tile on TV (leave empty for original):',cur);if(n!==null)studioAct({op:'rename_app',pkg,name:n.trim()},'Renamed on TV');}\n"
            + "function renderStudio(s){\n"
            + "  studioState=s||{};\n"
            + "  document.getElementById('sceneActiveLbl').textContent=s.sceneLabel||'';\n"
            + "  document.querySelectorAll('#sceneGrid .scene-btn').forEach(b=>b.classList.toggle('on',b.dataset.s===s.activeScene));\n"
            + "  const mark=(id,val)=>document.querySelectorAll('#'+id+' [data-v]').forEach(b=>b.classList.toggle('on',String(b.dataset.v)===String(val)));\n"
            + "  mark('bgPills',s.background);\n"
            + "  mark('treatmentPills',s.backgroundTreatment);\n"
            + "  mark('themePills',s.theme);\n"
            + "  mark('surfaceStylePills',s.uiSurfaceStyle);\n"
            + "  mark('sheenPills',s.glassSheen);\n"
            + "  mark('motionStylePills',s.focusMotionStyle);\n"
            + "  mark('borderFitPills',s.focusBorderFit);\n"
            + "  mark('focusGlassPills',s.focusGlassStyle);\n"
            + "  mark('focusZoomPills',s.focusZoomMode);\n"
            + "  mark('iconStylePills',s.iconStyle);\n"
            + "  mark('iconShapePills',s.iconShape);\n"
            + "  mark('iconSizePills',s.iconSize);\n"
            + "  mark('clockStylePills',s.clockStyle);\n"
            + "  mark('soundPackPills',s.soundPack);\n"
            + "  mark('qsLayoutPills',s.qsLayout);\n"
            + "  mark('qsPosPills',s.qsPosition);\n"
            + "  mark('qsStylePills',s.qsStyle);\n"
            + "  mark('ssStylePills',s.screensaverStyle);\n"
            + "  mark('ssIdlePills',s.idleClockMinutes);\n"
            + "  mark('ssClockPosPills',s.screensaverClockPos);\n"
            + "  mark('ssClockSurfPills',s.screensaverClockSurface);\n"
            + "  if(s.glassFrost!==undefined){document.getElementById('frostRange').value=s.glassFrost;document.getElementById('frostVal').textContent=s.glassFrost+'%';}\n"
            + "  if(s.colorIntensity!==undefined){document.getElementById('tintRange').value=s.colorIntensity;document.getElementById('tintVal').textContent=s.colorIntensity+'%';}\n"
            + "  if(s.treatmentIntensity!==undefined){document.getElementById('treatRange').value=s.treatmentIntensity;document.getElementById('treatVal').textContent=s.treatmentIntensity+'%';}\n"
            + "  if(s.focusSpringSpeed!==undefined){document.getElementById('springSpeedRange').value=s.focusSpringSpeed;document.getElementById('springSpeedVal').textContent=s.focusSpringSpeed+'%';}\n"
            + "  if(s.qsFrost!==undefined){document.getElementById('qsFrostRange').value=s.qsFrost;document.getElementById('qsFrostVal').textContent=s.qsFrost+'%';}\n"
            + "  if(s.screensaverDimming!==undefined){document.getElementById('ssDimRange').value=s.screensaverDimming;document.getElementById('ssDimVal').textContent=s.screensaverDimming+'%';}\n"
            + "  const gs=document.getElementById('ssGradeSel'); if(gs&&s.screensaverPhotoGrade)gs.value=s.screensaverPhotoGrade;\n"
            + "  const setSw=(id,on)=>{const el=document.getElementById(id);if(el)el.checked=!!on;};\n"
            + "  setSw('autoSceneSw',s.autoDayNight);\n"
            + "  setSw('liveGlassSw',s.liveGlassTransition);\n"
            + "  setSw('dockSpringSw',s.dockSpringLens);\n"
            + "  setSw('recentsSw',s.recents);\n"
            + "  setSw('contrastSw',s.contrast);\n"
            + "  setSw('dockSw',s.showDock);\n"
            + "  setSw('glowSw',s.ambientGlow);\n"
            + "  setSw('labelsSw',s.labels);\n"
            + "  setSw('keyMapGlobalSw',s.keyMapGlobal);\n"
            + "  setSw('ssWeatherSw',s.screensaverShowWeather);\n"
            + "  setSw('qsFloatSw',s.qsFloating);\n"
            + "  setSw('qsBrightSw',s.qsLiveBrightness);\n"
            + "  setSw('qsPillsSw',s.qsStatusPills);\n"
            + "  setSw('qsScrimSw',s.qsScrim);\n"
            + "  const pl=document.getElementById('presetsList');\n"
            + "  const pc=document.getElementById('presetCountLbl');\n"
            + "  if(pl){\n"
            + "    const list=Array.isArray(s.presets)?s.presets:[];\n"
            + "    if(pc)pc.textContent=String(list.length);\n"
            + "    if(!list.length){\n"
            + "      pl.innerHTML=\"<div class='empty' style='padding:10px 4px'>No named presets saved yet — enter a name above to snapshot your current TV look.</div>\";\n"
            + "    }else{\n"
            + "      pl.innerHTML=list.map(p=>{\n"
            + "        const act=s.activeScene===('preset:'+p.id);\n"
            + "        const sid=escHtml(p.id).replace(/'/g,'');\n"
            + "        return `<div class='preset-row'><div class='preset-meta'><div class='preset-name'>${act?'✓ ':''}${escHtml(p.name)}</div><div class='preset-sub'>${escHtml(p.summary)}</div></div>`\n"
            + "          +`<div class='app-btns'><button class='mini-btn ${act?'pin':''}' onclick=\"studioAct({op:'apply_preset',id:'${sid}'})\">${act?'Active':'Apply'}</button>`\n"
            + "          +`<button class='mini-btn' onclick=\"studioAct({op:'delete_preset',id:'${sid}'})\">×</button></div></div>`;\n"
            + "      }).join('');\n"
            + "    }\n"
            + "  }\n"
            + "  const kl=document.getElementById('keyMapList');\n"
            + "  if(kl && Array.isArray(s.keyMappings)){\n"
            + "    const appOpts=(Array.isArray(s.apps)?s.apps:[]).map(a=>`<option value='app:${escHtml(a.pkg)}'>App: ${escHtml(a.name)}</option>`).join('');\n"
            + "    const baseOpts=KEY_ACTIONS.map(x=>`<option value='${escHtml(x[0])}'>${escHtml(x[1])}</option>`).join('');\n"
            + "    kl.innerHTML=s.keyMappings.map(k=>{\n"
            + "      const selHtml=`<select class='sel' data-code='${k.code}' onchange=\"setKeyMap(${k.code},this.value)\">${baseOpts}<optgroup label='Launch TV App'>${appOpts}</optgroup></select>`;\n"
            + "      return `<div class='kmap-row'><div class='kmap-info'><div class='kmap-lbl'>${escHtml(k.label)}</div><div class='kmap-hint'>${escHtml(k.hint)}</div></div>${selHtml}</div>`;\n"
            + "    }).join('');\n"
            + "    s.keyMappings.forEach(k=>{\n"
            + "      const sel=kl.querySelector(\"select[data-code='\"+k.code+\"']\");\n"
            + "      if(sel)sel.value=k.action||'';\n"
            + "    });\n"
            + "  }\n"
            + "  const ci=document.getElementById('cityInp');if(ci&&document.activeElement!==ci)ci.value=s.weatherCity||'';\n"
            + "  if(Array.isArray(s.apps)){\n"
            + "    const box=document.getElementById('appsList');\n"
            + "    box.innerHTML=s.apps.map(a=>{\n"
            + "      const safePkg=a.pkg.replace(/'/g,'');\n"
            + "      const safeName=escHtml(a.name).replace(/'/g,'&#39;');\n"
            + "      return `<div class='app-row'><div class='app-name'>${a.pinned?\"<span class='pin-dot'></span>\":\"\"}${escHtml(a.name)}</div><div class='app-btns'>`\n"
            + "        +(a.pinned?`<button class='mini-btn' onclick=\"studioAct({op:'move_app',pkg:'${safePkg}',dir:'-1'})\">←</button><button class='mini-btn' onclick=\"studioAct({op:'move_app',pkg:'${safePkg}',dir:'1'})\">→</button>`:'')\n"
            + "        +`<button class='mini-btn' onclick=\"renameApp('${safePkg}','${safeName}')\">✎</button>`\n"
            + "        +`<button class='mini-btn ${a.pinned?'pin':''}' onclick=\"studioAct({op:'pin_app',pkg:'${safePkg}'})\">${a.pinned?'Pinned':'+ Home'}</button></div></div>`;\n"
            + "    }).join('');\n"
            + "  }\n"
            + "}\n"
            + "async function loadStudio(){try{const r=await fetch('/api/studio?t='+TOKEN);if(r.ok)renderStudio(await r.json());}catch(e){}}\n"
            + "async function handleFiles(fileList){\n"
            + "  if(!fileList||!fileList.length)return;\n"
            + "  const files=Array.from(fileList);\n"
            + "  const prog=document.getElementById('prog'),bar=document.getElementById('bar'),txt=document.getElementById('progTxt');\n"
            + "  prog.style.display='block'; bar.style.width='4%';\n"
            + "  let sent=0;\n"
            + "  for(let i=0;i<files.length;i++){\n"
            + "    txt.textContent='Sending '+(i+1)+' of '+files.length+' to TV…';\n"
            + "    try{\n"
            + "      const blob=await renderTvJpeg(files[i],fitMode);\n"
            + "      const res=await fetch('/api/upload?t='+TOKEN,{method:'POST',headers:{'Content-Type':'image/jpeg'},body:blob});\n"
            + "      if(res.ok)sent++;\n"
            + "    }catch(e){}\n"
            + "    bar.style.width=Math.round(((i+1)/files.length)*100)+'%';\n"
            + "  }\n"
            + "  document.getElementById('picker').value='';\n"
            + "  setTimeout(()=>{prog.style.display='none';bar.style.width='0%';},900);\n"
            + "  if(sent>0){showToast(sent===1?'Live on your TV!':sent+' wallpapers sent to TV!');loadGallery();loadStudio();}\n"
            + "  else showToast('Could not read that image format');\n"
            + "}\n"
            + "function renderTvJpeg(file,mode){\n"
            + "  return new Promise((resolve,reject)=>{\n"
            + "    const url=URL.createObjectURL(file);\n"
            + "    const img=new Image();\n"
            + "    img.onload=()=>{\n"
            + "      URL.revokeObjectURL(url);\n"
            + "      const W="+size[0]+",H="+size[1]+";\n"
            + "      const cv=document.createElement('canvas'); cv.width=W; cv.height=H;\n"
            + "      const ctx=cv.getContext('2d');\n"
            + "      ctx.fillStyle='#0B101A'; ctx.fillRect(0,0,W,H);\n"
            + "      const iw=img.naturalWidth||img.width, ih=img.naturalHeight||img.height;\n"
            + "      if(mode==='contain'){\n"
            + "        const bgS=Math.max(W/iw,H/ih)*1.12;\n"
            + "        const bw=iw*bgS,bh=ih*bgS;\n"
            + "        ctx.save();\n"
            + "        try{ctx.filter='blur(34px) brightness(0.52)';}catch(e){ctx.globalAlpha=0.38;}\n"
            + "        ctx.drawImage(img,(W-bw)/2,(H-bh)/2,bw,bh);\n"
            + "        ctx.restore();\n"
            + "        ctx.fillStyle='rgba(8,12,20,0.28)'; ctx.fillRect(0,0,W,H);\n"
            + "        const fgS=Math.min(W/iw,H/ih);\n"
            + "        const fw=iw*fgS,fh=ih*fgS;\n"
            + "        ctx.drawImage(img,(W-fw)/2,(H-fh)/2,fw,fh);\n"
            + "      }else{\n"
            + "        const s=Math.max(W/iw,H/ih);\n"
            + "        const dw=iw*s,dh=ih*s;\n"
            + "        ctx.drawImage(img,(W-dw)/2,(H-dh)/2,dw,dh);\n"
            + "      }\n"
            + "      cv.toBlob(b=>b?resolve(b):reject(new Error('blob')),'image/jpeg',0.91);\n"
            + "    };\n"
            + "    img.onerror=()=>{URL.revokeObjectURL(url);reject(new Error('img'));};\n"
            + "    img.src=url;\n"
            + "  });\n"
            + "}\n"
            + "async function selectWp(id){\n"
            + "  try{await fetch('/api/select?t='+TOKEN+'&id='+encodeURIComponent(id),{method:'POST'});\n"
            + "  showToast('Applied on TV'); loadGallery(); loadStudio();}catch(e){findTvOnNetwork(false);}\n"
            + "}\n"
            + "async function deleteWp(ev,id){\n"
            + "  ev.stopPropagation();\n"
            + "  try{await fetch('/api/delete?t='+TOKEN+'&id='+encodeURIComponent(id),{method:'POST'});\n"
            + "  showToast('Removed from TV'); loadGallery(); loadStudio();}catch(e){findTvOnNetwork(false);}\n"
            + "}\n"
            + "async function setSlide(m){\n"
            + "  try{await fetch('/api/slideshow?t='+TOKEN+'&min='+m,{method:'POST'});\n"
            + "  showToast(m===0?'Slideshow off':'Slideshow every '+(m>=60?(m/60)+' hr':m+' min'));\n"
            + "  loadGallery();}catch(e){findTvOnNetwork(false);}\n"
            + "}\n"
            + "async function loadGallery(){\n"
            + "  try{\n"
            + "    const r=await fetch('/api/list?t='+TOKEN);\n"
            + "    if(!r.ok)return;\n"
            + "    const d=await r.json();\n"
            + "    document.querySelectorAll('#slidePills .pill').forEach(b=>{\n"
            + "      b.classList.toggle('on',Number(b.dataset.m)===d.slideshowMin);\n"
            + "    });\n"
            + "    document.getElementById('galCount').textContent=d.items.length;\n"
            + "    const g=document.getElementById('gallery');\n"
            + "    if(!d.items.length){g.innerHTML=\"<div class='empty'>No phone wallpapers saved yet — send your first photo above!</div>\";return;}\n"
            + "    g.className='grid';\n"
            + "    g.innerHTML=d.items.map(it=>{\n"
            + "      const act=it.id===d.active;\n"
            + "      return \"<div class='card \"+(act?'active':'')+\"' onclick=\\\"selectWp('\"+it.id+\"')\\\">\"\n"
            + "        +\"<img loading='lazy' src='/api/thumb?t=\"+TOKEN+\"&id=\"+encodeURIComponent(it.id)+\"'>\"\n"
            + "        +(act?\"<span class='live-tag'>Active on TV</span>\":\"\")\n"
            + "        +\"<button class='del-btn' onclick=\\\"deleteWp(event,'\"+it.id+\"')\\\">×</button></div>\";\n"
            + "    }).join('');\n"
            + "  }catch(e){}\n"
            + "}\n"
            + "document.addEventListener('visibilitychange',()=>{if(!document.hidden)checkConnection(true);});\n"
            + "window.addEventListener('online',()=>checkConnection(true));\n"
            + "setInterval(()=>{if(!document.hidden)checkConnection(false);},8000);\n"
            + "loadStudio(); loadGallery(); probeMdnsLink();\n"
            + "</script></body></html>";
    }
}
