package com.decktv.launcher;

import android.app.Notification;
import android.app.PendingIntent;
import android.content.Context;
import android.content.pm.PackageManager;
import android.graphics.drawable.Drawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;
import android.text.TextUtils;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

public class DeckNotificationService extends NotificationListenerService {

    public static final class NotificationItem {
        public final String key;
        public final String packageName;
        public final String appName;
        public final Drawable appIcon;
        public final String title;
        public final String text;
        public final long postTime;
        public final boolean clearable;
        public final boolean ongoing;
        public final PendingIntent contentIntent;
        public final Notification.Action[] actions;

        public NotificationItem(String key, String packageName, String appName, Drawable appIcon,
                                String title, String text, long postTime,
                                boolean clearable, boolean ongoing,
                                PendingIntent contentIntent, Notification.Action[] actions) {
            this.key = key;
            this.packageName = packageName;
            this.appName = appName;
            this.appIcon = appIcon;
            this.title = title;
            this.text = text;
            this.postTime = postTime;
            this.clearable = clearable;
            this.ongoing = ongoing;
            this.contentIntent = contentIntent;
            this.actions = actions;
        }
    }

    private static volatile DeckNotificationService instance = null;
    private static volatile boolean connected = false;
    private static final CopyOnWriteArrayList<Runnable> listeners = new CopyOnWriteArrayList<>();
    private static final Handler mainHandler = new Handler(Looper.getMainLooper());

    public static boolean isConnected() {
        return connected && instance != null;
    }

    public static void addChangeListener(Runnable r) {
        if (r != null && !listeners.contains(r)) {
            listeners.add(r);
        }
    }

    public static void removeChangeListener(Runnable r) {
        listeners.remove(r);
    }

    private static void notifyChanged() {
        mainHandler.post(new Runnable() {
            @Override
            public void run() {
                for (Runnable r : listeners) {
                    try {
                        r.run();
                    } catch (Throwable ignored) {
                    }
                }
            }
        });
    }

    @Override
    public void onListenerConnected() {
        super.onListenerConnected();
        instance = this;
        connected = true;
        notifyChanged();
    }

    @Override
    public void onListenerDisconnected() {
        connected = false;
        instance = null;
        notifyChanged();
        super.onListenerDisconnected();
    }

    @Override
    public void onDestroy() {
        connected = false;
        if (instance == this) {
            instance = null;
        }
        super.onDestroy();
    }

    @Override
    public void onNotificationPosted(StatusBarNotification sbn) {
        notifyChanged();
    }

    @Override
    public void onNotificationRemoved(StatusBarNotification sbn) {
        notifyChanged();
    }

    public static int getNotificationCount(Context ctx) {
        return getItems(ctx).size();
    }

    public static List<NotificationItem> getItems(Context ctx) {
        List<NotificationItem> result = new ArrayList<>();
        DeckNotificationService svc = instance;
        if (svc == null || !connected) return result;

        StatusBarNotification[] raw;
        try {
            raw = svc.getActiveNotifications();
        } catch (Throwable t) {
            return result;
        }
        if (raw == null) return result;

        PackageManager pm = ctx.getPackageManager();
        for (StatusBarNotification sbn : raw) {
            if (sbn == null) continue;
            Notification n = sbn.getNotification();
            if (n == null) continue;

            // Skip group summary headers that carry no standalone text
            boolean isGroupSummary = (n.flags & Notification.FLAG_GROUP_SUMMARY) != 0;

            Bundle extras = n.extras;
            String title = extractCharSeq(extras, Notification.EXTRA_TITLE);
            String bigText = extractCharSeq(extras, Notification.EXTRA_BIG_TEXT);
            String body = !TextUtils.isEmpty(bigText) ? bigText : extractCharSeq(extras, Notification.EXTRA_TEXT);
            if (TextUtils.isEmpty(body)) {
                body = extractCharSeq(extras, Notification.EXTRA_SUB_TEXT);
            }
            if (TextUtils.isEmpty(title) && TextUtils.isEmpty(body)) {
                continue;
            }
            if (isGroupSummary && TextUtils.isEmpty(body)) {
                continue;
            }

            String pkg = sbn.getPackageName();
            String appName = pkg;
            Drawable icon = null;
            try {
                CharSequence lbl = pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0));
                if (lbl != null && lbl.length() > 0) appName = lbl.toString();
                icon = pm.getApplicationIcon(pkg);
            } catch (Throwable ignored) {
            }

            if (TextUtils.isEmpty(title)) {
                title = appName;
            }

            result.add(new NotificationItem(
                    sbn.getKey(),
                    pkg,
                    appName,
                    icon,
                    title,
                    body == null ? "" : body,
                    sbn.getPostTime(),
                    sbn.isClearable(),
                    sbn.isOngoing(),
                    n.contentIntent,
                    n.actions
            ));
        }

        Collections.sort(result, new Comparator<NotificationItem>() {
            @Override
            public int compare(NotificationItem a, NotificationItem b) {
                return Long.compare(b.postTime, a.postTime);
            }
        });
        return result;
    }

    private static String extractCharSeq(Bundle extras, String key) {
        if (extras == null) return "";
        CharSequence cs = extras.getCharSequence(key);
        return cs == null ? "" : cs.toString().trim();
    }

    public static boolean dismiss(String key) {
        DeckNotificationService svc = instance;
        if (svc == null || !connected || TextUtils.isEmpty(key)) return false;
        try {
            svc.cancelNotification(key);
            return true;
        } catch (Throwable ignored) {
            return false;
        }
    }

    public static int dismissAllClearable() {
        DeckNotificationService svc = instance;
        if (svc == null || !connected) return 0;
        int count = 0;
        try {
            StatusBarNotification[] raw = svc.getActiveNotifications();
            if (raw != null) {
                for (StatusBarNotification sbn : raw) {
                    if (sbn != null && sbn.isClearable()) {
                        svc.cancelNotification(sbn.getKey());
                        count++;
                    }
                }
            }
        } catch (Throwable ignored) {
        }
        return count;
    }
}
