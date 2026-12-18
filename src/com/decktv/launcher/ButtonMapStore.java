package com.decktv.launcher;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.provider.Settings;
import android.text.TextUtils;
import android.view.KeyEvent;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

public final class ButtonMapStore {

    private static final String PREFS = "decktv_keymap";
    private static final String KEY_SEEDED = "keymap_seeded_v1";
    private static final String KEY_QP_MIGRATED = "keymap_qp_migrated_v1";
    private static final String PREFIX = "k_";

    public static final String ACT_DECK_QUICKPANEL = "act:deck_quickpanel";
    public static final String ACT_DECK_HOME = "act:deck_home";
    public static final String ACT_DECK_SYSINFO = "act:deck_sysinfo";
    public static final String ACT_DECK_KEYMAP = "act:deck_keymap";
    public static final String ACT_DECK_WEBPORTAL = "act:deck_webportal";
    public static final String ACT_SETTINGS = "act:settings";
    public static final String ACT_NETWORK = "act:network";
    public static final String ACT_APPS = "act:apps";
    public static final String ACT_STORAGE = "act:storage";
    public static final String ACT_DEV = "act:dev";
    public static final String ACT_DEVICE_INFO = "act:device_info";
    public static final String ACT_IR_WIZARD = "act:ir_wizard";
    public static final String PKG_PREFIX = "pkg:";

    // onn. 4K Streaming Box keycodes (from Vendor_0957_Product_0005.kl)
    public static final int KEY_NOTIFICATION = KeyEvent.KEYCODE_NOTIFICATION;       // 83  - Settings/Gear (#Dashboard)
    public static final int KEY_SETTINGS = KeyEvent.KEYCODE_SETTINGS;               // 176 - Settings (generic/virtual)
    public static final int KEY_GUIDE = KeyEvent.KEYCODE_GUIDE;                     // 172 - Live TV / Guide
    public static final int KEY_YOUTUBE = KeyEvent.KEYCODE_BUTTON_3;                // 190 - YouTube button
    public static final int KEY_NETFLIX = KeyEvent.KEYCODE_BUTTON_4;                // 191 - Netflix button
    public static final int KEY_DISNEY = KeyEvent.KEYCODE_BUTTON_9;                 // 196 - Disney+ button
    public static final int KEY_PARAMOUNT = KeyEvent.KEYCODE_BUTTON_10;             // 197 - Paramount+ button
    public static final int KEY_PROFILE = 288;                                      // KEYCODE_PROFILE_SWITCH
    public static final int KEY_MACRO_1 = 313;                                      // KEYCODE_MACRO_1 (Star/Magic)

    private static final Set<Integer> RESERVED_KEYS = new HashSet<>(Arrays.asList(
            KeyEvent.KEYCODE_DPAD_UP,
            KeyEvent.KEYCODE_DPAD_DOWN,
            KeyEvent.KEYCODE_DPAD_LEFT,
            KeyEvent.KEYCODE_DPAD_RIGHT,
            KeyEvent.KEYCODE_DPAD_CENTER,
            KeyEvent.KEYCODE_ENTER,
            KeyEvent.KEYCODE_NUMPAD_ENTER,
            KeyEvent.KEYCODE_BACK,
            KeyEvent.KEYCODE_HOME,
            KeyEvent.KEYCODE_POWER,
            KeyEvent.KEYCODE_SLEEP,
            KeyEvent.KEYCODE_WAKEUP,
            KeyEvent.KEYCODE_VOLUME_UP,
            KeyEvent.KEYCODE_VOLUME_DOWN,
            KeyEvent.KEYCODE_VOLUME_MUTE,
            KeyEvent.KEYCODE_UNKNOWN
    ));

    public static final class ActionOption {
        public final String id;
        public final String label;
        public final String category;

        public ActionOption(String id, String label, String category) {
            this.id = id;
            this.label = label;
            this.category = category;
        }
    }

