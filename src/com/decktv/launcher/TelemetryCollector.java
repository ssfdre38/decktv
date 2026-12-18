package com.decktv.launcher;

import android.app.ActivityManager;
import android.content.Context;
import android.net.ConnectivityManager;
import android.net.LinkAddress;
import android.net.LinkProperties;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.wifi.WifiInfo;
import android.net.wifi.WifiManager;
import android.os.Build;
import android.os.Environment;
import android.os.StatFs;
import android.os.SystemClock;
import android.provider.Settings;
import android.util.DisplayMetrics;

import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Enumeration;
import java.util.List;
import java.util.Locale;

public final class TelemetryCollector {

    public static final class Snapshot {
        public String netType = "OFFLINE";
        public String ipAddress = "No IP";
        public String netDetail = "Disconnected";
        public String ifaceName = "--";
        public String dnsList = "--";
        public boolean netOnline = false;

        public long ramTotalBytes;
        public long ramAvailBytes;
        public long ramUsedBytes;
        public int ramUsedPct;

        public long diskTotalBytes;
        public long diskFreeBytes;
        public long diskUsedBytes;
        public int diskUsedPct;

        public boolean adbEnabled;
        public String uptimeStr = "0m";

        public String model = Build.MODEL;
        public String manufacturer = Build.MANUFACTURER;
        public String androidVersion = Build.VERSION.RELEASE;
        public int sdkInt = Build.VERSION.SDK_INT;
        public String buildId = Build.DISPLAY;
        public String securityPatch = Build.VERSION.SECURITY_PATCH;
        public String abis = "";
        public String displayInfo = "";
    }

    public static Snapshot collect(Context ctx) {
        Snapshot s = new Snapshot();
        collectNetwork(ctx, s);
        collectMemory(ctx, s);
        collectStorage(s);
        collectSystem(ctx, s);
        return s;
    }

