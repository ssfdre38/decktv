package com.decktv.launcher;

import android.app.Activity;
import android.app.Notification;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.media.AudioManager;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.text.TextUtils;
import android.text.format.DateUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.DecelerateInterpolator;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

public class QuickPanelActivity extends Activity {

    private static volatile QuickPanelActivity activeInstance = null;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final SimpleDateFormat clockFmt = new SimpleDateFormat("h:mm", Locale.US);
    private final SimpleDateFormat amPmFmt = new SimpleDateFormat("a", Locale.US);
    private final SimpleDateFormat dateFmt = new SimpleDateFormat("EEE, MMM d", Locale.US);

    private FrameLayout rootFrame;
    private LinearLayout drawerPanel;
    private FrameLayout actionModal;
    private TextView tvClock;
    private TextView tvAmPm;
    private TextView tvDate;
    private TextView tvIpBadge;
    private TextView tvTelemetryLine;
    private TextView tvNotifHeader;
    private TextView btnClearAll;
    private LinearLayout notifListBox;
    private TextView tileNetSub;
    private TextView tileDiskSub;
    private TextView tileDevSub;

    private View firstTile;
    private View returnFocusView;
    private boolean closing = false;

    private final Runnable notifChangeListener = new Runnable() {
        @Override
        public void run() {
            renderNotifications();
        }
    };

    private final Runnable clockTicker = new Runnable() {
        @Override
        public void run() {
            updateHeaderAndTelemetry();
            handler.postDelayed(this, 2000L);
        }
    };

    public static boolean isShowing() {
        QuickPanelActivity a = activeInstance;
        return a != null && !a.isFinishing() && !a.isDestroyed();
    }

    public static void dismissIfShowing() {
        final QuickPanelActivity a = activeInstance;
        if (a != null && !a.isFinishing()) {
            a.runOnUiThread(new Runnable() {
                @Override public void run() { a.animateClose(); }
            });
        }
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        activeInstance = this;
        buildUi();
        updateHeaderAndTelemetry();
        renderNotifications();

        // Smooth right-edge slide-in
        drawerPanel.setTranslationX(dp(430));
        drawerPanel.animate()
                .translationX(0f)
                .setDuration(180)
                .setInterpolator(new DecelerateInterpolator())
                .start();

        handler.post(new Runnable() {
            @Override
            public void run() {
                if (firstTile != null) firstTile.requestFocus();
            }
        });
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        // Pressing Gear / Quick Panel again while open toggles drawer closed
        animateClose();
    }

    @Override
    protected void onResume() {
        super.onResume();
        activeInstance = this;
        DeckNotificationService.addChangeListener(notifChangeListener);
        updateHeaderAndTelemetry();
        renderNotifications();
        handler.removeCallbacks(clockTicker);
        handler.postDelayed(clockTicker, 2000L);
    }

    @Override
    protected void onPause() {
        super.onPause();
        DeckNotificationService.removeChangeListener(notifChangeListener);
        handler.removeCallbacks(clockTicker);
    }

    @Override
    protected void onDestroy() {
        if (activeInstance == this) {
            activeInstance = null;
        }
        super.onDestroy();
    }

    private void animateClose() {
        if (closing) return;
        closing = true;
        if (drawerPanel != null) {
            drawerPanel.animate()
                    .translationX(dp(430))
                    .setDuration(140)
                    .withEndAction(new Runnable() {
                        @Override
                        public void run() {
                            finish();
                            overridePendingTransition(0, 0);
                        }
                    })
                    .start();
        } else {
            finish();
            overridePendingTransition(0, 0);
        }
    }

