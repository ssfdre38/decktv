package com.decktv.launcher;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.drawable.Drawable;
import android.text.TextUtils;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public final class AppRepository {

    private static final String PREFS_NAME = "decktv_prefs";
    private static final String KEY_PINNED = "pinned_packages";
    private static final String KEY_SEEDED = "pinned_seeded_v2";

    private static final List<String> DEFAULT_PIN_PRIORITY = Arrays.asList(
            "org.jellyfin.androidtv",
            "com.google.android.youtube.tv",
            "com.disney.disneyplus",
            "com.amazon.amazonvideo.livingroom",
            "com.watchvelocity.android",
            "com.netflix.ninja",
            "com.plexapp.android",
            "com.tcl.browser",
            "com.cxinventor.file.explorer",
            "com.google.android.youtube.tvmusic",
            "com.android.vending"
    );

    public static final class AppEntry {
        public final String packageName;
        public final String activityName;
        public final String label;
        public final boolean isTvApp;
        public final boolean isSystemApp;
        public final Drawable banner;
        public final Drawable icon;
        public final int accentColor;
        public final String versionName;

        public AppEntry(String packageName, String activityName, String label,
                        boolean isTvApp, boolean isSystemApp,
                        Drawable banner, Drawable icon, int accentColor, String versionName) {
            this.packageName = packageName;
            this.activityName = activityName;
            this.label = label;
            this.isTvApp = isTvApp;
            this.isSystemApp = isSystemApp;
            this.banner = banner;
            this.icon = icon;
            this.accentColor = accentColor;
            this.versionName = versionName;
        }
    }

    private final Context ctx;
    private final SharedPreferences prefs;

    public AppRepository(Context ctx) {
        this.ctx = ctx.getApplicationContext();
        this.prefs = this.ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
    }

    public List<AppEntry> loadAllApps() {
        PackageManager pm = ctx.getPackageManager();
        String selfPkg = ctx.getPackageName();

        Map<String, ResolveInfo> tvMap = new LinkedHashMap<>();
        Intent tvIntent = new Intent(Intent.ACTION_MAIN);
        tvIntent.addCategory(Intent.CATEGORY_LEANBACK_LAUNCHER);
        List<ResolveInfo> tvList = pm.queryIntentActivities(tvIntent, 0);
        if (tvList != null) {
            for (ResolveInfo ri : tvList) {
                if (ri.activityInfo == null) continue;
                String pkg = ri.activityInfo.packageName;
                if (selfPkg.equals(pkg)) continue;
                if (!tvMap.containsKey(pkg)) {
                    tvMap.put(pkg, ri);
                }
            }
        }

        Map<String, ResolveInfo> stdMap = new LinkedHashMap<>();
        Intent stdIntent = new Intent(Intent.ACTION_MAIN);
        stdIntent.addCategory(Intent.CATEGORY_LAUNCHER);
        List<ResolveInfo> stdList = pm.queryIntentActivities(stdIntent, 0);
        if (stdList != null) {
            for (ResolveInfo ri : stdList) {
                if (ri.activityInfo == null) continue;
                String pkg = ri.activityInfo.packageName;
                if (selfPkg.equals(pkg)) continue;
                if (!tvMap.containsKey(pkg) && !stdMap.containsKey(pkg)) {
                    stdMap.put(pkg, ri);
                }
            }
        }

        List<AppEntry> entries = new ArrayList<>();
        for (Map.Entry<String, ResolveInfo> e : tvMap.entrySet()) {
            entries.add(buildEntry(pm, e.getValue(), true));
        }
        for (Map.Entry<String, ResolveInfo> e : stdMap.entrySet()) {
            entries.add(buildEntry(pm, e.getValue(), false));
        }

        Collections.sort(entries, new Comparator<AppEntry>() {
            @Override
            public int compare(AppEntry a, AppEntry b) {
                return a.label.toLowerCase(Locale.US).compareTo(b.label.toLowerCase(Locale.US));
            }
        });

        seedDefaultPinsIfNeeded(entries);
        return entries;
    }

    private AppEntry buildEntry(PackageManager pm, ResolveInfo ri, boolean isTvApp) {
        String pkg = ri.activityInfo.packageName;
        String act = ri.activityInfo.name;
        CharSequence lblSeq = ri.loadLabel(pm);
        String label = (lblSeq != null && lblSeq.length() > 0) ? lblSeq.toString().trim() : pkg;

        ApplicationInfo appInfo = ri.activityInfo.applicationInfo;
        boolean isSys = appInfo != null && (appInfo.flags & ApplicationInfo.FLAG_SYSTEM) != 0;

        Drawable banner = null;
        try {
            banner = ri.activityInfo.loadBanner(pm);
            if (banner == null && appInfo != null) {
                banner = appInfo.loadBanner(pm);
            }
        } catch (Throwable ignored) {
        }

        Drawable icon = null;
        try {
            icon = ri.activityInfo.loadIcon(pm);
            if (icon == null) {
                icon = pm.getApplicationIcon(pkg);
            }
        } catch (Throwable ignored) {
        }

        String ver = "";
        try {
            PackageInfo pi = pm.getPackageInfo(pkg, 0);
            if (pi != null && pi.versionName != null) {
                ver = pi.versionName;
            }
        } catch (Throwable ignored) {
        }

        int accent = (banner == null) ? extractAccentColor(icon, pkg) : Color.rgb(24, 34, 52);
        return new AppEntry(pkg, act, label, isTvApp, isSys, banner, icon, accent, ver);
    }

    private int extractAccentColor(Drawable icon, String pkg) {
        if (icon != null) {
            try {
                Bitmap bmp = Bitmap.createBitmap(24, 24, Bitmap.Config.ARGB_8888);
                Canvas c = new Canvas(bmp);
                icon.setBounds(0, 0, 24, 24);
                icon.draw(c);
                long rSum = 0, gSum = 0, bSum = 0, count = 0;
                float[] hsv = new float[3];
                for (int y = 2; y < 22; y += 2) {
                    for (int x = 2; x < 22; x += 2) {
                        int px = bmp.getPixel(x, y);
                        if (Color.alpha(px) < 160) continue;
                        Color.colorToHSV(px, hsv);
                        if (hsv[1] > 0.25f && hsv[2] > 0.2f) {
                            rSum += Color.red(px);
                            gSum += Color.green(px);
                            bSum += Color.blue(px);
                            count++;
                        }
                    }
                }
                bmp.recycle();
                if (count > 0) {
                    int r = (int) ((rSum / count) * 0.42f);
                    int g = (int) ((gSum / count) * 0.42f);
                    int b = (int) ((bSum / count) * 0.42f);
                    return Color.rgb(Math.max(18, r), Math.max(24, g), Math.max(36, b));
                }
            } catch (Throwable ignored) {
            }
        }
        int h = Math.abs(pkg.hashCode()) % 360;
        return Color.HSVToColor(new float[]{h, 0.45f, 0.28f});
    }

    private void seedDefaultPinsIfNeeded(List<AppEntry> allApps) {
        if (prefs.getBoolean(KEY_SEEDED, false)) return;
        Map<String, AppEntry> byPkg = new LinkedHashMap<>();
        for (AppEntry e : allApps) {
            byPkg.put(e.packageName, e);
        }
        List<String> seeded = new ArrayList<>();
        for (String preferred : DEFAULT_PIN_PRIORITY) {
            if (byPkg.containsKey(preferred)) {
                seeded.add(preferred);
                if (seeded.size() >= 5) break;
            }
        }
        if (seeded.isEmpty()) {
            for (AppEntry e : allApps) {
                seeded.add(e.packageName);
                if (seeded.size() >= 5) break;
            }
        }
        savePinnedOrder(seeded);
        prefs.edit().putBoolean(KEY_SEEDED, true).apply();
    }

    public List<String> getPinnedPackages() {
        String raw = prefs.getString(KEY_PINNED, "");
        List<String> out = new ArrayList<>();
        if (!TextUtils.isEmpty(raw)) {
            for (String part : raw.split(",")) {
                String trimmed = part.trim();
                if (!trimmed.isEmpty() && !out.contains(trimmed)) {
                    out.add(trimmed);
                }
            }
        }
        return out;
    }

    public void savePinnedOrder(List<String> pkgs) {
        prefs.edit().putString(KEY_PINNED, TextUtils.join(",", pkgs)).apply();
    }

    public boolean isPinned(String pkg) {
        return getPinnedPackages().contains(pkg);
    }

    public void togglePin(String pkg) {
        List<String> list = getPinnedPackages();
        if (list.contains(pkg)) {
            list.remove(pkg);
        } else {
            list.add(pkg);
        }
        savePinnedOrder(list);
    }

    public void movePinned(String pkg, int delta) {
        List<String> list = getPinnedPackages();
        int idx = list.indexOf(pkg);
        if (idx < 0) return;
        int target = idx + delta;
        if (target < 0 || target >= list.size()) return;
        Collections.swap(list, idx, target);
        savePinnedOrder(list);
    }

    public List<AppEntry> getPinnedEntries(List<AppEntry> allApps) {
        Map<String, AppEntry> byPkg = new LinkedHashMap<>();
        for (AppEntry e : allApps) {
            byPkg.put(e.packageName, e);
        }
        List<AppEntry> result = new ArrayList<>();
        for (String pkg : getPinnedPackages()) {
            AppEntry e = byPkg.get(pkg);
            if (e != null) {
                result.add(e);
            }
        }
        return result;
    }

    public boolean launchApp(Context activityCtx, AppEntry app) {
        PackageManager pm = activityCtx.getPackageManager();
        try {
            Intent intent = null;
            if (app.isTvApp) {
                intent = pm.getLeanbackLaunchIntentForPackage(app.packageName);
            }
            if (intent == null) {
                intent = pm.getLaunchIntentForPackage(app.packageName);
            }
            if (intent == null && app.activityName != null) {
                intent = new Intent(Intent.ACTION_MAIN);
                intent.addCategory(app.isTvApp ? Intent.CATEGORY_LEANBACK_LAUNCHER : Intent.CATEGORY_LAUNCHER);
                intent.setComponent(new ComponentName(app.packageName, app.activityName));
            }
            if (intent != null) {
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                activityCtx.startActivity(intent);
                return true;
            }
        } catch (Throwable ignored) {
        }
        return false;
    }
}