    public static final class MappingEntry {
        public final int keyCode;
        public final String actionId;

        public MappingEntry(int keyCode, String actionId) {
            this.keyCode = keyCode;
            this.actionId = actionId;
        }
    }

    private final Context ctx;
    private final SharedPreferences prefs;

    public ButtonMapStore(Context ctx) {
        this.ctx = ctx.getApplicationContext();
        this.prefs = this.ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        ensureDefaultsSeeded();
    }

    public static boolean isReservedKey(int keyCode) {
        return RESERVED_KEYS.contains(keyCode);
    }

    public void ensureDefaultsSeeded() {
        if (!prefs.getBoolean(KEY_SEEDED, false)) {
            resetDefaults();
            return;
        }
        if (!prefs.getBoolean(KEY_QP_MIGRATED, false)) {
            SharedPreferences.Editor ed = prefs.edit();
            if (ACT_SETTINGS.equals(prefs.getString(PREFIX + KEY_NOTIFICATION, null))) {
                ed.putString(PREFIX + KEY_NOTIFICATION, ACT_DECK_QUICKPANEL);
            }
            if (ACT_SETTINGS.equals(prefs.getString(PREFIX + KEY_SETTINGS, null))) {
                ed.putString(PREFIX + KEY_SETTINGS, ACT_DECK_QUICKPANEL);
            }
            ed.putBoolean(KEY_QP_MIGRATED, true);
            ed.apply();
        }
    }

    public void resetDefaults() {
        SharedPreferences.Editor ed = prefs.edit();
        for (String k : new ArrayList<>(prefs.getAll().keySet())) {
            if (k.startsWith(PREFIX)) ed.remove(k);
        }

        // Core quick-settings & TV remote buttons that stock launcherx used to intercept
        ed.putString(PREFIX + KEY_NOTIFICATION, ACT_DECK_QUICKPANEL);
        ed.putString(PREFIX + KEY_SETTINGS, ACT_DECK_QUICKPANEL);
        ed.putString(PREFIX + KEY_GUIDE, ACT_DECK_HOME);
        ed.putString(PREFIX + KEY_PROFILE, ACT_DECK_SYSINFO);

        // App shortcut buttons on onn. 4K remote (smart defaults based on installed apps)
        putIfInstalledOrFallback(ed, KEY_YOUTUBE,
                "com.google.android.youtube.tv", null);
        putIfInstalledOrFallback(ed, KEY_DISNEY,
                "com.disney.disneyplus", null);
        putIfInstalledOrFallback(ed, KEY_NETFLIX,
                "com.netflix.ninja", "org.jellyfin.androidtv");
        putIfInstalledOrFallback(ed, KEY_PARAMOUNT,
                "com.cbs.ott", "com.amazon.amazonvideo.livingroom");
        putIfInstalledOrFallback(ed, KEY_MACRO_1,
                "com.watchvelocity.android", ACT_NETWORK);

        ed.putBoolean(KEY_SEEDED, true);
        ed.putBoolean(KEY_QP_MIGRATED, true);
        ed.apply();
    }

    private void putIfInstalledOrFallback(SharedPreferences.Editor ed, int keyCode,
                                          String primaryPkg, String fallback) {
        if (primaryPkg != null && isInstalled(primaryPkg)) {
            ed.putString(PREFIX + keyCode, PKG_PREFIX + primaryPkg);
        } else if (fallback != null) {
            if (fallback.startsWith("act:")) {
                ed.putString(PREFIX + keyCode, fallback);
            } else if (isInstalled(fallback)) {
                ed.putString(PREFIX + keyCode, PKG_PREFIX + fallback);
            }
        }
    }

    private boolean isInstalled(String pkg) {
        try {
            PackageManager pm = ctx.getPackageManager();
            return pm.getLeanbackLaunchIntentForPackage(pkg) != null
                    || pm.getLaunchIntentForPackage(pkg) != null;
        } catch (Throwable ignored) {
            return false;
        }
    }