    private static void collectNetwork(Context ctx, Snapshot s) {
        try {
            ConnectivityManager cm = (ConnectivityManager) ctx.getSystemService(Context.CONNECTIVITY_SERVICE);
            if (cm != null) {
                Network active = cm.getActiveNetwork();
                if (active != null) {
                    NetworkCapabilities caps = cm.getNetworkCapabilities(active);
                    LinkProperties lp = cm.getLinkProperties(active);

                    if (caps != null) {
                        s.netOnline = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET);
                        if (caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)) {
                            s.netType = "ETHERNET";
                        } else if (caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) {
                            s.netType = "WI-FI";
                        } else if (caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) {
                            s.netType = "VPN";
                        } else {
                            s.netType = "NETWORK";
                        }
                    }

                    if (lp != null) {
                        if (lp.getInterfaceName() != null) {
                            s.ifaceName = lp.getInterfaceName();
                        }
                        for (LinkAddress la : lp.getLinkAddresses()) {
                            InetAddress addr = la.getAddress();
                            if (addr instanceof Inet4Address && !addr.isLoopbackAddress()) {
                                s.ipAddress = addr.getHostAddress();
                                break;
                            }
                        }
                        List<String> dns = new ArrayList<>();
                        for (InetAddress d : lp.getDnsServers()) {
                            if (d instanceof Inet4Address) {
                                dns.add(d.getHostAddress());
                            }
                        }
                        if (!dns.isEmpty()) {
                            s.dnsList = String.join(", ", dns);
                        }
                    }
                }
            }
        } catch (Throwable ignored) {
        }

        // Fallback IPv4 scan via NetworkInterface
        if ("No IP".equals(s.ipAddress)) {
            String fallback = findLocalIpv4();
            if (fallback != null) {
                s.ipAddress = fallback;
                s.netOnline = true;
                if ("OFFLINE".equals(s.netType)) {
                    s.netType = "LOCAL";
                }
            }
        }

        // Enrich Wi-Fi band & link speed if available
        if ("WI-FI".equals(s.netType)) {
            try {
                WifiManager wm = (WifiManager) ctx.getApplicationContext().getSystemService(Context.WIFI_SERVICE);
                if (wm != null) {
                    @SuppressWarnings("deprecation")
                    WifiInfo info = wm.getConnectionInfo();
                    if (info != null) {
                        int freq = info.getFrequency();
                        int speed = info.getLinkSpeed();
                        int rssi = info.getRssi();
                        String band = freq >= 5900 ? "6 GHz" : (freq >= 4900 ? "5 GHz" : (freq >= 2400 ? "2.4 GHz" : ""));
                        if (!band.isEmpty()) {
                            s.netType = "WI-FI " + band;
                        }
                        StringBuilder detail = new StringBuilder();
                        if (speed > 0) {
                            detail.append(speed).append(" Mbps");
                        }
                        if (rssi > -120 && rssi < 0) {
                            if (detail.length() > 0) detail.append("  •  ");
                            detail.append(rssi).append(" dBm");
                        }
                        if (detail.length() > 0) {
                            s.netDetail = detail.toString();
                        } else {
                            s.netDetail = "Connected";
                        }
                    }
                }
            } catch (Throwable ignored) {
                s.netDetail = "Connected";
            }
        } else if (s.netOnline) {
            s.netDetail = s.ifaceName + "  •  Online";
        }
    }

    private static String findLocalIpv4() {
        try {
            Enumeration<NetworkInterface> ifaces = NetworkInterface.getNetworkInterfaces();
            if (ifaces == null) return null;
            for (NetworkInterface ni : Collections.list(ifaces)) {
                if (!ni.isUp() || ni.isLoopback()) continue;
                for (InetAddress addr : Collections.list(ni.getInetAddresses())) {
                    if (addr instanceof Inet4Address && !addr.isLoopbackAddress()) {
                        return addr.getHostAddress();
                    }
                }
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    private static void collectMemory(Context ctx, Snapshot s) {
        try {
            ActivityManager am = (ActivityManager) ctx.getSystemService(Context.ACTIVITY_SERVICE);
            if (am != null) {
                ActivityManager.MemoryInfo mi = new ActivityManager.MemoryInfo();
                am.getMemoryInfo(mi);
                s.ramTotalBytes = mi.totalMem;
                s.ramAvailBytes = mi.availMem;
                s.ramUsedBytes = Math.max(0, mi.totalMem - mi.availMem);
                s.ramUsedPct = mi.totalMem > 0 ? (int) Math.round((s.ramUsedBytes * 100.0) / mi.totalMem) : 0;
            }
        } catch (Throwable ignored) {
        }
    }

    private static void collectStorage(Snapshot s) {
        try {
            StatFs stat = new StatFs(Environment.getDataDirectory().getPath());
            s.diskTotalBytes = stat.getTotalBytes();
            s.diskFreeBytes = stat.getAvailableBytes();
            s.diskUsedBytes = Math.max(0, s.diskTotalBytes - s.diskFreeBytes);
            s.diskUsedPct = s.diskTotalBytes > 0 ? (int) Math.round((s.diskUsedBytes * 100.0) / s.diskTotalBytes) : 0;
        } catch (Throwable ignored) {
        }
    }

    private static void collectSystem(Context ctx, Snapshot s) {
        try {
            s.adbEnabled = Settings.Global.getInt(ctx.getContentResolver(), Settings.Global.ADB_ENABLED, 0) == 1;
        } catch (Throwable ignored) {
        }

        long uptimeSec = SystemClock.elapsedRealtime() / 1000L;
        long days = uptimeSec / 86400;
        long hours = (uptimeSec % 86400) / 3600;
        long mins = (uptimeSec % 3600) / 60;
        if (days > 0) {
            s.uptimeStr = String.format(Locale.US, "%dd %dh", days, hours);
        } else if (hours > 0) {
            s.uptimeStr = String.format(Locale.US, "%dh %dm", hours, mins);
        } else {
            s.uptimeStr = String.format(Locale.US, "%dm", Math.max(1, mins));
        }

        if (Build.SUPPORTED_ABIS != null && Build.SUPPORTED_ABIS.length > 0) {
            s.abis = String.join(", ", Build.SUPPORTED_ABIS);
        }

        DisplayMetrics dm = ctx.getResources().getDisplayMetrics();
        s.displayInfo = String.format(Locale.US, "%dx%d @ %ddpi (%.2fx)",
                dm.widthPixels, dm.heightPixels, dm.densityDpi, dm.density);
    }

    public static String fmtGb(long bytes) {
        double gb = bytes / (1024.0 * 1024.0 * 1024.0);
        if (gb >= 10.0) {
            return String.format(Locale.US, "%.1f GB", gb);
        }
        return String.format(Locale.US, "%.2f GB", gb);
    }

    public static String fmtGbShort(long bytes) {
        double gb = bytes / (1024.0 * 1024.0 * 1024.0);
        return String.format(Locale.US, "%.1f", gb);
    }
}
