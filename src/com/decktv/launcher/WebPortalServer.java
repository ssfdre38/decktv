package com.decktv.launcher;

import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class WebPortalServer {

    public static final int PORT = 8088;
    private static final long MAX_WALLPAPER_BYTES = 16L * 1024L * 1024L;
    private static final long MAX_APK_BYTES = 512L * 1024L * 1024L;

    public interface PortalListener {
        void onThemeUpdated();
        void onPortalStateChanged();
    }

    private static volatile WebPortalServer instance;

    private final Context ctx;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final SecureRandom rng = new SecureRandom();

    private volatile boolean running = false;
    private volatile String sessionPin = "";
    private volatile String lastActivity = "Waiting for browser connection...";
    private volatile PortalListener listener;

    private ServerSocket serverSocket;
    private Thread acceptThread;
    private ExecutorService workers;

    private WebPortalServer(Context ctx) {
        this.ctx = ctx.getApplicationContext();
    }

    public static synchronized WebPortalServer get(Context ctx) {
        if (instance == null) {
            instance = new WebPortalServer(ctx);
        }
        return instance;
    }

    public void setListener(PortalListener l) {
        this.listener = l;
    }

    public boolean isRunning() {
        return running;
    }

    public String getSessionPin() {
        return sessionPin;
    }

    public String getLastActivity() {
        return lastActivity;
    }

    public synchronized String regeneratePin() {
        sessionPin = String.format(Locale.US, "%04d", rng.nextInt(10000));
        notifyStateChanged();
        return sessionPin;
    }

    public synchronized boolean start() {
        if (running) return true;
        try {
            sessionPin = String.format(Locale.US, "%04d", rng.nextInt(10000));
            lastActivity = "Listening on port " + PORT;
            serverSocket = new ServerSocket();
            serverSocket.setReuseAddress(true);
            serverSocket.bind(new InetSocketAddress(PORT));
            workers = Executors.newFixedThreadPool(4);
            running = true;

            acceptThread = new Thread(new Runnable() {
                @Override
                public void run() {
                    while (running) {
                        try {
                            final Socket sock = serverSocket.accept();
                            if (workers != null && !workers.isShutdown()) {
                                workers.execute(new Runnable() {
                                    @Override public void run() { handleClient(sock); }
                                });
                            } else {
                                sock.close();
                            }
                        } catch (Throwable ignored) {
                            if (!running) break;
                        }
                    }
                }
            }, "DeckTV-WebPortal");
            acceptThread.start();
            notifyStateChanged();
            return true;
        } catch (Throwable t) {
            lastActivity = "Start failed: " + t.getMessage();
            stop();
            return false;
        }
    }

    public synchronized void stop() {
        running = false;
        if (serverSocket != null) {
            try { serverSocket.close(); } catch (Throwable ignored) {}
            serverSocket = null;
        }
        if (workers != null) {
            workers.shutdownNow();
            workers = null;
        }
        lastActivity = "Stopped";
        notifyStateChanged();
    }

    private void notifyThemeUpdated() {
        mainHandler.post(new Runnable() {
            @Override
            public void run() {
                PortalListener l = listener;
                if (l != null) l.onThemeUpdated();
            }
        });
    }

    private void notifyStateChanged() {
        mainHandler.post(new Runnable() {
            @Override
            public void run() {
                PortalListener l = listener;
                if (l != null) l.onPortalStateChanged();
            }
        });
    }

    private void handleClient(Socket sock) {
        try {
            sock.setSoTimeout(30000);
            BufferedInputStream bis = new BufferedInputStream(sock.getInputStream(), 32768);
            OutputStream os = sock.getOutputStream();

            String headerBlock = readHeaders(bis);
            if (headerBlock == null || headerBlock.isEmpty()) return;

            String[] lines = headerBlock.split("\r\n");
            if (lines.length == 0) return;
            String[] reqParts = lines[0].split(" ");
            if (reqParts.length < 2) return;

            String method = reqParts[0].toUpperCase(Locale.US);
            String fullTarget = reqParts[1];
            String path = fullTarget;
            Map<String, String> query = new HashMap<>();
            int qIdx = fullTarget.indexOf('?');
            if (qIdx >= 0) {
                path = fullTarget.substring(0, qIdx);
                parseQuery(fullTarget.substring(qIdx + 1), query);
            }

            Map<String, String> headers = new HashMap<>();
            for (int i = 1; i < lines.length; i++) {
                int c = lines[i].indexOf(':');
                if (c > 0) {
                    headers.put(lines[i].substring(0, c).trim().toLowerCase(Locale.US),
                            lines[i].substring(c + 1).trim());
                }
            }

            if ("100-continue".equalsIgnoreCase(headers.get("expect"))) {
                os.write("HTTP/1.1 100 Continue\r\n\r\n".getBytes(StandardCharsets.US_ASCII));
                os.flush();
            }

            long contentLength = 0;
            String clStr = headers.get("content-length");
            if (clStr != null) {
                try { contentLength = Long.parseLong(clStr.trim()); } catch (Throwable ignored) {}
            }

            if ("OPTIONS".equals(method)) {
                sendText(os, 204, "text/plain", "");
                return;
            }

            // Public HTML portal page
            if ("GET".equals(method) && ("/".equals(path) || "/index.html".equals(path))) {
                sendText(os, 200, "text/html; charset=utf-8", PORTAL_HTML);
                return;
            }

            // All API routes require the 4-digit TV Session PIN
            String providedPin = headers.get("x-deck-pin");
            if (providedPin == null || providedPin.isEmpty()) {
                providedPin = query.get("pin");
            }
            if (!sessionPin.equals(providedPin)) {
                drainBytes(bis, Math.min(contentLength, 4096));
                sendJson(os, 401, "{\"error\":\"Invalid or missing 4-digit TV Session PIN\"}");
                return;
            }

            if ("POST".equals(method) && "/api/verify".equals(path)) {
                drainBytes(bis, Math.min(contentLength, 4096));
                lastActivity = "Browser unlocked from " + sock.getInetAddress().getHostAddress();
                notifyStateChanged();
                sendJson(os, 200, "{\"ok\":true}");
                return;
            }

            if ("GET".equals(method) && "/api/status".equals(path)) {
                sendJson(os, 200, buildStatusJson().toString());
                return;
            }

            if ("GET".equals(method) && "/api/wallpaper".equals(path)) {
                File wp = DeckThemeStore.getWallpaperFile(ctx);
                if (!wp.exists() || wp.length() == 0) {
                    sendJson(os, 404, "{\"error\":\"No custom wallpaper set\"}");
                } else {
                    sendFile(os, 200, "image/jpeg", wp);
                }
                return;
            }

            if ("POST".equals(method) && "/api/wallpaper".equals(path)) {
                if (contentLength <= 0 || contentLength > MAX_WALLPAPER_BYTES) {
                    sendJson(os, 400, "{\"error\":\"Image must be between 1 byte and 16 MB\"}");
                    return;
                }
                File target = DeckThemeStore.getWallpaperFile(ctx);
                File tmp = new File(ctx.getFilesDir(), "wallpaper_upload.tmp");
                long written = streamToFile(bis, tmp, contentLength);
                if (written != contentLength) {
                    tmp.delete();
                    sendJson(os, 400, "{\"error\":\"Incomplete upload\"}");
                    return;
                }
                if (target.exists()) target.delete();
                tmp.renameTo(target);

                lastActivity = "Wallpaper updated (" + formatSize(written) + ")";
                notifyThemeUpdated();
                notifyStateChanged();
                sendJson(os, 200, "{\"ok\":true,\"bytes\":" + written + "}");
                return;
            }

            if ("DELETE".equals(method) && "/api/wallpaper".equals(path)) {
                DeckThemeStore.clearWallpaper(ctx);
                lastActivity = "Wallpaper reset to default gradient";
                notifyThemeUpdated();
                notifyStateChanged();
                sendJson(os, 200, "{\"ok\":true}");
                return;
            }

            if ("POST".equals(method) && "/api/theme".equals(path)) {
                byte[] bodyBytes = readFixedBytes(bis, (int) Math.min(contentLength, 4096));
                JSONObject obj = new JSONObject(new String(bodyBytes, StandardCharsets.UTF_8));
                if (obj.has("scrimPct")) DeckThemeStore.setScrimPct(ctx, obj.optInt("scrimPct", 58));
                if (obj.has("accentHex")) DeckThemeStore.setAccentHex(ctx, obj.optString("accentHex", "#22D3EE"));
                lastActivity = "Theme updated (" + DeckThemeStore.getAccentHex(ctx) + ", dim " + DeckThemeStore.getScrimPct(ctx) + "%)";
                notifyThemeUpdated();
                notifyStateChanged();
                sendJson(os, 200, "{\"ok\":true}");
                return;
            }

            if ("POST".equals(method) && "/api/apk".equals(path)) {
                if (contentLength <= 0 || contentLength > MAX_APK_BYTES) {
                    sendJson(os, 400, "{\"error\":\"APK must be between 1 byte and 512 MB\"}");
                    return;
                }
                String rawName = query.get("name");
                String safeName = ApkFileProvider.sanitizeName(rawName);
                File dir = DeckThemeStore.getApksDir(ctx);
                File tmp = new File(dir, safeName + ".tmp");
                File dest = new File(dir, safeName);

                long written = streamToFile(bis, tmp, contentLength);
                if (written != contentLength) {
                    tmp.delete();
                    sendJson(os, 400, "{\"error\":\"Incomplete APK transfer\"}");
                    return;
                }
                if (dest.exists()) dest.delete();
                tmp.renameTo(dest);

                lastActivity = "Uploaded " + safeName + " (" + formatSize(written) + ")";
                notifyStateChanged();

                boolean autoInstall = "1".equals(query.get("autoInstall")) || "true".equalsIgnoreCase(query.get("autoInstall"));
                boolean prompted = false;
                if (autoInstall) {
                    prompted = triggerApkInstall(safeName);
                }

                JSONObject resp = new JSONObject();
                resp.put("ok", true);
                resp.put("name", safeName);
                resp.put("bytes", written);
                resp.put("installPrompted", prompted);
                sendJson(os, 200, resp.toString());
                return;
            }

            if ("POST".equals(method) && "/api/apk/install".equals(path)) {
                drainBytes(bis, Math.min(contentLength, 4096));
                String safeName = ApkFileProvider.sanitizeName(query.get("name"));
                File f = new File(DeckThemeStore.getApksDir(ctx), safeName);
                if (!f.exists()) {
                    sendJson(os, 404, "{\"error\":\"APK file not found\"}");
                    return;
                }
                boolean launched = triggerApkInstall(safeName);
                lastActivity = "Installer opened for " + safeName;
                notifyStateChanged();
                sendJson(os, 200, "{\"ok\":true,\"launched\":" + launched + "}");
                return;
            }

            if ("DELETE".equals(method) && "/api/apk".equals(path)) {
                String safeName = ApkFileProvider.sanitizeName(query.get("name"));
                File f = new File(DeckThemeStore.getApksDir(ctx), safeName);
                boolean deleted = f.exists() && f.delete();
                lastActivity = deleted ? ("Deleted " + safeName) : "APK not found";
                notifyStateChanged();
                sendJson(os, 200, "{\"ok\":" + deleted + "}");
                return;
            }

            sendJson(os, 404, "{\"error\":\"Not found\"}");
        } catch (Throwable ignored) {
        } finally {
            try { sock.close(); } catch (Throwable ignored) {}
        }
    }

    public boolean triggerApkInstall(final String fileName) {
        final String safeName = ApkFileProvider.sanitizeName(fileName);
        File f = new File(DeckThemeStore.getApksDir(ctx), safeName);
        if (!f.exists()) return false;

        mainHandler.post(new Runnable() {
            @Override
            public void run() {
                try {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                            && !ctx.getPackageManager().canRequestPackageInstalls()) {
                        Toast.makeText(ctx,
                                "Allow 'Install unknown apps' for DeckTV once, then retry Install",
                                Toast.LENGTH_LONG).show();
                        Intent perm = new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES);
                        perm.setData(Uri.parse("package:" + ctx.getPackageName()));
                        perm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                        ctx.startActivity(perm);
                        return;
                    }
                    Uri apkUri = ApkFileProvider.uriForApk(safeName);
                    Intent install = new Intent(Intent.ACTION_VIEW);
                    install.setDataAndType(apkUri, "application/vnd.android.package-archive");
                    install.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
                    ctx.startActivity(install);
                } catch (Throwable t) {
                    Toast.makeText(ctx, "Install prompt failed: " + t.getMessage(), Toast.LENGTH_LONG).show();
                }
            }
        });
        return true;
    }

    private JSONObject buildStatusJson() {
        JSONObject o = new JSONObject();
        try {
            TelemetryCollector.Snapshot s = TelemetryCollector.collect(ctx);
            o.put("model", s.model);
            o.put("androidVersion", s.androidVersion);
            o.put("ip", s.ipAddress);
            o.put("netType", s.netType);
            o.put("ramUsedPct", s.ramUsedPct);
            o.put("diskFree", TelemetryCollector.fmtGb(s.diskFreeBytes));
            o.put("uptime", s.uptimeStr);
            o.put("hasWallpaper", DeckThemeStore.hasCustomWallpaper(ctx));
            o.put("scrimPct", DeckThemeStore.getScrimPct(ctx));
            o.put("accentHex", DeckThemeStore.getAccentHex(ctx));
            o.put("canInstallApks", Build.VERSION.SDK_INT < Build.VERSION_CODES.O
                    || ctx.getPackageManager().canRequestPackageInstalls());

            JSONArray apks = new JSONArray();
            File[] files = DeckThemeStore.getApksDir(ctx).listFiles();
            if (files != null) {
                Arrays.sort(files, new Comparator<File>() {
                    @Override
                    public int compare(File a, File b) {
                        return Long.compare(b.lastModified(), a.lastModified());
                    }
                });
                for (File f : files) {
                    if (!f.isFile() || !f.getName().toLowerCase(Locale.US).endsWith(".apk")) continue;
                    JSONObject item = new JSONObject();
                    item.put("name", f.getName());
                    item.put("sizeBytes", f.length());
                    item.put("sizeText", formatSize(f.length()));
                    apks.put(item);
                }
            }
            o.put("apks", apks);
        } catch (Throwable ignored) {
        }
        return o;
    }

    private static String readHeaders(BufferedInputStream bis) throws IOException {
        ByteArrayOutputStream buf = new ByteArrayOutputStream(512);
        int state = 0;
        int count = 0;
        while (count < 16384) {
            int b = bis.read();
            if (b == -1) break;
            buf.write(b);
            count++;
            if (state == 0 && b == '\r') state = 1;
            else if (state == 1 && b == '\n') state = 2;
            else if (state == 2 && b == '\r') state = 3;
            else if (state == 3 && b == '\n') break;
            else state = (b == '\r') ? 1 : 0;
        }
        return buf.toString("ISO-8859-1");
    }

    private static byte[] readFixedBytes(BufferedInputStream bis, int len) throws IOException {
        byte[] out = new byte[Math.max(0, len)];
        int read = 0;
        while (read < len) {
            int n = bis.read(out, read, len - read);
            if (n <= 0) break;
            read += n;
        }
        return out;
    }

    private static void drainBytes(BufferedInputStream bis, long len) throws IOException {
        byte[] tmp = new byte[1024];
        long rem = len;
        while (rem > 0) {
            int n = bis.read(tmp, 0, (int) Math.min(tmp.length, rem));
            if (n <= 0) break;
            rem -= n;
        }
    }

    private static long streamToFile(BufferedInputStream bis, File dest, long contentLength) throws IOException {
        byte[] buf = new byte[32768];
        long total = 0;
        try (FileOutputStream fos = new FileOutputStream(dest)) {
            while (total < contentLength) {
                int toRead = (int) Math.min(buf.length, contentLength - total);
                int n = bis.read(buf, 0, toRead);
                if (n <= 0) break;
                fos.write(buf, 0, n);
                total += n;
            }
            fos.flush();
        }
        return total;
    }

    private static void parseQuery(String qs, Map<String, String> out) {
        if (qs == null || qs.isEmpty()) return;
        for (String pair : qs.split("&")) {
            int eq = pair.indexOf('=');
            try {
                if (eq > 0) {
                    out.put(URLDecoder.decode(pair.substring(0, eq), "UTF-8"),
                            URLDecoder.decode(pair.substring(eq + 1), "UTF-8"));
                } else if (!pair.isEmpty()) {
                    out.put(URLDecoder.decode(pair, "UTF-8"), "");
                }
            } catch (Throwable ignored) {
            }
        }
    }

    private static void sendText(OutputStream os, int code, String contentType, String body) throws IOException {
        byte[] data = body.getBytes(StandardCharsets.UTF_8);
        String hdr = "HTTP/1.1 " + code + " OK\r\n"
                + "Content-Type: " + contentType + "\r\n"
                + "Content-Length: " + data.length + "\r\n"
                + "Cache-Control: no-store\r\n"
                + "Connection: close\r\n\r\n";
        os.write(hdr.getBytes(StandardCharsets.US_ASCII));
        os.write(data);
        os.flush();
    }

    private static void sendJson(OutputStream os, int code, String json) throws IOException {
        sendText(os, code, "application/json; charset=utf-8", json);
    }

    private static void sendFile(OutputStream os, int code, String contentType, File f) throws IOException {
        String hdr = "HTTP/1.1 " + code + " OK\r\n"
                + "Content-Type: " + contentType + "\r\n"
                + "Content-Length: " + f.length() + "\r\n"
                + "Cache-Control: no-store\r\n"
                + "Connection: close\r\n\r\n";
        os.write(hdr.getBytes(StandardCharsets.US_ASCII));
        byte[] buf = new byte[32768];
        try (FileInputStream fis = new FileInputStream(f)) {
            int n;
            while ((n = fis.read(buf)) > 0) os.write(buf, 0, n);
        }
        os.flush();
    }

    public static String formatSize(long bytes) {
        if (bytes >= 1024L * 1024L) {
            return String.format(Locale.US, "%.1f MB", bytes / (1024.0 * 1024.0));
        }
        return String.format(Locale.US, "%.1f KB", bytes / 1024.0);
    }

    private static final String PORTAL_HTML =
            "<!DOCTYPE html><html lang=\"en\"><head><meta charset=\"UTF-8\"/>"
            + "<meta name=\"viewport\" content=\"width=device-width,initial-scale=1\"/>"
            + "<title>DeckTV Web Portal</title><style>"
            + ":root{--bg:#090e1a;--card:#121b2e;--card2:#17253f;--b:#21324d;--acc:#22d3ee;--txt:#f8fafc;--mut:#94a3b8;--ok:#34d399;--err:#f87171}"
            + "*{box-sizing:border-box;margin:0;padding:0;font-family:system-ui,-apple-system,Segoe UI,sans-serif}"
            + "body{background:var(--bg);color:var(--txt);min-height:100vh;padding:22px 18px 40px}"
            + ".wrap{max-width:920px;margin:0 auto}"
            + "header{display:flex;flex-wrap:wrap;justify-content:space-between;align-items:center;gap:12px;padding-bottom:16px;border-bottom:1px solid var(--b);margin-bottom:20px}"
            + "h1{font-size:20px;letter-spacing:.04em} .sub{color:var(--mut);font-size:13px;margin-top:3px}"
            + ".pill{background:var(--card);border:1px solid var(--b);border-radius:999px;padding:6px 12px;font-size:12px;color:var(--acc);font-weight:700}"
            + ".grid{display:grid;grid-template-columns:repeat(auto-fit,minmax(320px,1fr));gap:18px}"
            + ".card{background:var(--card);border:1px solid var(--b);border-radius:14px;padding:18px}"
            + "h2{font-size:15px;margin-bottom:6px;color:var(--acc);letter-spacing:.04em;text-transform:uppercase}"
            + ".preview{width:100%;aspect-ratio:16/9;border-radius:10px;background:linear-gradient(135deg,#0a101e,#112038);border:1px solid var(--b);display:grid;place-items:center;overflow:hidden;margin:12px 0;color:var(--mut);font-size:13px}"
            + ".preview img{width:100%;height:100%;object-fit:cover}"
            + ".row{display:flex;flex-wrap:wrap;gap:8px;align-items:center;margin-top:10px}"
            + "button{background:var(--card2);border:1px solid var(--b);color:var(--txt);padding:9px 14px;border-radius:9px;font-weight:700;font-size:13px;cursor:pointer}"
            + "button:hover{border-color:var(--acc)} button.pri{background:var(--acc);color:#08101c;border-color:var(--acc)}"
            + "button.del{color:var(--err);border-color:rgba(248,113,113,.45)}"
            + "input[type=text],input[type=password]{background:#0b1220;border:1px solid var(--b);color:var(--txt);padding:10px 12px;border-radius:9px;font-size:15px}"
            + ".sw{width:28px;height:28px;border-radius:8px;border:2px solid rgba(255,255,255,.25);cursor:pointer}"
            + ".bar{width:100%;height:8px;background:#0b1220;border-radius:999px;overflow:hidden;margin-top:10px;display:none}"
            + ".bar>div{height:100%;width:0%;background:var(--acc);transition:width .1s}"
            + ".apk-item{display:flex;justify-content:space-between;align-items:center;gap:10px;background:#0c1424;border:1px solid var(--b);border-radius:10px;padding:10px 12px;margin-top:8px}"
            + ".apk-name{font-size:13px;font-weight:700;word-break:break-all} .apk-sz{font-size:11px;color:var(--mut)}"
            + ".drop{border:1.5px dashed var(--b);border-radius:12px;padding:22px 14px;text-align:center;background:#0c1424;margin-top:12px;cursor:pointer}"
            + ".drop:hover{border-color:var(--acc)} .hidden{display:none}"
            + ".toast{position:fixed;bottom:18px;right:18px;background:var(--card2);border:1px solid var(--acc);color:var(--txt);padding:10px 16px;border-radius:10px;font-size:13px;font-weight:600;display:none}"
            + "</style></head><body><div class=\"wrap\">"
            + "<header><div><h1>DeckTV Web Portal</h1><div id=\"tvMeta\" class=\"sub\">Local TV Wallpaper &amp; APK Sideload Console</div></div>"
            + "<div id=\"tvStats\" class=\"pill\">Locked</div></header>"
            + "<div id=\"pinCard\" class=\"card\" style=\"max-width:420px;margin:40px auto;text-align:center\">"
            + "<h2>Enter TV Session PIN</h2><div class=\"sub\" style=\"margin-bottom:14px\">Check your TV screen under Web Portal for the 4-digit access code.</div>"
            + "<input id=\"pinInput\" type=\"password\" inputmode=\"numeric\" maxlength=\"4\" placeholder=\"4-digit PIN\" style=\"width:180px;text-align:center;letter-spacing:.3em;font-size:20px\"/>"
            + "<div class=\"row\" style=\"justify-content:center;margin-top:14px\"><button class=\"pri\" onclick=\"unlock()\">Unlock DeckTV</button></div>"
            + "<div id=\"pinErr\" style=\"color:var(--err);font-size:12.5px;margin-top:10px\"></div></div>"
            + "<div id=\"mainUi\" class=\"grid hidden\">"
            + "<div class=\"card\"><h2>Background Wallpaper &amp; Theme</h2>"
            + "<div class=\"sub\">Upload any PNG, JPG, or WebP image directly to your TV.</div>"
            + "<div id=\"wpPreview\" class=\"preview\">Default Obsidian Gradient</div>"
            + "<input id=\"wpFile\" type=\"file\" accept=\"image/png,image/jpeg,image/webp\" class=\"hidden\" onchange=\"uploadWallpaper(this)\"/>"
            + "<div class=\"row\"><button class=\"pri\" onclick=\"document.getElementById('wpFile').click()\">Upload Background Image</button>"
            + "<button class=\"del\" onclick=\"resetWallpaper()\">Reset Default</button></div>"
            + "<div class=\"bar\" id=\"wpBar\"><div id=\"wpFill\"></div></div>"
            + "<div style=\"margin-top:16px\"><div class=\"sub\">Wallpaper Dimming: <strong id=\"scrimVal\">58%</strong></div>"
            + "<input id=\"scrimRange\" type=\"range\" min=\"15\" max=\"90\" value=\"58\" style=\"width:100%;margin-top:6px\" oninput=\"document.getElementById('scrimVal').textContent=this.value+'%'\" onchange=\"saveTheme()\"/></div>"
            + "<div style=\"margin-top:14px\"><div class=\"sub\" style=\"margin-bottom:8px\">Accent Color</div>"
            + "<div class=\"row\" style=\"margin-top:0\">"
            + "<div class=\"sw\" style=\"background:#22D3EE\" onclick=\"setAccent('#22D3EE')\"></div>"
            + "<div class=\"sw\" style=\"background:#34D399\" onclick=\"setAccent('#34D399')\"></div>"
            + "<div class=\"sw\" style=\"background:#38BDF8\" onclick=\"setAccent('#38BDF8')\"></div>"
            + "<div class=\"sw\" style=\"background:#FBBF24\" onclick=\"setAccent('#FBBF24')\"></div>"
            + "<div class=\"sw\" style=\"background:#A78BFA\" onclick=\"setAccent('#A78BFA')\"></div>"
            + "<div class=\"sw\" style=\"background:#FB7185\" onclick=\"setAccent('#FB7185')\"></div>"
            + "</div></div></div>"
            + "<div class=\"card\"><h2>Upload &amp; Sideload APK</h2>"
            + "<div class=\"sub\">Streams directly to TV storage and opens Android's installer on your TV screen.</div>"
            + "<input id=\"apkFile\" type=\"file\" accept=\".apk,application/vnd.android.package-archive\" class=\"hidden\" onchange=\"uploadApk(this)\"/>"
            + "<div class=\"drop\" onclick=\"document.getElementById('apkFile').click()\">"
            + "<div style=\"font-weight:700;font-size:14px\">Click to choose an .apk file</div>"
            + "<div class=\"sub\" style=\"margin-top:4px\">Streams up to 500 MB directly to your TV with zero ADB needed</div></div>"
            + "<label class=\"row\" style=\"font-size:12.5px;color:var(--mut);cursor:pointer\"><input id=\"autoInst\" type=\"checkbox\" checked/> Auto-launch Android installer on TV after upload</label>"
            + "<div class=\"bar\" id=\"apkBar\"><div id=\"apkFill\"></div></div>"
            + "<div id=\"apkProg\" class=\"sub\" style=\"margin-top:6px\"></div>"
            + "<div style=\"margin-top:16px\"><div class=\"sub\" style=\"font-weight:700;color:var(--txt)\">Uploaded APKs on TV</div>"
            + "<div id=\"apkList\"></div></div></div></div></div>"
            + "<div id=\"toast\" class=\"toast\"></div><script>"
            + "let PIN=sessionStorage.getItem('deck_pin')||'', ACC='#22D3EE';"
            + "function toast(m){const t=document.getElementById('toast');t.textContent=m;t.style.display='block';clearTimeout(t._t);t._t=setTimeout(()=>t.style.display='none',3000);}"
            + "async function unlock(){const p=document.getElementById('pinInput').value.trim();if(p.length!==4){document.getElementById('pinErr').textContent='Enter the 4-digit PIN from your TV.';return;}"
            + "const r=await fetch('/api/verify',{method:'POST',headers:{'X-Deck-Pin':p}});if(!r.ok){document.getElementById('pinErr').textContent='Incorrect PIN — check your TV screen.';return;}"
            + "PIN=p;sessionStorage.setItem('deck_pin',PIN);document.getElementById('pinCard').classList.add('hidden');document.getElementById('mainUi').classList.remove('hidden');loadStatus();}"
            + "async function loadStatus(){const r=await fetch('/api/status',{headers:{'X-Deck-Pin':PIN}});if(r.status===401){sessionStorage.removeItem('deck_pin');location.reload();return;}"
            + "const s=await r.json();ACC=s.accentHex||'#22D3EE';document.documentElement.style.setProperty('--acc',ACC);"
            + "document.getElementById('tvMeta').textContent=s.model+' • Android '+s.androidVersion+' • '+s.netType+' ('+s.ip+')';"
            + "document.getElementById('tvStats').textContent='RAM '+s.ramUsedPct+'% • '+s.diskFree+' free';"
            + "document.getElementById('scrimRange').value=s.scrimPct;document.getElementById('scrimVal').textContent=s.scrimPct+'%';"
            + "const wp=document.getElementById('wpPreview');wp.innerHTML=s.hasWallpaper?('<img src=\"/api/wallpaper?pin='+encodeURIComponent(PIN)+'&t='+Date.now()+'\"/>'):'Default Obsidian Gradient';"
            + "const box=document.getElementById('apkList');box.innerHTML='';if(!s.apks||!s.apks.length){box.innerHTML='<div class=\"sub\" style=\"margin-top:8px\">No uploaded APKs stored on TV.</div>';return;}"
            + "for(const a of s.apks){const d=document.createElement('div');d.className='apk-item';"
            + "d.innerHTML='<div><div class=\"apk-name\">'+esc(a.name)+'</div><div class=\"apk-sz\">'+esc(a.sizeText)+'</div></div>"
            + "<div class=\"row\" style=\"margin:0\"><button class=\"pri\" onclick=\"installApk(\\''+escA(a.name)+'\\')\">Install</button>"
            + "<button class=\"del\" onclick=\"deleteApk(\\''+escA(a.name)+'\\')\">Delete</button></div>';box.appendChild(d);}}"
            + "function uploadRaw(url,file,barId,fillId,progId,onDone){const bar=document.getElementById(barId),fill=document.getElementById(fillId),pr=progId?document.getElementById(progId):null;"
            + "bar.style.display='block';fill.style.width='0%';const x=new XMLHttpRequest();x.open('POST',url,true);x.setRequestHeader('X-Deck-Pin',PIN);"
            + "x.upload.onprogress=e=>{if(e.lengthComputable){const pct=Math.round(e.loaded*100/e.total);fill.style.width=pct+'%';if(pr)pr.textContent='Uploading '+pct+'% ('+(e.loaded/1048576).toFixed(1)+' / '+(e.total/1048576).toFixed(1)+' MB)';}};"
            + "x.onload=()=>{bar.style.display='none';if(pr)pr.textContent='';if(x.status>=200&&x.status<300){onDone(JSON.parse(x.responseText||'{}'));}else{toast('Upload failed (HTTP '+x.status+')');}};"
            + "x.onerror=()=>{bar.style.display='none';toast('Network error during upload');};x.send(file);}"
            + "function uploadWallpaper(inp){const f=inp.files&&inp.files[0];if(!f)return;inp.value='';uploadRaw('/api/wallpaper',f,'wpBar','wpFill',null,()=>{toast('Wallpaper applied live on TV!');loadStatus();});}"
            + "async function resetWallpaper(){await fetch('/api/wallpaper',{method:'DELETE',headers:{'X-Deck-Pin':PIN}});toast('Reset to default gradient');loadStatus();}"
            + "function setAccent(hex){ACC=hex;document.documentElement.style.setProperty('--acc',hex);saveTheme();}"
            + "async function saveTheme(){const sc=parseInt(document.getElementById('scrimRange').value,10);await fetch('/api/theme',{method:'POST',headers:{'X-Deck-Pin':PIN,'Content-Type':'application/json'},body:JSON.stringify({accentHex:ACC,scrimPct:sc})});toast('Theme updated on TV!');}"
            + "function uploadApk(inp){const f=inp.files&&inp.files[0];if(!f)return;inp.value='';const ai=document.getElementById('autoInst').checked?'1':'0';"
            + "uploadRaw('/api/apk?name='+encodeURIComponent(f.name)+'&autoInstall='+ai,f,'apkBar','apkFill','apkProg',r=>{toast(ai==='1'?'Uploaded! Check your TV to confirm Install.':'Uploaded '+r.name);loadStatus();});}"
            + "async function installApk(name){await fetch('/api/apk/install?name='+encodeURIComponent(name),{method:'POST',headers:{'X-Deck-Pin':PIN}});toast('Installer opened on TV for '+name);}"
            + "async function deleteApk(name){await fetch('/api/apk?name='+encodeURIComponent(name),{method:'DELETE',headers:{'X-Deck-Pin':PIN}});toast('Deleted '+name);loadStatus();}"
            + "function esc(s){return String(s||'').replace(/&/g,'&amp;').replace(/</g,'&lt;').replace(/>/g,'&gt;');}"
            + "function escA(s){return esc(s).replace(/'/g,'\\\\\\'');}"
            + "document.getElementById('pinInput').addEventListener('keydown',e=>{if(e.key==='Enter')unlock();});"
            + "if(PIN){document.getElementById('pinInput').value=PIN;unlock();}"
            + "</script></body></html>";
}