    public String getAction(int keyCode) {
        String v = prefs.getString(PREFIX + keyCode, null);
        return TextUtils.isEmpty(v) ? null : v;
    }

    public void setMapping(int keyCode, String actionId) {
        if (isReservedKey(keyCode)) return;
        if (TextUtils.isEmpty(actionId)) {
            prefs.edit().remove(PREFIX + keyCode).apply();
        } else {
            prefs.edit().putString(PREFIX + keyCode, actionId).apply();
        }
    }

    public void removeMapping(int keyCode) {
        prefs.edit().remove(PREFIX + keyCode).apply();
    }

    public List<MappingEntry> getAllMappings() {
        List<MappingEntry> list = new ArrayList<>();
        Map<String, ?> all = prefs.getAll();
        for (Map.Entry<String, ?> e : all.entrySet()) {
            if (!e.getKey().startsWith(PREFIX)) continue;
            if (!(e.getValue() instanceof String)) continue;
            String val = (String) e.getValue();
            if (TextUtils.isEmpty(val)) continue;
            try {
                int code = Integer.parseInt(e.getKey().substring(PREFIX.length()));
                list.add(new MappingEntry(code, val));
            } catch (NumberFormatException ignored) {
            }
        }

        final List<Integer> displayOrder = Arrays.asList(
                KEY_NOTIFICATION, KEY_SETTINGS, KEY_YOUTUBE, KEY_NETFLIX,
                KEY_DISNEY, KEY_PARAMOUNT, KEY_GUIDE, KEY_PROFILE, KEY_MACRO_1
        );
        Collections.sort(list, new Comparator<MappingEntry>() {
            @Override
            public int compare(MappingEntry a, MappingEntry b) {
                int ia = displayOrder.indexOf(a.keyCode);
                int ib = displayOrder.indexOf(b.keyCode);
                if (ia >= 0 && ib >= 0) return Integer.compare(ia, ib);
                if (ia >= 0) return -1;
                if (ib >= 0) return 1;
                return Integer.compare(a.keyCode, b.keyCode);
            }
        });
        return list;
    }

    public static String friendlyKeyName(int keyCode) {
        switch (keyCode) {
            case KeyEvent.KEYCODE_NOTIFICATION: return "Settings / Gear  (Dashboard)";
            case KeyEvent.KEYCODE_SETTINGS: return "Settings Key  (Alt)";
            case KeyEvent.KEYCODE_BUTTON_3: return "YouTube Button";
            case KeyEvent.KEYCODE_BUTTON_4: return "Netflix Button";
            case KeyEvent.KEYCODE_BUTTON_9: return "Disney+ Button";
            case KeyEvent.KEYCODE_BUTTON_10: return "Paramount+ Button";
            case KeyEvent.KEYCODE_GUIDE: return "Live TV / Guide Button";
            case 288: return "Profile / Account Button";
            case 313: return "Star / Magic Button";
            case KeyEvent.KEYCODE_CHANNEL_UP: return "Channel Up (CH+)";
            case KeyEvent.KEYCODE_CHANNEL_DOWN: return "Channel Down (CH-)";
            case KeyEvent.KEYCODE_TV_INPUT: return "TV Input Button";
            case KeyEvent.KEYCODE_MENU: return "Menu Button";
            case KeyEvent.KEYCODE_INFO: return "Info Button";
            case KeyEvent.KEYCODE_BOOKMARK: return "Bookmark Button";
            case KeyEvent.KEYCODE_PROG_RED: return "Red Button";
            case KeyEvent.KEYCODE_PROG_GREEN: return "Green Button";
            case KeyEvent.KEYCODE_PROG_YELLOW: return "Yellow Button";
            case KeyEvent.KEYCODE_PROG_BLUE: return "Blue Button";
            case KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE: return "Play / Pause";
            case KeyEvent.KEYCODE_MEDIA_REWIND: return "Rewind";
            case KeyEvent.KEYCODE_MEDIA_FAST_FORWARD: return "Fast Forward";
            default: {
                String raw = KeyEvent.keyCodeToString(keyCode);
                if (raw.startsWith("KEYCODE_")) raw = raw.substring(8);
                return raw + "  (#" + keyCode + ")";
            }
        }
    }