    private void buildUi() {
        rootFrame = new FrameLayout(this);
        rootFrame.setBackgroundColor(Color.argb(120, 4, 8, 16));

        // Tapping outside dismisses drawer
        View outsideTap = new View(this);
        outsideTap.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { animateClose(); }
        });
        rootFrame.addView(outsideTap, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

        // Right-side slide-over glass panel
        drawerPanel = new LinearLayout(this);
        drawerPanel.setOrientation(LinearLayout.VERTICAL);
        drawerPanel.setClipChildren(false);
        drawerPanel.setClipToPadding(false);
        drawerPanel.setPadding(dp(20), dp(18), dp(20), dp(14));

        GradientDrawable panelBg = new GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{Color.parseColor("#F50C1425"), Color.parseColor("#F5080E1B")});
        float r = dp(18);
        panelBg.setCornerRadii(new float[]{r, r, 0, 0, 0, 0, r, r});
        panelBg.setStroke(dp(1.5f), Color.parseColor("#2A4365"));
        drawerPanel.setBackground(panelBg);

        // 1. Header: Clock + IP pill
        drawerPanel.addView(buildHeader());

        // 2. Telemetry summary strip
        tvTelemetryLine = new TextView(this);
        tvTelemetryLine.setText("Loading telemetry...");
        tvTelemetryLine.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f);
        tvTelemetryLine.setTextColor(UiFactory.COLOR_TEXT_SECONDARY);
        tvTelemetryLine.setSingleLine(true);
        tvTelemetryLine.setPadding(dp(10), dp(6), dp(10), dp(6));
        tvTelemetryLine.setBackground(UiFactory.roundedRect(this, Color.parseColor("#111B2E"), UiFactory.COLOR_BORDER, 1f, 8f));
        LinearLayout.LayoutParams telLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        telLp.topMargin = dp(10);
        drawerPanel.addView(tvTelemetryLine, telLp);

        // 3. Quick Settings 3x2 Tile Grid
        TextView qsLabel = UiFactory.createSectionLabel(this, "QUICK SETTINGS");
        LinearLayout.LayoutParams qslLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        qslLp.topMargin = dp(12);
        qslLp.bottomMargin = dp(6);
        drawerPanel.addView(qsLabel, qslLp);

        drawerPanel.addView(buildQuickTileGrid());

        // 4. DeckTV quick strip
        LinearLayout deckStrip = new LinearLayout(this);
        deckStrip.setOrientation(LinearLayout.HORIZONTAL);
        deckStrip.setClipChildren(false);
        deckStrip.setClipToPadding(false);
        LinearLayout.LayoutParams dsLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        dsLp.topMargin = dp(10);

        TextView pHome = createMiniPill("Home", new Runnable() {
            @Override public void run() { launchAction(ButtonMapStore.ACT_DECK_HOME); }
        });
        TextView pWeb = createMiniPill("Web Portal", new Runnable() {
            @Override public void run() { launchAction(ButtonMapStore.ACT_DECK_WEBPORTAL); }
        });
        TextView pKeys = createMiniPill("Keys", new Runnable() {
            @Override public void run() { launchAction(ButtonMapStore.ACT_DECK_KEYMAP); }
        });
        TextView pInfo = createMiniPill("Sys Info", new Runnable() {
            @Override public void run() { launchAction(ButtonMapStore.ACT_DECK_SYSINFO); }
        });

        LinearLayout.LayoutParams mp1 = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 0.85f);
        mp1.rightMargin = dp(6);
        LinearLayout.LayoutParams mp2 = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1.25f);
        mp2.rightMargin = dp(6);
        LinearLayout.LayoutParams mp3 = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 0.78f);
        mp3.rightMargin = dp(6);
        LinearLayout.LayoutParams mp4 = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 0.95f);

        deckStrip.addView(pHome, mp1);
        deckStrip.addView(pWeb, mp2);
        deckStrip.addView(pKeys, mp3);
        deckStrip.addView(pInfo, mp4);
        drawerPanel.addView(deckStrip, dsLp);

        // Divider
        View div = new View(this);
        div.setBackgroundColor(UiFactory.COLOR_BORDER);
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(1));
        dlp.topMargin = dp(12);
        dlp.bottomMargin = dp(10);
        drawerPanel.addView(div, dlp);

        // 5. Notifications Header + Clear All
        LinearLayout notifHeaderRow = new LinearLayout(this);
        notifHeaderRow.setOrientation(LinearLayout.HORIZONTAL);
        notifHeaderRow.setGravity(Gravity.CENTER_VERTICAL);

        tvNotifHeader = UiFactory.createSectionLabel(this, "NOTIFICATIONS");
        notifHeaderRow.addView(tvNotifHeader, new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        btnClearAll = createMiniPill("Clear All", new Runnable() {
            @Override
            public void run() {
                int removed = DeckNotificationService.dismissAllClearable();
                if (removed > 0) {
                    Toast.makeText(QuickPanelActivity.this, "Cleared " + removed + " notification(s)", Toast.LENGTH_SHORT).show();
                }
                renderNotifications();
            }
        });
        btnClearAll.setVisibility(View.GONE);
        notifHeaderRow.addView(btnClearAll);
        drawerPanel.addView(notifHeaderRow);

        // Scrollable Notifications List
        ScrollView notifScroll = new ScrollView(this);
        notifScroll.setVerticalScrollBarEnabled(true);
        notifScroll.setClipChildren(false);
        notifScroll.setClipToPadding(false);
        notifListBox = new LinearLayout(this);
        notifListBox.setOrientation(LinearLayout.VERTICAL);
        notifListBox.setClipChildren(false);
        notifListBox.setClipToPadding(false);
        notifListBox.setPadding(dp(4), dp(8), dp(4), dp(8));
        notifScroll.addView(notifListBox);

        drawerPanel.addView(notifScroll, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));

        // 6. Footer Hint
        TextView hint = new TextView(this);
        hint.setText("OK Open   •   HOLD OK / MENU Actions & Dismiss   •   BACK Close");
        hint.setTextSize(TypedValue.COMPLEX_UNIT_SP, 9.5f);
        hint.setTextColor(UiFactory.COLOR_TEXT_MUTED);
        hint.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        hlp.topMargin = dp(6);
        drawerPanel.addView(hint, hlp);

        FrameLayout.LayoutParams panelLp = new FrameLayout.LayoutParams(dp(412), FrameLayout.LayoutParams.MATCH_PARENT);
        panelLp.gravity = Gravity.END;
        rootFrame.addView(drawerPanel, panelLp);

        // Sub-modal for notification actions
        actionModal = new FrameLayout(this);
        actionModal.setBackgroundColor(Color.argb(190, 4, 8, 16));
        actionModal.setVisibility(View.GONE);
        actionModal.setClickable(true);
        rootFrame.addView(actionModal, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

        setContentView(rootFrame);
    }

    private LinearLayout buildHeader() {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);

        LinearLayout left = new LinearLayout(this);
        left.setOrientation(LinearLayout.VERTICAL);

        LinearLayout timeLine = new LinearLayout(this);
        timeLine.setOrientation(LinearLayout.HORIZONTAL);
        timeLine.setGravity(Gravity.BOTTOM);

        tvClock = new TextView(this);
        tvClock.setText("12:00");
        tvClock.setTextSize(TypedValue.COMPLEX_UNIT_SP, 24f);
        tvClock.setTextColor(UiFactory.COLOR_TEXT_PRIMARY);
        tvClock.setTypeface(Typeface.create("sans-serif-light", Typeface.BOLD));
        tvClock.setIncludeFontPadding(false);
        timeLine.addView(tvClock);

        tvAmPm = new TextView(this);
        tvAmPm.setText("PM");
        tvAmPm.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f);
        tvAmPm.setTextColor(UiFactory.COLOR_FOCUS);
        tvAmPm.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        LinearLayout.LayoutParams amlp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        amlp.leftMargin = dp(4);
        amlp.bottomMargin = dp(2);
        timeLine.addView(tvAmPm, amlp);
        left.addView(timeLine);

        tvDate = new TextView(this);
        tvDate.setText("Quick Panel");
        tvDate.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f);
        tvDate.setTextColor(UiFactory.COLOR_TEXT_SECONDARY);
        left.addView(tvDate);

        row.addView(left, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        tvIpBadge = new TextView(this);
        tvIpBadge.setText("● Connecting...");
        tvIpBadge.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f);
        tvIpBadge.setTextColor(UiFactory.COLOR_EMERALD);
        tvIpBadge.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        tvIpBadge.setPadding(dp(9), dp(5), dp(9), dp(5));
        tvIpBadge.setBackground(UiFactory.roundedRect(this, Color.parseColor("#111C30"), UiFactory.COLOR_BORDER, 1f, 10f));
        row.addView(tvIpBadge);

        return row;
    }

    private LinearLayout buildQuickTileGrid() {
        LinearLayout grid = new LinearLayout(this);
        grid.setOrientation(LinearLayout.VERTICAL);
        grid.setClipChildren(false);
        grid.setClipToPadding(false);
        grid.setPadding(dp(2), dp(2), dp(2), dp(2));

        LinearLayout row1 = new LinearLayout(this);
        row1.setOrientation(LinearLayout.HORIZONTAL);
        row1.setClipChildren(false);
        row1.setClipToPadding(false);
        LinearLayout row2 = new LinearLayout(this);
        row2.setOrientation(LinearLayout.HORIZONTAL);
        row2.setClipChildren(false);
        row2.setClipToPadding(false);
        LinearLayout.LayoutParams r2lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        r2lp.topMargin = dp(9);

        TileHolder tSettings = createTile("Settings", "All TV settings", new Runnable() {
            @Override public void run() { launchAction(ButtonMapStore.ACT_SETTINGS); }
        });
        TileHolder tNetwork = createTile("Network", "Wi-Fi", new Runnable() {
            @Override public void run() { launchAction(ButtonMapStore.ACT_NETWORK); }
        });
        TileHolder tApps = createTile("Apps", "Manage & stop", new Runnable() {
            @Override public void run() { launchAction(ButtonMapStore.ACT_APPS); }
        });

        TileHolder tStorage = createTile("Storage", "-- free", new Runnable() {
            @Override public void run() { launchAction(ButtonMapStore.ACT_STORAGE); }
        });
        TileHolder tRemote = createTile("Remote IR", "TV buttons", new Runnable() {
            @Override public void run() { launchAction(ButtonMapStore.ACT_IR_WIZARD); }
        });
        TileHolder tDev = createTile("Dev Options", "ADB", new Runnable() {
            @Override public void run() { launchAction(ButtonMapStore.ACT_DEV); }
        });

        firstTile = tSettings.root;
        tileNetSub = tNetwork.sub;
        tileDiskSub = tStorage.sub;
        tileDevSub = tDev.sub;

        addTileToRow(row1, tSettings.root, true);
        addTileToRow(row1, tNetwork.root, true);
        addTileToRow(row1, tApps.root, false);

        addTileToRow(row2, tStorage.root, true);
        addTileToRow(row2, tRemote.root, true);
        addTileToRow(row2, tDev.root, false);

        grid.addView(row1);
        grid.addView(row2, r2lp);
        return grid;
    }

    private static final class TileHolder {
        final LinearLayout root;
        final TextView sub;
        TileHolder(LinearLayout root, TextView sub) { this.root = root; this.sub = sub; }
    }

    private TileHolder createTile(String title, String subText, final Runnable onClick) {
        final LinearLayout tile = new LinearLayout(this);
        tile.setOrientation(LinearLayout.VERTICAL);
        tile.setGravity(Gravity.CENTER_VERTICAL);
        tile.setPadding(dp(10), dp(8), dp(10), dp(8));
        tile.setFocusable(true);
        tile.setFocusableInTouchMode(false);
        tile.setClickable(true);

        final Drawable normal = UiFactory.roundedRect(this, Color.parseColor("#131E33"), UiFactory.COLOR_BORDER, 1f, 10f);
        final Drawable focused = UiFactory.roundedRect(this, Color.parseColor("#134E6B"), UiFactory.COLOR_FOCUS, 2f, 10f);
        tile.setBackground(normal);

        final TextView tvTitle = new TextView(this);
        tvTitle.setText(title);
        tvTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
        tvTitle.setTextColor(UiFactory.COLOR_TEXT_PRIMARY);
        tvTitle.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        tvTitle.setSingleLine(true);
        tile.addView(tvTitle);

        final TextView tvSub = new TextView(this);
        tvSub.setText(subText);
        tvSub.setTextSize(TypedValue.COMPLEX_UNIT_SP, 9.5f);
        tvSub.setTextColor(UiFactory.COLOR_TEXT_SECONDARY);
        tvSub.setSingleLine(true);
        tvSub.setEllipsize(TextUtils.TruncateAt.END);
        tile.addView(tvSub);

        tile.setOnFocusChangeListener(new View.OnFocusChangeListener() {
            @Override
            public void onFocusChange(View v, boolean hasFocus) {
                tile.setBackground(hasFocus ? focused : normal);
                tvSub.setTextColor(hasFocus ? Color.parseColor("#E0F2FE") : UiFactory.COLOR_TEXT_SECONDARY);
                UiFactory.animateFocus(v, hasFocus, 1.025f, dp(6));
            }
        });
        tile.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { if (onClick != null) onClick.run(); }
        });
        return new TileHolder(tile, tvSub);
    }

    private void addTileToRow(LinearLayout row, View tile, boolean withRightMargin) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(48), 1f);
        if (withRightMargin) lp.rightMargin = dp(9);
        row.addView(tile, lp);
    }

    private TextView createMiniPill(String label, final Runnable onClick) {
        final TextView tv = new TextView(this);
        tv.setText(label);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f);
        tv.setTextColor(Color.parseColor("#CBD5E1"));
        tv.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        tv.setGravity(Gravity.CENTER);
        tv.setSingleLine(true);
        tv.setPadding(dp(10), dp(6), dp(10), dp(6));
        tv.setFocusable(true);
        tv.setFocusableInTouchMode(false);
        tv.setClickable(true);

        final Drawable normal = UiFactory.roundedRect(this, Color.parseColor("#111B2E"), UiFactory.COLOR_BORDER, 1f, 14f);
        final Drawable focused = UiFactory.roundedRect(this, Color.parseColor("#0E7490"), UiFactory.COLOR_FOCUS, 2f, 14f);
        tv.setBackground(normal);

        tv.setOnFocusChangeListener(new View.OnFocusChangeListener() {
            @Override
            public void onFocusChange(View v, boolean hasFocus) {
                tv.setBackground(hasFocus ? focused : normal);
                tv.setTextColor(hasFocus ? Color.WHITE : Color.parseColor("#CBD5E1"));
            }
        });
        tv.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { if (onClick != null) onClick.run(); }
        });
        return tv;
    }

    private void updateHeaderAndTelemetry() {
        Date now = new Date();
        tvClock.setText(clockFmt.format(now));
        tvAmPm.setText(amPmFmt.format(now));
        tvDate.setText(dateFmt.format(now) + "  •  DeckTV Panel");

        TelemetryCollector.Snapshot s = TelemetryCollector.collect(this);
        tvIpBadge.setText((s.netOnline ? "● " : "○ ") + s.ipAddress);
        tvIpBadge.setTextColor(s.netOnline ? UiFactory.COLOR_EMERALD : UiFactory.COLOR_CORAL);

        String volStr = "";
        try {
            AudioManager am = (AudioManager) getSystemService(Context.AUDIO_SERVICE);
            if (am != null) {
                int cur = am.getStreamVolume(AudioManager.STREAM_MUSIC);
                int max = Math.max(1, am.getStreamMaxVolume(AudioManager.STREAM_MUSIC));
                int pct = (int) Math.round((cur * 100.0) / max);
                volStr = "  •  Vol " + (cur == 0 ? "Muted" : (pct + "%"));
            }
        } catch (Throwable ignored) {
        }

        tvTelemetryLine.setText("RAM " + s.ramUsedPct + "%  •  "
                + TelemetryCollector.fmtGbShort(s.diskFreeBytes) + "G free  •  Up "
                + s.uptimeStr + volStr);

        if (tileNetSub != null) tileNetSub.setText(s.netType);
        if (tileDiskSub != null) tileDiskSub.setText(TelemetryCollector.fmtGb(s.diskFreeBytes) + " free");
        if (tileDevSub != null) tileDevSub.setText(s.adbEnabled ? "ADB Active" : "ADB Off");
    }

    private void renderNotifications() {
        if (notifListBox == null) return;
        notifListBox.removeAllViews();

        if (!DeckNotificationService.isConnected()) {
            tvNotifHeader.setText("NOTIFICATIONS");
            btnClearAll.setVisibility(View.GONE);

            TextView warn = UiFactory.createModalButton(this,
                    "Notification Access not enabled — Select to open Settings", false, new Runnable() {
                @Override
                public void run() {
                    try {
                        Intent i = new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS);
                        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                        startActivity(i);
                    } catch (Throwable t) {
                        launchAction(ButtonMapStore.ACT_SETTINGS);
                    }
                    finish();
                }
            });
            warn.setTextColor(UiFactory.COLOR_AMBER);
            notifListBox.addView(warn);
            return;
        }

        List<DeckNotificationService.NotificationItem> items = DeckNotificationService.getItems(this);
        tvNotifHeader.setText("NOTIFICATIONS  (" + items.size() + ")");

        boolean hasClearable = false;
        for (DeckNotificationService.NotificationItem item : items) {
            if (item.clearable) {
                hasClearable = true;
                break;
            }
        }
        btnClearAll.setVisibility(hasClearable ? View.VISIBLE : View.GONE);

        if (items.isEmpty()) {
            LinearLayout emptyCard = new LinearLayout(this);
            emptyCard.setOrientation(LinearLayout.VERTICAL);
            emptyCard.setGravity(Gravity.CENTER);
            emptyCard.setPadding(dp(14), dp(22), dp(14), dp(22));
            emptyCard.setBackground(UiFactory.roundedRect(this, Color.parseColor("#0F182A"), UiFactory.COLOR_BORDER, 1f, 10f));

            TextView t1 = new TextView(this);
            t1.setText("No active notifications");
            t1.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
            t1.setTextColor(UiFactory.COLOR_TEXT_SECONDARY);
            t1.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
            emptyCard.addView(t1);

            TextView t2 = new TextView(this);
            t2.setText("● Notification listener active — app & system alerts appear here");
            t2.setTextSize(TypedValue.COMPLEX_UNIT_SP, 9.5f);
            t2.setTextColor(UiFactory.COLOR_EMERALD);
            LinearLayout.LayoutParams t2lp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            t2lp.topMargin = dp(4);
            emptyCard.addView(t2, t2lp);

            notifListBox.addView(emptyCard, new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
            return;
        }

        for (int i = 0; i < items.size(); i++) {
            final DeckNotificationService.NotificationItem item = items.get(i);
            View card = createNotificationCard(item);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            if (i > 0) lp.topMargin = dp(7);
            notifListBox.addView(card, lp);
        }
    }

    private View createNotificationCard(final DeckNotificationService.NotificationItem item) {
        final LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(12), dp(10), dp(12), dp(10));
        card.setFocusable(true);
        card.setFocusableInTouchMode(false);
        card.setClickable(true);
        card.setLongClickable(true);
        card.setTag(item);

        final Drawable normal = UiFactory.roundedRect(this, Color.parseColor("#131D31"), UiFactory.COLOR_BORDER, 1f, 11f);
        final Drawable focused = UiFactory.roundedRect(this, Color.parseColor("#173350"), UiFactory.COLOR_FOCUS, 2f, 11f);
        card.setBackground(normal);

        // Top row: icon + app name + time/ongoing
        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);

        if (item.appIcon != null) {
            ImageView iv = new ImageView(this);
            iv.setImageDrawable(item.appIcon);
            LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(dp(18), dp(18));
            ilp.rightMargin = dp(7);
            top.addView(iv, ilp);
        }

        TextView tvApp = new TextView(this);
        tvApp.setText(item.appName);
        tvApp.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f);
        tvApp.setTextColor(UiFactory.COLOR_FOCUS_SOFT);
        tvApp.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        tvApp.setSingleLine(true);
        top.addView(tvApp, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        String meta = item.ongoing ? "ONGOING" : formatRelativeTime(item.postTime);
        TextView tvTime = new TextView(this);
        tvTime.setText(meta);
        tvTime.setTextSize(TypedValue.COMPLEX_UNIT_SP, 9f);
        tvTime.setTextColor(item.ongoing ? UiFactory.COLOR_AMBER : UiFactory.COLOR_TEXT_MUTED);
        top.addView(tvTime);
        card.addView(top);

        // Title
        TextView tvTitle = new TextView(this);
        tvTitle.setText(item.title);
        tvTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
        tvTitle.setTextColor(UiFactory.COLOR_TEXT_PRIMARY);
        tvTitle.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        tvTitle.setMaxLines(2);
        tvTitle.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        tlp.topMargin = dp(4);
        card.addView(tvTitle, tlp);

        // Body
        if (!TextUtils.isEmpty(item.text)) {
            TextView tvBody = new TextView(this);
            tvBody.setText(item.text);
            tvBody.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f);
            tvBody.setTextColor(UiFactory.COLOR_TEXT_SECONDARY);
            tvBody.setMaxLines(2);
            tvBody.setEllipsize(TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            blp.topMargin = dp(2);
            card.addView(tvBody, blp);
        }

        // Action tags preview if present
        if (item.actions != null && item.actions.length > 0) {
            StringBuilder sb = new StringBuilder();
            for (Notification.Action act : item.actions) {
                if (act != null && !TextUtils.isEmpty(act.title)) {
                    if (sb.length() > 0) sb.append("   •   ");
                    sb.append(act.title);
                }
            }
            if (sb.length() > 0) {
                TextView tvActs = new TextView(this);
                tvActs.setText("Actions: " + sb.toString());
                tvActs.setTextSize(TypedValue.COMPLEX_UNIT_SP, 9.5f);
                tvActs.setTextColor(UiFactory.COLOR_FOCUS);
                tvActs.setSingleLine(true);
                tvActs.setEllipsize(TextUtils.TruncateAt.END);
                LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
                alp.topMargin = dp(5);
                card.addView(tvActs, alp);
            }
        }

        card.setOnFocusChangeListener(new View.OnFocusChangeListener() {
            @Override
            public void onFocusChange(View v, boolean hasFocus) {
                card.setBackground(hasFocus ? focused : normal);
                UiFactory.animateFocus(v, hasFocus, 1.02f, dp(6));
            }
        });
        card.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                openNotification(item);
            }
        });
        card.setOnLongClickListener(new View.OnLongClickListener() {
            @Override
            public boolean onLongClick(View v) {
                showNotificationActionsModal(item, v);
                return true;
            }
        });
        return card;
    }

    private void openNotification(DeckNotificationService.NotificationItem item) {
        if (item.contentIntent != null) {
            try {
                item.contentIntent.send();
                finish();
                overridePendingTransition(0, 0);
                return;
            } catch (Throwable ignored) {
            }
        }
        if (item.actions != null && item.actions.length > 0) {
            showNotificationActionsModal(item, getCurrentFocus());
            return;
        }
        // Fallback: open app info or launch package
        ButtonMapStore store = new ButtonMapStore(this);
        if (store.executeAction(this, ButtonMapStore.PKG_PREFIX + item.packageName)) {
            finish();
            overridePendingTransition(0, 0);
        } else {
            showNotificationActionsModal(item, getCurrentFocus());
        }
    }

    private void showNotificationActionsModal(final DeckNotificationService.NotificationItem item, View anchor) {
        returnFocusView = anchor;
        drawerPanel.setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS);
        actionModal.removeAllViews();
        actionModal.setVisibility(View.VISIBLE);

        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(20), dp(18), dp(20), dp(18));
        box.setBackground(UiFactory.roundedRect(this, Color.parseColor("#0F172A"), UiFactory.COLOR_FOCUS, 1.5f, 14f));

        TextView tvTitle = new TextView(this);
        tvTitle.setText(item.title);
        tvTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f);
        tvTitle.setTextColor(UiFactory.COLOR_TEXT_PRIMARY);
        tvTitle.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        tvTitle.setMaxLines(2);
        box.addView(tvTitle);

        TextView tvApp = new TextView(this);
        tvApp.setText(item.appName + "  •  " + item.packageName);
        tvApp.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f);
        tvApp.setTextColor(UiFactory.COLOR_TEXT_SECONDARY);
        LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        alp.topMargin = dp(2);
        box.addView(tvApp, alp);

        View div = new View(this);
        div.setBackgroundColor(UiFactory.COLOR_BORDER);
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(1));
        dlp.topMargin = dp(10);
        dlp.bottomMargin = dp(10);
        box.addView(div, dlp);

        List<TextView> btns = new ArrayList<>();
        if (item.contentIntent != null) {
            btns.add(UiFactory.createModalButton(this, "Open Notification", true, new Runnable() {
                @Override
                public void run() {
                    closeActionModal();
                    try {
                        item.contentIntent.send();
                        finish();
                        overridePendingTransition(0, 0);
                    } catch (Throwable t) {
                        Toast.makeText(QuickPanelActivity.this, "Cannot open notification", Toast.LENGTH_SHORT).show();
                    }
                }
            }));
        }

        if (item.actions != null) {
            for (final Notification.Action act : item.actions) {
                if (act == null || TextUtils.isEmpty(act.title) || act.actionIntent == null) continue;
                btns.add(UiFactory.createModalButton(this, "Action: " + act.title, btns.isEmpty(), new Runnable() {
                    @Override
                    public void run() {
                        closeActionModal();
                        try {
                            act.actionIntent.send();
                            finish();
                            overridePendingTransition(0, 0);
                        } catch (Throwable t) {
                            Toast.makeText(QuickPanelActivity.this, "Action unavailable", Toast.LENGTH_SHORT).show();
                        }
                    }
                }));
            }
        }

        if (item.clearable) {
            TextView dismissBtn = UiFactory.createModalButton(this, "Dismiss Notification", false, new Runnable() {
                @Override
                public void run() {
                    closeActionModal();
                    DeckNotificationService.dismiss(item.key);
                    renderNotifications();
                }
            });
            dismissBtn.setTextColor(UiFactory.COLOR_CORAL);
            btns.add(dismissBtn);
        }

        btns.add(UiFactory.createModalButton(this, "App Info (" + item.appName + ")", false, new Runnable() {
            @Override
            public void run() {
                closeActionModal();
                try {
                    Intent i = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS);
                    i.setData(Uri.parse("package:" + item.packageName));
                    i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    startActivity(i);
                    finish();
                    overridePendingTransition(0, 0);
                } catch (Throwable ignored) {
                }
            }
        }));

        btns.add(UiFactory.createModalButton(this, "Close", false, new Runnable() {
            @Override public void run() { closeActionModal(); }
        }));

        for (int i = 0; i < btns.size(); i++) {
            LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            if (i > 0) blp.topMargin = dp(7);
            box.addView(btns.get(i), blp);
        }

        FrameLayout.LayoutParams flp = new FrameLayout.LayoutParams(dp(380), FrameLayout.LayoutParams.WRAP_CONTENT);
        flp.gravity = Gravity.CENTER;
        actionModal.addView(box, flp);

        if (!btns.isEmpty()) btns.get(0).requestFocus();
    }

    private void closeActionModal() {
        actionModal.removeAllViews();
        actionModal.setVisibility(View.GONE);
        drawerPanel.setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS);
        if (returnFocusView != null && returnFocusView.isAttachedToWindow()) {
            returnFocusView.requestFocus();
        } else if (firstTile != null) {
            firstTile.requestFocus();
        }
        returnFocusView = null;
    }

    private void launchAction(String actionId) {
        ButtonMapStore store = new ButtonMapStore(this);
        store.executeAction(this, actionId);
        finish();
        overridePendingTransition(0, 0);
    }

    private String formatRelativeTime(long postTime) {
        if (postTime <= 0) return "";
        long diff = Math.max(0, System.currentTimeMillis() - postTime);
        if (diff < 60_000L) return "just now";
        return DateUtils.getRelativeTimeSpanString(postTime, System.currentTimeMillis(),
                DateUtils.MINUTE_IN_MILLIS, DateUtils.FORMAT_ABBREV_RELATIVE).toString();
    }

    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        if (keyCode == KeyEvent.KEYCODE_BACK) {
            if (actionModal.getVisibility() == View.VISIBLE) {
                closeActionModal();
            } else {
                animateClose();
            }
            return true;
        }
        if (keyCode == KeyEvent.KEYCODE_MENU || keyCode == KeyEvent.KEYCODE_INFO) {
            if (actionModal.getVisibility() == View.VISIBLE) {
                closeActionModal();
                return true;
            }
            View focused = getCurrentFocus();
            if (focused != null && focused.getTag() instanceof DeckNotificationService.NotificationItem) {
                showNotificationActionsModal((DeckNotificationService.NotificationItem) focused.getTag(), focused);
                return true;
            }
        }
        if (keyCode == KeyEvent.KEYCODE_NOTIFICATION || keyCode == KeyEvent.KEYCODE_SETTINGS) {
            animateClose();
            return true;
        }
        return super.onKeyDown(keyCode, event);
    }

    private int dp(float v) {
        return UiFactory.dp(this, v);
    }
}