    public static String rawKeyTag(int keyCode) {
        String raw = KeyEvent.keyCodeToString(keyCode);
        if (raw.startsWith("KEYCODE_")) raw = raw.substring(8);
        return raw + " • " + keyCode;
    }

    public String describeAction(String actionId, List<AppRepository.AppEntry> apps) {
        if (TextUtils.isEmpty(actionId)) return "Unmapped";
        if (ACT_DECK_QUICKPANEL.equals(actionId)) return "Quick Panel & Notifications";
        if (ACT_DECK_HOME.equals(actionId)) return "DeckTV Home";
        if (ACT_DECK_SYSINFO.equals(actionId)) return "DeckTV Sys Info";
        if (ACT_DECK_KEYMAP.equals(actionId)) return "DeckTV Remote Keys";
        if (ACT_DECK_WEBPORTAL.equals(actionId)) return "DeckTV Web Portal";
        if (ACT_SETTINGS.equals(actionId)) return "Android Settings";
        if (ACT_NETWORK.equals(actionId)) return "Network Settings";
        if (ACT_APPS.equals(actionId)) return "Apps Settings";
        if (ACT_STORAGE.equals(actionId)) return "Storage Settings";
        if (ACT_DEV.equals(actionId)) return "Developer Options";
        if (ACT_DEVICE_INFO.equals(actionId)) return "Device Info";
        if (ACT_IR_WIZARD.equals(actionId)) return "Set Up Remote Buttons (IR)";
        if (actionId.startsWith(PKG_PREFIX)) {
            String pkg = actionId.substring(PKG_PREFIX.length());
            if (apps != null) {
                for (AppRepository.AppEntry e : apps) {
                    if (pkg.equals(e.packageName)) return e.label;
                }
            }
            try {
                PackageManager pm = ctx.getPackageManager();
                CharSequence lbl = pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0));
                if (lbl != null && lbl.length() > 0) return lbl.toString();
            } catch (Throwable ignored) {
            }
            return pkg;
        }
        return actionId;
    }

    public List<ActionOption> getAvailableActions(List<AppRepository.AppEntry> apps) {
        List<ActionOption> opts = new ArrayList<>();
        opts.add(new ActionOption(ACT_DECK_QUICKPANEL, "Quick Panel & Notifications", "DECKTV"));
        opts.add(new ActionOption(ACT_SETTINGS, "Android Settings", "SYSTEM"));
        opts.add(new ActionOption(ACT_DECK_HOME, "DeckTV Home", "DECKTV"));
        opts.add(new ActionOption(ACT_DECK_SYSINFO, "DeckTV Sys Info", "DECKTV"));
        opts.add(new ActionOption(ACT_DECK_KEYMAP, "DeckTV Remote Keys", "DECKTV"));
        opts.add(new ActionOption(ACT_DECK_WEBPORTAL, "DeckTV Web Portal", "DECKTV"));
        opts.add(new ActionOption(ACT_NETWORK, "Network Settings", "SYSTEM"));
        opts.add(new ActionOption(ACT_APPS, "Apps Settings", "SYSTEM"));
        opts.add(new ActionOption(ACT_STORAGE, "Storage Settings", "SYSTEM"));
        opts.add(new ActionOption(ACT_DEV, "Developer Options", "SYSTEM"));
        opts.add(new ActionOption(ACT_DEVICE_INFO, "Device Info", "SYSTEM"));
        opts.add(new ActionOption(ACT_IR_WIZARD, "Set Up Remote Buttons (IR)", "SYSTEM"));

        if (apps != null) {
            for (AppRepository.AppEntry app : apps) {
                opts.add(new ActionOption(PKG_PREFIX + app.packageName, app.label, "APP"));
            }
        }
        return opts;
    }

    public boolean executeAction(Context execCtx, String actionId) {
        if (TextUtils.isEmpty(actionId)) return false;
        try {
            if (ACT_DECK_QUICKPANEL.equals(actionId)) {
                if (QuickPanelActivity.isShowing()) {
                    QuickPanelActivity.dismissIfShowing();
                } else {
                    Intent i = new Intent(execCtx, QuickPanelActivity.class);
                    i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
                    execCtx.startActivity(i);
                }
                return true;
            }
            if (ACT_DECK_HOME.equals(actionId)) {
                Intent i = new Intent(execCtx, MainActivity.class);
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
                execCtx.startActivity(i);
                return true;
            }
            if (ACT_DECK_SYSINFO.equals(actionId)) {
                Intent i = new Intent(execCtx, MainActivity.class);
                i.putExtra(MainActivity.EXTRA_OPEN_MODAL, MainActivity.MODAL_SYSINFO);
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
                execCtx.startActivity(i);
                return true;
            }
            if (ACT_DECK_KEYMAP.equals(actionId)) {
                Intent i = new Intent(execCtx, MainActivity.class);
                i.putExtra(MainActivity.EXTRA_OPEN_MODAL, MainActivity.MODAL_KEYMAP);
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
                execCtx.startActivity(i);
                return true;
            }
            if (ACT_DECK_WEBPORTAL.equals(actionId)) {
                Intent i = new Intent(execCtx, MainActivity.class);
                i.putExtra(MainActivity.EXTRA_OPEN_MODAL, MainActivity.MODAL_WEBPORTAL);
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
                execCtx.startActivity(i);
                return true;
            }
            if (ACT_SETTINGS.equals(actionId)) return launchSystemAction(execCtx, Settings.ACTION_SETTINGS);
            if (ACT_NETWORK.equals(actionId)) return launchSystemAction(execCtx, Settings.ACTION_WIFI_SETTINGS);
            if (ACT_APPS.equals(actionId)) return launchSystemAction(execCtx, Settings.ACTION_MANAGE_ALL_APPLICATIONS_SETTINGS);
            if (ACT_STORAGE.equals(actionId)) return launchSystemAction(execCtx, Settings.ACTION_INTERNAL_STORAGE_SETTINGS);
            if (ACT_DEV.equals(actionId)) return launchSystemAction(execCtx, Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS);
            if (ACT_DEVICE_INFO.equals(actionId)) return launchSystemAction(execCtx, Settings.ACTION_DEVICE_INFO_SETTINGS);
            if (ACT_IR_WIZARD.equals(actionId)) {
                if (launchSystemAction(execCtx, "com.google.android.tv.IR_WIZARD")) return true;
                return launchSystemAction(execCtx, Settings.ACTION_SETTINGS);
            }
            if (actionId.startsWith(PKG_PREFIX)) {
                String pkg = actionId.substring(PKG_PREFIX.length());
                PackageManager pm = execCtx.getPackageManager();
                Intent i = pm.getLeanbackLaunchIntentForPackage(pkg);
                if (i == null) i = pm.getLaunchIntentForPackage(pkg);
                if (i != null) {
                    i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    execCtx.startActivity(i);
                    return true;
                }
            }
        } catch (Throwable t) {
            Toast.makeText(execCtx.getApplicationContext(), "Shortcut failed: " + t.getMessage(), Toast.LENGTH_SHORT).show();
        }
        return false;
    }

    private boolean launchSystemAction(Context execCtx, String action) {
        try {
            Intent i = new Intent(action);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            execCtx.startActivity(i);
            return true;
        } catch (Throwable ignored) {
            return false;
        }
    }
}
