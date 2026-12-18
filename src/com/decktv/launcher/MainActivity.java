package com.decktv.launcher;

import android.app.Activity;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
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

public class MainActivity extends Activity {

    public static final String EXTRA_OPEN_MODAL = "decktv_open_modal";
    public static final String MODAL_SYSINFO = "sysinfo";
    public static final String MODAL_KEYMAP = "keymap";
    public static final String MODAL_WEBPORTAL = "webportal";

    private static final int FILTER_ALL = 0;
    private static final int FILTER_USER = 1;
    private static final int FILTER_SYSTEM = 2;

    private AppRepository repo;
    private ButtonMapStore buttonMapStore;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final SimpleDateFormat clockFmt = new SimpleDateFormat("h:mm", Locale.US);
    private final SimpleDateFormat amPmFmt = new SimpleDateFormat("a", Locale.US);
    private final SimpleDateFormat dateFmt = new SimpleDateFormat("EEE, MMM d", Locale.US);

    private List<AppRepository.AppEntry> allApps = new ArrayList<>();
    private TelemetryCollector.Snapshot lastTelemetry;
    private int currentFilter = FILTER_ALL;

    private FrameLayout rootFrame;
    private ImageView wallpaperView;
    private View wallpaperScrim;
    private LinearLayout mainPage;
    private ScrollView mainScroll;
    private HorizontalScrollView pinnedScroll;
    private LinearLayout pinnedRow;
    private LinearLayout allAppsGrid;
    private LinearLayout pinnedSection;
    private TextView tvClock;
    private TextView tvAmPm;
    private TextView tvDateModel;
    private TextView tvAllAppsHeader;
    private TextView tvPinnedHeader;
    private TextView filterPill;
    private TextView quickPanelPill;
    private TextView webPortalPill;
    private TextView footerStatus;
    private boolean webPortalModalOpen = false;

    private UiFactory.TelemetryPill pillNet;
    private UiFactory.TelemetryPill pillRam;
    private UiFactory.TelemetryPill pillDisk;
    private UiFactory.TelemetryPill pillSys;

    private FrameLayout modalOverlay;
    private View returnFocusView;
    private View firstFavoriteView;
    private View firstGridView;
    private boolean recordingKeyMode = false;

    private boolean receiverRegistered = false;

    private final Runnable clockTicker = new Runnable() {
        @Override
        public void run() {
            updateClock();
            handler.postDelayed(this, 1000L);
        }
    };

    private final Runnable telemetryTicker = new Runnable() {
        @Override
        public void run() {
            refreshTelemetry();
            handler.postDelayed(this, 4000L);
        }
    };

    private final Runnable notifBadgeUpdater = new Runnable() {
        @Override
        public void run() {
            updateQuickPanelBadge();
        }
    };

    private final BroadcastReceiver pkgReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            reloadApps(false);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        repo = new AppRepository(this);
        buttonMapStore = new ButtonMapStore(this);
        UiFactory.COLOR_FOCUS = DeckThemeStore.getAccentColor(this);
        buildUi();
        applyThemeFromStore(false);
        updateClock();
        refreshTelemetry();
        reloadApps(true);
        registerPackageMonitor();
        WebPortalServer.get(this).setListener(new WebPortalServer.PortalListener() {
            @Override
            public void onThemeUpdated() {
                applyThemeFromStore(true);
                flashFooter("Theme / wallpaper updated via Web Portal");
            }

            @Override
            public void onPortalStateChanged() {
                updateWebPortalPill();
                if (webPortalModalOpen) {
                    showWebPortalModal();
                }
            }
        });
        handleModalIntent(getIntent());
    }

    @Override
    protected void onResume() {
        super.onResume();
        updateClock();
        refreshTelemetry();
        updateQuickPanelBadge();
        updateWebPortalPill();
        DeckNotificationService.addChangeListener(notifBadgeUpdater);
        handler.removeCallbacks(clockTicker);
        handler.removeCallbacks(telemetryTicker);
        handler.postDelayed(clockTicker, 1000L);
        handler.postDelayed(telemetryTicker, 4000L);
    }

    @Override
    protected void onPause() {
        super.onPause();
        DeckNotificationService.removeChangeListener(notifBadgeUpdater);
        handler.removeCallbacks(clockTicker);
        handler.removeCallbacks(telemetryTicker);
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (receiverRegistered) {
            try {
                unregisterReceiver(pkgReceiver);
            } catch (Throwable ignored) {
            }
            receiverRegistered = false;
        }
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        if (isModalOpen()) {
            closeModal();
        }
        jumpToTopAndFocus();
        refreshTelemetry();
        handleModalIntent(intent);
    }

    private void handleModalIntent(Intent intent) {
        if (intent == null) return;
        String which = intent.getStringExtra(EXTRA_OPEN_MODAL);
        if (which == null) return;
        intent.removeExtra(EXTRA_OPEN_MODAL);
        if (MODAL_SYSINFO.equals(which)) {
            handler.post(new Runnable() {
                @Override public void run() { showSystemInfoModal(); }
            });
        } else if (MODAL_KEYMAP.equals(which)) {
            handler.post(new Runnable() {
                @Override public void run() { showRemoteKeysModal(); }
            });
        } else if (MODAL_WEBPORTAL.equals(which)) {
            handler.post(new Runnable() {
                @Override public void run() { showWebPortalModal(); }
            });
        }
    }

    private void registerPackageMonitor() {
        if (receiverRegistered) return;
        IntentFilter f = new IntentFilter();
        f.addAction(Intent.ACTION_PACKAGE_ADDED);
        f.addAction(Intent.ACTION_PACKAGE_REMOVED);
        f.addAction(Intent.ACTION_PACKAGE_CHANGED);
        f.addAction(Intent.ACTION_PACKAGE_REPLACED);
        f.addDataScheme("package");
        registerReceiver(pkgReceiver, f);
        receiverRegistered = true;
    }

    private void buildUi() {
        rootFrame = new FrameLayout(this);
        rootFrame.setBackground(UiFactory.createAmbientBackground());
        rootFrame.setClipChildren(false);
        rootFrame.setClipToPadding(false);

        wallpaperView = new ImageView(this);
        wallpaperView.setScaleType(ImageView.ScaleType.CENTER_CROP);
        wallpaperView.setVisibility(View.GONE);
        rootFrame.addView(wallpaperView, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

        wallpaperScrim = new View(this);
        wallpaperScrim.setVisibility(View.GONE);
        rootFrame.addView(wallpaperScrim, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

        mainPage = new LinearLayout(this);
        mainPage.setOrientation(LinearLayout.VERTICAL);
        mainPage.setClipChildren(false);
        mainPage.setClipToPadding(false);
        LinearLayout page = mainPage;

        // Main scrollable workspace
        mainScroll = new ScrollView(this);
        mainScroll.setVerticalScrollBarEnabled(false);
        mainScroll.setClipChildren(false);
        mainScroll.setClipToPadding(false);
        mainScroll.setFillViewport(true);

        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setClipChildren(false);
        content.setClipToPadding(false);
        content.setPadding(dp(32), dp(16), dp(32), dp(28));

        // 1. HEADER: Clock + Live Telemetry Pills
        content.addView(buildHeaderRow());

        // 2. QUICK TOOLS STRIP
        LinearLayout toolsWrap = buildQuickToolsBar();
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        tlp.topMargin = dp(12);
        content.addView(toolsWrap, tlp);

        // 3. PINNED FAVORITES SECTION
        pinnedSection = new LinearLayout(this);
        pinnedSection.setOrientation(LinearLayout.VERTICAL);
        pinnedSection.setClipChildren(false);
        pinnedSection.setClipToPadding(false);
        LinearLayout.LayoutParams pslp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        pslp.topMargin = dp(14);

        LinearLayout pinHeaderRow = new LinearLayout(this);
        pinHeaderRow.setOrientation(LinearLayout.HORIZONTAL);
        pinHeaderRow.setGravity(Gravity.CENTER_VERTICAL);
        tvPinnedHeader = UiFactory.createSectionLabel(this, "PINNED FAVORITES");
        pinHeaderRow.addView(tvPinnedHeader, new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        TextView pinHint = new TextView(this);
        pinHint.setText("Hold OK or press Menu for options");
        pinHint.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f);
        pinHint.setTextColor(UiFactory.COLOR_TEXT_MUTED);
        pinHeaderRow.addView(pinHint);
        pinnedSection.addView(pinHeaderRow);

        pinnedScroll = new HorizontalScrollView(this);
        pinnedScroll.setHorizontalScrollBarEnabled(false);
        pinnedScroll.setClipChildren(false);
        pinnedScroll.setClipToPadding(false);
        pinnedScroll.setPadding(0, dp(8), 0, dp(8));

        pinnedRow = new LinearLayout(this);
        pinnedRow.setOrientation(LinearLayout.HORIZONTAL);
        pinnedRow.setClipChildren(false);
        pinnedRow.setClipToPadding(false);
        pinnedScroll.addView(pinnedRow);
        pinnedSection.addView(pinnedScroll);
        content.addView(pinnedSection, pslp);

        // 4. ALL APPS GRID SECTION
        LinearLayout allHeaderRow = new LinearLayout(this);
        allHeaderRow.setOrientation(LinearLayout.HORIZONTAL);
        allHeaderRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams ahlp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        ahlp.topMargin = dp(8);
        tvAllAppsHeader = UiFactory.createSectionLabel(this, "ALL APPS");
        allHeaderRow.addView(tvAllAppsHeader, new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        content.addView(allHeaderRow, ahlp);

        allAppsGrid = new LinearLayout(this);
        allAppsGrid.setOrientation(LinearLayout.VERTICAL);
        allAppsGrid.setClipChildren(false);
        allAppsGrid.setClipToPadding(false);
        allAppsGrid.setPadding(0, dp(8), 0, dp(8));
        content.addView(allAppsGrid);

        mainScroll.addView(content);
        page.addView(mainScroll, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));

        // 5. BOTTOM HINT BAR
        page.addView(buildFooterBar());

        rootFrame.addView(page, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

        // Modal overlay container (hidden by default)
        modalOverlay = new FrameLayout(this);
        modalOverlay.setBackgroundColor(Color.argb(205, 5, 9, 18));
        modalOverlay.setVisibility(View.GONE);
        modalOverlay.setClickable(true);
        rootFrame.addView(modalOverlay, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

        setContentView(rootFrame);
    }

    private LinearLayout buildHeaderRow() {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);

        // Left: Clock + Date/Device
        LinearLayout clockBox = new LinearLayout(this);
        clockBox.setOrientation(LinearLayout.VERTICAL);

        LinearLayout timeLine = new LinearLayout(this);
        timeLine.setOrientation(LinearLayout.HORIZONTAL);
        timeLine.setGravity(Gravity.BOTTOM);

        tvClock = new TextView(this);
        tvClock.setText("12:00");
        tvClock.setTextSize(TypedValue.COMPLEX_UNIT_SP, 32f);
        tvClock.setTextColor(UiFactory.COLOR_TEXT_PRIMARY);
        tvClock.setTypeface(Typeface.create("sans-serif-light", Typeface.BOLD));
        tvClock.setIncludeFontPadding(false);
        timeLine.addView(tvClock);

        tvAmPm = new TextView(this);
        tvAmPm.setText("PM");
        tvAmPm.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f);
        tvAmPm.setTextColor(UiFactory.COLOR_FOCUS);
        tvAmPm.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        LinearLayout.LayoutParams amlp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        amlp.leftMargin = dp(5);
        amlp.bottomMargin = dp(4);
        timeLine.addView(tvAmPm, amlp);
        clockBox.addView(timeLine);

        tvDateModel = new TextView(this);
        tvDateModel.setText("Loading...");
        tvDateModel.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f);
        tvDateModel.setTextColor(UiFactory.COLOR_TEXT_SECONDARY);
        tvDateModel.setSingleLine(true);
        LinearLayout.LayoutParams dmlp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        dmlp.topMargin = dp(2);
        clockBox.addView(tvDateModel, dmlp);

        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(dp(228), LinearLayout.LayoutParams.WRAP_CONTENT);
        clp.rightMargin = dp(12);
        row.addView(clockBox, clp);

        // Right: 4 live telemetry pills
        LinearLayout telemetryRow = new LinearLayout(this);
        telemetryRow.setOrientation(LinearLayout.HORIZONTAL);
        telemetryRow.setGravity(Gravity.CENTER_VERTICAL);

        pillNet = UiFactory.createTelemetryPill(this, "NETWORK", false, true);
        pillRam = UiFactory.createTelemetryPill(this, "MEMORY", true, false);
        pillDisk = UiFactory.createTelemetryPill(this, "STORAGE", true, false);
        pillSys = UiFactory.createTelemetryPill(this, "SYSTEM", false, true);

        int pillH = dp(70);
        addWeightedPill(telemetryRow, pillNet.root, 1.28f, pillH, dp(8));
        addWeightedPill(telemetryRow, pillRam.root, 1.0f, pillH, dp(8));
        addWeightedPill(telemetryRow, pillDisk.root, 1.0f, pillH, dp(8));
        addWeightedPill(telemetryRow, pillSys.root, 0.96f, pillH, 0);

        row.addView(telemetryRow, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        return row;
    }

    private void addWeightedPill(LinearLayout parent, View pill, float weight, int heightPx, int rightMarginPx) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, heightPx, weight);
        lp.rightMargin = rightMarginPx;
        parent.addView(pill, lp);
    }

    private LinearLayout buildQuickToolsBar() {
        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setClipChildren(false);
        bar.setClipToPadding(false);
        bar.setPadding(0, dp(3), 0, dp(3));

        quickPanelPill = UiFactory.createToolPill(this, "Quick Panel", new Runnable() {
            @Override public void run() {
                buttonMapStore.executeAction(MainActivity.this, ButtonMapStore.ACT_DECK_QUICKPANEL);
            }
        });
        LinearLayout.LayoutParams qplp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        qplp.rightMargin = dp(6);
        bar.addView(quickPanelPill, qplp);

        addTool(bar, "Settings", new Runnable() {
            @Override public void run() { openAction(Settings.ACTION_SETTINGS, "Settings"); }
        });
        addTool(bar, "Network", new Runnable() {
            @Override public void run() { openAction(Settings.ACTION_WIFI_SETTINGS, "Network Settings"); }
        });
        addTool(bar, "Apps", new Runnable() {
            @Override public void run() { openAction(Settings.ACTION_MANAGE_ALL_APPLICATIONS_SETTINGS, "Apps"); }
        });
        addTool(bar, "Storage", new Runnable() {
            @Override public void run() { openAction(Settings.ACTION_INTERNAL_STORAGE_SETTINGS, "Storage"); }
        });
        addTool(bar, "Dev", new Runnable() {
            @Override public void run() { openAction(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS, "Developer Options"); }
        });
        addTool(bar, "Keys", new Runnable() {
            @Override public void run() { showRemoteKeysModal(); }
        });
        webPortalPill = UiFactory.createToolPill(this, "Web Portal", new Runnable() {
            @Override public void run() { showWebPortalModal(); }
        });
        LinearLayout.LayoutParams wplp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        wplp.rightMargin = dp(6);
        bar.addView(webPortalPill, wplp);

        addTool(bar, "Sys Info", new Runnable() {
            @Override public void run() { showSystemInfoModal(); }
        });

        // Push filter pill to the right edge
        View spacer = new View(this);
        bar.addView(spacer, new LinearLayout.LayoutParams(0, 1, 1f));

        filterPill = UiFactory.createToolPill(this, "Show: All", new Runnable() {
            @Override public void run() {
                currentFilter = (currentFilter + 1) % 3;
                updateFilterLabel();
                renderAllAppsGrid();
            }
        });
        bar.addView(filterPill);

        return bar;
    }

    private void updateQuickPanelBadge() {
        if (quickPanelPill == null) return;
        int count = DeckNotificationService.getNotificationCount(this);
        if (count > 0) {
            quickPanelPill.setText("● Panel (" + count + ")");
        } else {
            quickPanelPill.setText("Quick Panel");
        }
    }

    private void addTool(LinearLayout parent, String label, Runnable action) {
        TextView pill = UiFactory.createToolPill(this, label, action);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.rightMargin = dp(6);
        parent.addView(pill, lp);
    }

    private void updateWebPortalPill() {
        if (webPortalPill == null) return;
        boolean on = WebPortalServer.get(this).isRunning();
        webPortalPill.setText(on ? "● Web :" + WebPortalServer.PORT : "Web Portal");
    }

    private void applyThemeFromStore(boolean rerenderCards) {
        int newAccent = DeckThemeStore.getAccentColor(this);
        boolean accentChanged = (newAccent != UiFactory.COLOR_FOCUS);
        UiFactory.COLOR_FOCUS = newAccent;
        if (tvAmPm != null) tvAmPm.setTextColor(newAccent);

        Bitmap wp = DeckThemeStore.loadWallpaperBitmap(this, 1280, 720);
        if (wp != null && wallpaperView != null && wallpaperScrim != null) {
            wallpaperView.setImageBitmap(wp);
            wallpaperView.setVisibility(View.VISIBLE);
            int pct = DeckThemeStore.getScrimPct(this);
            int alpha = Math.round((pct / 100f) * 255f);
            wallpaperScrim.setBackgroundColor(Color.argb(alpha, 7, 11, 20));
            wallpaperScrim.setVisibility(View.VISIBLE);
        } else if (wallpaperView != null && wallpaperScrim != null) {
            wallpaperView.setImageDrawable(null);
            wallpaperView.setVisibility(View.GONE);
            wallpaperScrim.setVisibility(View.GONE);
        }

        if (rerenderCards && accentChanged) {
            renderPinnedRow();
            renderAllAppsGrid();
        }
    }

    private LinearLayout buildFooterBar() {
        LinearLayout wrapper = new LinearLayout(this);
        wrapper.setOrientation(LinearLayout.VERTICAL);

        View topLine = new View(this);
        topLine.setBackgroundColor(UiFactory.COLOR_BORDER);
        wrapper.addView(topLine, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(1)));

        LinearLayout footer = new LinearLayout(this);
        footer.setOrientation(LinearLayout.HORIZONTAL);
        footer.setGravity(Gravity.CENTER_VERTICAL);
        footer.setBackgroundColor(Color.parseColor("#080D18"));
        footer.setPadding(dp(32), dp(6), dp(32), dp(7));

        TextView hints = new TextView(this);
        hints.setText("OK  Open     •     HOLD OK / MENU  Pin & App Info     •     BACK  Top");
        hints.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f);
        hints.setTextColor(UiFactory.COLOR_TEXT_MUTED);
        footer.addView(hints, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        footerStatus = new TextView(this);
        footerStatus.setText("DeckTV  •  Power-User Launcher");
        footerStatus.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f);
        footerStatus.setTextColor(UiFactory.COLOR_FOCUS_SOFT);
        footer.addView(footerStatus);

        wrapper.addView(footer);
        return wrapper;
    }

    private void flashFooter(String msg) {
        if (footerStatus == null) return;
        footerStatus.setText(msg);
        footerStatus.setTextColor(UiFactory.COLOR_EMERALD);
        handler.postDelayed(new Runnable() {
            @Override
            public void run() {
                if (footerStatus != null) {
                    footerStatus.setText("DeckTV  •  Power-User Launcher");
                    footerStatus.setTextColor(UiFactory.COLOR_FOCUS_SOFT);
                }
            }
        }, 2500L);
    }

    private void updateClock() {
        Date now = new Date();
        tvClock.setText(clockFmt.format(now));
        tvAmPm.setText(amPmFmt.format(now));
        String model = android.os.Build.MODEL != null ? android.os.Build.MODEL : "Google TV";
        tvDateModel.setText(dateFmt.format(now) + "  •  " + model);
    }

    private void refreshTelemetry() {
        TelemetryCollector.Snapshot s = TelemetryCollector.collect(this);
        lastTelemetry = s;

        pillNet.titleView.setText(s.netType);
        pillNet.valueView.setText(s.ipAddress);
        pillNet.subView.setText(s.netDetail);
        pillNet.setDotColor(this, s.netOnline ? UiFactory.COLOR_EMERALD : UiFactory.COLOR_CORAL);

        pillRam.valueView.setText(TelemetryCollector.fmtGbShort(s.ramUsedBytes)
                + " / " + TelemetryCollector.fmtGbShort(s.ramTotalBytes) + " GB");
        pillRam.subView.setText(s.ramUsedPct + "% used  •  " + (s.ramAvailBytes / (1024 * 1024)) + " MB free");
        pillRam.setProgress(this, s.ramUsedPct);

        pillDisk.valueView.setText(TelemetryCollector.fmtGb(s.diskFreeBytes) + " free");
        pillDisk.subView.setText(TelemetryCollector.fmtGbShort(s.diskUsedBytes)
                + " / " + TelemetryCollector.fmtGbShort(s.diskTotalBytes) + " GB (" + s.diskUsedPct + "%)");
        pillDisk.setProgress(this, s.diskUsedPct);

        pillSys.valueView.setText(s.adbEnabled ? "ADB ACTIVE" : "ADB OFF");
        pillSys.valueView.setTextColor(s.adbEnabled ? UiFactory.COLOR_EMERALD : UiFactory.COLOR_TEXT_PRIMARY);
        pillSys.subView.setText("Up " + s.uptimeStr + "  •  Android " + s.androidVersion);
        pillSys.setDotColor(this, s.adbEnabled ? UiFactory.COLOR_EMERALD : UiFactory.COLOR_TEXT_MUTED);
    }

    private void reloadApps(final boolean requestInitialFocus) {
        allApps = repo.loadAllApps();
        updateFilterLabel();
        renderPinnedRow();
        renderAllAppsGrid();
        if (requestInitialFocus) {
            handler.post(new Runnable() {
                @Override
                public void run() {
                    focusDefaultCard();
                }
            });
        }
    }

    private void updateFilterLabel() {
        if (filterPill == null) return;
        if (currentFilter == FILTER_ALL) {
            filterPill.setText("Show: All (" + allApps.size() + ")");
        } else if (currentFilter == FILTER_USER) {
            filterPill.setText("Show: User Apps");
        } else {
            filterPill.setText("Show: System");
        }
    }

    private void renderPinnedRow() {
        pinnedRow.removeAllViews();
        firstFavoriteView = null;
        List<AppRepository.AppEntry> pinned = repo.getPinnedEntries(allApps);

        if (pinned.isEmpty()) {
            pinnedSection.setVisibility(View.GONE);
            return;
        }
        pinnedSection.setVisibility(View.VISIBLE);
        tvPinnedHeader.setText("PINNED FAVORITES  (" + pinned.size() + ")");

        for (int i = 0; i < pinned.size(); i++) {
            final AppRepository.AppEntry app = pinned.get(i);
            View card = UiFactory.createAppCard(
                    this, app, true, true, 168, 96,
                    new View.OnClickListener() {
                        @Override public void onClick(View v) { launchApp(app); }
                    },
                    new View.OnLongClickListener() {
                        @Override public boolean onLongClick(View v) {
                            showAppOptionsModal(app, v);
                            return true;
                        }
                    },
                    new View.OnFocusChangeListener() {
                        @Override public void onFocusChange(View v, boolean hasFocus) {
                            if (hasFocus) ensureCardVisibleInHorizontal(v);
                        }
                    });
            LinearLayout.LayoutParams lp = (LinearLayout.LayoutParams) card.getLayoutParams();
            if (i < pinned.size() - 1) {
                lp.rightMargin = dp(14);
            }
            pinnedRow.addView(card, lp);
            if (firstFavoriteView == null) {
                firstFavoriteView = card;
            }
        }
    }

    private void renderAllAppsGrid() {
        allAppsGrid.removeAllViews();
        firstGridView = null;

        List<AppRepository.AppEntry> filtered = new ArrayList<>();
        for (AppRepository.AppEntry e : allApps) {
            if (currentFilter == FILTER_USER && e.isSystemApp) continue;
            if (currentFilter == FILTER_SYSTEM && !e.isSystemApp) continue;
            filtered.add(e);
        }

        String suffix = currentFilter == FILTER_ALL ? "" : (currentFilter == FILTER_USER ? "  •  USER" : "  •  SYSTEM");
        tvAllAppsHeader.setText("ALL APPS  (" + filtered.size() + ")" + suffix);

        final int cols = 5;
        LinearLayout currentRow = null;
        for (int i = 0; i < filtered.size(); i++) {
            int col = i % cols;
            if (col == 0) {
                currentRow = new LinearLayout(this);
                currentRow.setOrientation(LinearLayout.HORIZONTAL);
                currentRow.setClipChildren(false);
                currentRow.setClipToPadding(false);
                LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
                if (i > 0) {
                    rlp.topMargin = dp(14);
                }
                allAppsGrid.addView(currentRow, rlp);
            }

            final AppRepository.AppEntry app = filtered.get(i);
            boolean isPinned = repo.isPinned(app.packageName);
            View card = UiFactory.createAppCard(
                    this, app, false, isPinned, 168, 108,
                    new View.OnClickListener() {
                        @Override public void onClick(View v) { launchApp(app); }
                    },
                    new View.OnLongClickListener() {
                        @Override public boolean onLongClick(View v) {
                            showAppOptionsModal(app, v);
                            return true;
                        }
                    },
                    new View.OnFocusChangeListener() {
                        @Override public void onFocusChange(View v, boolean hasFocus) {
                            if (hasFocus) ensureVisibleInVertical(v);
                        }
                    });
            LinearLayout.LayoutParams clp = (LinearLayout.LayoutParams) card.getLayoutParams();
            if (col < cols - 1) {
                clp.rightMargin = dp(14);
            }
            currentRow.addView(card, clp);
            if (firstGridView == null) {
                firstGridView = card;
            }
        }
    }

    private void ensureCardVisibleInHorizontal(View v) {
        if (pinnedScroll == null) return;
        int left = v.getLeft() - dp(24);
        int right = v.getRight() + dp(24);
        int scrollX = pinnedScroll.getScrollX();
        int width = pinnedScroll.getWidth();
        if (left < scrollX) {
            pinnedScroll.smoothScrollTo(Math.max(0, left), 0);
        } else if (right > scrollX + width) {
            pinnedScroll.smoothScrollTo(right - width, 0);
        }
    }

    private void ensureVisibleInVertical(View v) {
        if (mainScroll == null) return;
        Rect r = new Rect(0, -dp(24), v.getWidth(), v.getHeight() + dp(32));
        v.requestRectangleOnScreen(r, false);
    }

    private void focusDefaultCard() {
        if (firstFavoriteView != null) {
            firstFavoriteView.requestFocus();
        } else if (firstGridView != null) {
            firstGridView.requestFocus();
        }
    }

    private void jumpToTopAndFocus() {
        if (mainScroll != null) {
            mainScroll.smoothScrollTo(0, 0);
        }
        if (pinnedScroll != null) {
            pinnedScroll.smoothScrollTo(0, 0);
        }
        focusDefaultCard();
    }

    private void launchApp(AppRepository.AppEntry app) {
        if (!repo.launchApp(this, app)) {
            Toast.makeText(this, "Cannot open " + app.label, Toast.LENGTH_SHORT).show();
        }
    }

    private void openAction(String action, String label) {
        try {
            Intent i = new Intent(action);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(i);
        } catch (Throwable t) {
            Toast.makeText(this, label + " not available", Toast.LENGTH_SHORT).show();
        }
    }

    private void openAppInfo(String pkg) {
        try {
            Intent i = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS);
            i.setData(Uri.parse("package:" + pkg));
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(i);
        } catch (Throwable t) {
            Toast.makeText(this, "App Info unavailable", Toast.LENGTH_SHORT).show();
        }
    }

    private void openStockGoogleTv() {
        try {
            Intent i = new Intent(Intent.ACTION_MAIN);
            i.setComponent(new ComponentName(
                    "com.google.android.apps.tv.launcherx",
                    "com.google.android.apps.tv.launcherx.home.HomeActivity"));
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(i);
        } catch (Throwable t) {
            Toast.makeText(this, "Stock Google TV launcher is disabled or unavailable", Toast.LENGTH_SHORT).show();
        }
    }

    private boolean isModalOpen() {
        return modalOverlay != null && modalOverlay.getVisibility() == View.VISIBLE;
    }

    private void closeModal() {
        recordingKeyMode = false;
        webPortalModalOpen = false;
        DeckKeyService.setCaptureListener(null);
        if (modalOverlay == null) return;
        modalOverlay.removeAllViews();
        modalOverlay.setVisibility(View.GONE);
        if (mainPage != null) {
            mainPage.setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS);
        }
        if (returnFocusView != null && returnFocusView.isAttachedToWindow()) {
            returnFocusView.requestFocus();
        } else {
            focusDefaultCard();
        }
        returnFocusView = null;
    }

    private void showAppOptionsModal(final AppRepository.AppEntry app, View anchorView) {
        returnFocusView = anchorView;
        if (mainPage != null) {
            mainPage.setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS);
        }
        modalOverlay.removeAllViews();
        modalOverlay.setVisibility(View.VISIBLE);

        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(22), dp(20), dp(22), dp(20));
        card.setBackground(UiFactory.roundedRect(this, Color.parseColor("#0F172A"), UiFactory.COLOR_FOCUS, 1.5f, 16f));

        // Header with icon + name + pkg
        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);

        if (app.icon != null) {
            ImageView iv = new ImageView(this);
            iv.setImageDrawable(app.icon);
            LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(dp(40), dp(40));
            ilp.rightMargin = dp(12);
            header.addView(iv, ilp);
        }

        LinearLayout meta = new LinearLayout(this);
        meta.setOrientation(LinearLayout.VERTICAL);
        TextView tvName = new TextView(this);
        tvName.setText(app.label);
        tvName.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f);
        tvName.setTextColor(UiFactory.COLOR_TEXT_PRIMARY);
        tvName.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        meta.addView(tvName);

        TextView tvPkg = new TextView(this);
        String verStr = app.versionName.isEmpty() ? "" : ("  •  v" + app.versionName);
        tvPkg.setText(app.packageName + verStr);
        tvPkg.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f);
        tvPkg.setTextColor(UiFactory.COLOR_TEXT_SECONDARY);
        meta.addView(tvPkg);

        header.addView(meta);
        card.addView(header);

        View divider = new View(this);
        divider.setBackgroundColor(UiFactory.COLOR_BORDER);
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(1));
        dlp.topMargin = dp(14);
        dlp.bottomMargin = dp(12);
        card.addView(divider, dlp);

        final boolean pinned = repo.isPinned(app.packageName);
        List<TextView> buttons = new ArrayList<>();

        buttons.add(UiFactory.createModalButton(this, "Launch " + app.label, true, new Runnable() {
            @Override public void run() {
                closeModal();
                launchApp(app);
            }
        }));

        buttons.add(UiFactory.createModalButton(this,
                pinned ? "Unpin from Favorites" : "Pin to Favorites", false, new Runnable() {
            @Override public void run() {
                repo.togglePin(app.packageName);
                closeModal();
                reloadApps(true);
                flashFooter(pinned ? "Unpinned " + app.label : "Pinned " + app.label);
            }
        }));

        if (pinned) {
            buttons.add(UiFactory.createModalButton(this, "Move Left in Favorites", false, new Runnable() {
                @Override public void run() {
                    repo.movePinned(app.packageName, -1);
                    closeModal();
                    reloadApps(true);
                }
            }));
            buttons.add(UiFactory.createModalButton(this, "Move Right in Favorites", false, new Runnable() {
                @Override public void run() {
                    repo.movePinned(app.packageName, +1);
                    closeModal();
                    reloadApps(true);
                }
            }));
        }

        buttons.add(UiFactory.createModalButton(this, "App Info  (Force Stop / Cache / Permissions)", false, new Runnable() {
            @Override public void run() {
                closeModal();
                openAppInfo(app.packageName);
            }
        }));

        buttons.add(UiFactory.createModalButton(this, "Close", false, new Runnable() {
            @Override public void run() { closeModal(); }
        }));

        for (int i = 0; i < buttons.size(); i++) {
            LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            if (i > 0) blp.topMargin = dp(7);
            card.addView(buttons.get(i), blp);
        }

        FrameLayout.LayoutParams clp = new FrameLayout.LayoutParams(dp(420), FrameLayout.LayoutParams.WRAP_CONTENT);
        clp.gravity = Gravity.CENTER;
        modalOverlay.addView(card, clp);

        if (!buttons.isEmpty()) {
            buttons.get(0).requestFocus();
        }
    }

    private void showSystemInfoModal() {
        returnFocusView = getCurrentFocus();
        refreshTelemetry();
        TelemetryCollector.Snapshot s = lastTelemetry;

        if (mainPage != null) {
            mainPage.setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS);
        }
        modalOverlay.removeAllViews();
        modalOverlay.setVisibility(View.VISIBLE);

        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(24), dp(20), dp(24), dp(20));
        card.setBackground(UiFactory.roundedRect(this, Color.parseColor("#0F172A"), UiFactory.COLOR_FOCUS, 1.5f, 16f));

        TextView title = new TextView(this);
        title.setText("SYSTEM DIAGNOSTICS");
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f);
        title.setTextColor(UiFactory.COLOR_FOCUS);
        title.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        title.setLetterSpacing(0.1f);
        card.addView(title);

        View div = new View(this);
        div.setBackgroundColor(UiFactory.COLOR_BORDER);
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(1));
        dlp.topMargin = dp(10);
        dlp.bottomMargin = dp(12);
        card.addView(div, dlp);

        addDiagRow(card, "Device", s.manufacturer + " " + s.model + "  (" + s.abis + ")");
        addDiagRow(card, "Android OS", "Android " + s.androidVersion + " (API " + s.sdkInt + ")  •  Patch " + s.securityPatch);
        addDiagRow(card, "Build ID", s.buildId);
        addDiagRow(card, "Display", s.displayInfo);
        addDiagRow(card, "Network", s.netType + " (" + s.ifaceName + ")  •  IP " + s.ipAddress);
        addDiagRow(card, "Link / DNS", s.netDetail + "  •  DNS " + s.dnsList);
        addDiagRow(card, "ADB Target", s.adbEnabled ? ("adb connect " + s.ipAddress + ":5555  (ENABLED)") : "ADB Debugging Disabled");
        addDiagRow(card, "Memory", TelemetryCollector.fmtGb(s.ramUsedBytes) + " used / "
                + TelemetryCollector.fmtGb(s.ramTotalBytes) + " (" + s.ramUsedPct + "%)");
        addDiagRow(card, "Storage", TelemetryCollector.fmtGb(s.diskFreeBytes) + " free / "
                + TelemetryCollector.fmtGb(s.diskTotalBytes) + " (" + s.diskUsedPct + "% used)");
        addDiagRow(card, "Uptime", s.uptimeStr);

        LinearLayout btnRow = new LinearLayout(this);
        btnRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams brlp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        brlp.topMargin = dp(16);

        TextView btnClose = UiFactory.createModalButton(this, "Close", true, new Runnable() {
            @Override public void run() { closeModal(); }
        });
        TextView btnDev = UiFactory.createModalButton(this, "Device Info", false, new Runnable() {
            @Override public void run() {
                closeModal();
                openAction(Settings.ACTION_DEVICE_INFO_SETTINGS, "Device Info");
            }
        });
        TextView btnGtv = UiFactory.createModalButton(this, "Open Stock Google TV", false, new Runnable() {
            @Override public void run() {
                closeModal();
                openStockGoogleTv();
            }
        });

        LinearLayout.LayoutParams b1 = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        b1.rightMargin = dp(8);
        LinearLayout.LayoutParams b2 = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        b2.rightMargin = dp(8);
        LinearLayout.LayoutParams b3 = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1.4f);

        btnRow.addView(btnClose, b1);
        btnRow.addView(btnDev, b2);
        btnRow.addView(btnGtv, b3);
        card.addView(btnRow, brlp);

        FrameLayout.LayoutParams clp = new FrameLayout.LayoutParams(dp(590), FrameLayout.LayoutParams.WRAP_CONTENT);
        clp.gravity = Gravity.CENTER;
        modalOverlay.addView(card, clp);

        btnClose.requestFocus();
    }

    private void showRemoteKeysModal() {
        if (returnFocusView == null) {
            returnFocusView = getCurrentFocus();
        }
        recordingKeyMode = false;
        DeckKeyService.setCaptureListener(null);
        if (mainPage != null) {
            mainPage.setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS);
        }
        modalOverlay.removeAllViews();
        modalOverlay.setVisibility(View.VISIBLE);

        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(22), dp(18), dp(22), dp(18));
        card.setBackground(UiFactory.roundedRect(this, Color.parseColor("#0F172A"), UiFactory.COLOR_FOCUS, 1.5f, 16f));

        // Header row: title + global service status badge
        LinearLayout headerRow = new LinearLayout(this);
        headerRow.setOrientation(LinearLayout.HORIZONTAL);
        headerRow.setGravity(Gravity.CENTER_VERTICAL);

        TextView title = new TextView(this);
        title.setText("REMOTE BUTTON MAPPER");
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f);
        title.setTextColor(UiFactory.COLOR_FOCUS);
        title.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        title.setLetterSpacing(0.1f);
        headerRow.addView(title, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        boolean svcActive = DeckKeyService.isServiceActive();
        TextView svcBadge = new TextView(this);
        svcBadge.setText(svcActive ? "● GLOBAL SERVICE ACTIVE" : "○ LOCAL ONLY (ENABLE ACCESSIBILITY)");
        svcBadge.setTextSize(TypedValue.COMPLEX_UNIT_SP, 9.5f);
        svcBadge.setTextColor(svcActive ? UiFactory.COLOR_EMERALD : UiFactory.COLOR_AMBER);
        svcBadge.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        svcBadge.setPadding(dp(9), dp(4), dp(9), dp(4));
        svcBadge.setBackground(UiFactory.roundedRect(this,
                Color.parseColor("#111B2E"),
                svcActive ? UiFactory.COLOR_EMERALD : UiFactory.COLOR_AMBER, 1f, 12f));
        headerRow.addView(svcBadge);
        card.addView(headerRow);

        // Top controls row
        LinearLayout topBtns = new LinearLayout(this);
        topBtns.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams tblp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        tblp.topMargin = dp(12);

        TextView btnRecord = UiFactory.createModalButton(this, "+ Record Any Button", true, new Runnable() {
            @Override public void run() { showRecordKeyPrompt(); }
        });
        btnRecord.setGravity(Gravity.CENTER);

        TextView btnReset = UiFactory.createModalButton(this, "Reset Defaults", false, new Runnable() {
            @Override public void run() {
                buttonMapStore.resetDefaults();
                flashFooter("Remote mappings reset to defaults");
                showRemoteKeysModal();
            }
        });
        btnReset.setGravity(Gravity.CENTER);

        TextView btnClose = UiFactory.createModalButton(this, "Close", false, new Runnable() {
            @Override public void run() { closeModal(); }
        });
        btnClose.setGravity(Gravity.CENTER);

        LinearLayout.LayoutParams r1 = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1.5f);
        r1.rightMargin = dp(8);
        LinearLayout.LayoutParams r2 = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1.0f);
        r2.rightMargin = dp(8);
        LinearLayout.LayoutParams r3 = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 0.8f);

        topBtns.addView(btnRecord, r1);
        if (!svcActive) {
            TextView btnAcc = UiFactory.createModalButton(this, "Enable Global", false, new Runnable() {
                @Override public void run() {
                    closeModal();
                    openAction(Settings.ACTION_ACCESSIBILITY_SETTINGS, "Accessibility");
                }
            });
            btnAcc.setGravity(Gravity.CENTER);
            LinearLayout.LayoutParams rAcc = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1.1f);
            rAcc.rightMargin = dp(8);
            topBtns.addView(btnAcc, rAcc);
        }
        topBtns.addView(btnReset, r2);
        topBtns.addView(btnClose, r3);
        card.addView(topBtns, tblp);

        View div = new View(this);
        div.setBackgroundColor(UiFactory.COLOR_BORDER);
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(1));
        dlp.topMargin = dp(12);
        dlp.bottomMargin = dp(8);
        card.addView(div, dlp);

        // Scrollable mapped keys list
        ScrollView listScroll = new ScrollView(this);
        listScroll.setVerticalScrollBarEnabled(true);
        listScroll.setClipChildren(false);
        listScroll.setClipToPadding(false);
        LinearLayout listBox = new LinearLayout(this);
        listBox.setOrientation(LinearLayout.VERTICAL);
        listBox.setClipChildren(false);
        listBox.setClipToPadding(false);
        listBox.setPadding(dp(4), dp(4), dp(4), dp(4));

        List<ButtonMapStore.MappingEntry> entries = buttonMapStore.getAllMappings();
        if (entries.isEmpty()) {
            TextView empty = new TextView(this);
            empty.setText("No buttons mapped yet. Select '+ Record Any Button' to map any remote key.");
            empty.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
            empty.setTextColor(UiFactory.COLOR_TEXT_SECONDARY);
            empty.setPadding(dp(8), dp(18), dp(8), dp(18));
            listBox.addView(empty);
        } else {
            for (int i = 0; i < entries.size(); i++) {
                final ButtonMapStore.MappingEntry entry = entries.get(i);
                View row = createKeyMapRow(entry);
                LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
                if (i > 0) rowLp.topMargin = dp(6);
                listBox.addView(row, rowLp);
            }
        }

        listScroll.addView(listBox);
        card.addView(listScroll, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(268)));

        TextView hint = new TextView(this);
        hint.setText("Select any row to reassign or clear  •  Mappings apply immediately with no rebuild");
        hint.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f);
        hint.setTextColor(UiFactory.COLOR_TEXT_MUTED);
        LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        hlp.topMargin = dp(10);
        card.addView(hint, hlp);

        FrameLayout.LayoutParams clp = new FrameLayout.LayoutParams(dp(660), FrameLayout.LayoutParams.WRAP_CONTENT);
        clp.gravity = Gravity.CENTER;
        modalOverlay.addView(card, clp);

        btnRecord.requestFocus();
    }

    private View createKeyMapRow(final ButtonMapStore.MappingEntry entry) {
        final LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(14), dp(9), dp(14), dp(9));
        row.setFocusable(true);
        row.setFocusableInTouchMode(false);
        row.setClickable(true);

        final android.graphics.drawable.Drawable normalBg = UiFactory.roundedRect(
                this, Color.parseColor("#131D31"), UiFactory.COLOR_BORDER, 1f, 10f);
        final android.graphics.drawable.Drawable focusedBg = UiFactory.roundedRect(
                this, Color.parseColor("#134E6B"), UiFactory.COLOR_FOCUS, 2f, 10f);
        row.setBackground(normalBg);

        LinearLayout left = new LinearLayout(this);
        left.setOrientation(LinearLayout.VERTICAL);

        final TextView tvName = new TextView(this);
        tvName.setText(ButtonMapStore.friendlyKeyName(entry.keyCode));
        tvName.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        tvName.setTextColor(UiFactory.COLOR_TEXT_PRIMARY);
        tvName.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        tvName.setSingleLine(true);
        left.addView(tvName);

        TextView tvRaw = new TextView(this);
        tvRaw.setText(ButtonMapStore.rawKeyTag(entry.keyCode));
        tvRaw.setTextSize(TypedValue.COMPLEX_UNIT_SP, 9.5f);
        tvRaw.setTextColor(UiFactory.COLOR_TEXT_MUTED);
        tvRaw.setSingleLine(true);
        left.addView(tvRaw);

        row.addView(left, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        final TextView tvAction = new TextView(this);
        tvAction.setText("→  " + buttonMapStore.describeAction(entry.actionId, allApps));
        tvAction.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
        tvAction.setTextColor(UiFactory.COLOR_FOCUS);
        tvAction.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        tvAction.setSingleLine(true);
        tvAction.setPadding(dp(10), dp(4), dp(10), dp(4));
        tvAction.setBackground(UiFactory.roundedRect(this, Color.parseColor("#0B1322"), UiFactory.COLOR_BORDER, 1f, 8f));
        row.addView(tvAction);

        row.setOnFocusChangeListener(new View.OnFocusChangeListener() {
            @Override
            public void onFocusChange(View v, boolean hasFocus) {
                row.setBackground(hasFocus ? focusedBg : normalBg);
                tvAction.setTextColor(hasFocus ? Color.WHITE : UiFactory.COLOR_FOCUS);
            }
        });
        row.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showActionPickerModal(entry.keyCode);
            }
        });
        return row;
    }

    private void showRecordKeyPrompt() {
        recordingKeyMode = true;
        modalOverlay.removeAllViews();
        modalOverlay.setVisibility(View.VISIBLE);

        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setGravity(Gravity.CENTER_HORIZONTAL);
        card.setPadding(dp(28), dp(26), dp(28), dp(24));
        card.setBackground(UiFactory.roundedRect(this, Color.parseColor("#0F172A"), UiFactory.COLOR_FOCUS, 2f, 16f));

        TextView badge = new TextView(this);
        badge.setText("● LISTENING FOR REMOTE INPUT");
        badge.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f);
        badge.setTextColor(UiFactory.COLOR_EMERALD);
        badge.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        badge.setLetterSpacing(0.1f);
        card.addView(badge);

        TextView msg = new TextView(this);
        msg.setText("Press any shortcut button on your remote now");
        msg.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f);
        msg.setTextColor(UiFactory.COLOR_TEXT_PRIMARY);
        msg.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        msg.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        mlp.topMargin = dp(12);
        card.addView(msg, mlp);

        TextView sub = new TextView(this);
        sub.setText("Try Settings/Gear, YouTube, Netflix, Disney+, Paramount+, Live TV, Profile, Star, CH+, CH-, or any extra button.\nNavigation, Home, Back, Volume, and Power are protected.");
        sub.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f);
        sub.setTextColor(UiFactory.COLOR_TEXT_SECONDARY);
        sub.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        slp.topMargin = dp(10);
        card.addView(sub, slp);

        TextView btnCancel = UiFactory.createModalButton(this, "Cancel (or press Back)", false, new Runnable() {
            @Override public void run() {
                recordingKeyMode = false;
                DeckKeyService.setCaptureListener(null);
                showRemoteKeysModal();
            }
        });
        btnCancel.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams clpBtn = new LinearLayout.LayoutParams(dp(220), LinearLayout.LayoutParams.WRAP_CONTENT);
        clpBtn.topMargin = dp(20);
        card.addView(btnCancel, clpBtn);

        FrameLayout.LayoutParams clp = new FrameLayout.LayoutParams(dp(520), FrameLayout.LayoutParams.WRAP_CONTENT);
        clp.gravity = Gravity.CENTER;
        modalOverlay.addView(card, clp);
        btnCancel.requestFocus();

        DeckKeyService.setCaptureListener(new DeckKeyService.KeyCaptureListener() {
            @Override
            public void onKeyCaptured(int keyCode) {
                recordingKeyMode = false;
                showActionPickerModal(keyCode);
            }
        });
    }

    private void showActionPickerModal(final int keyCode) {
        recordingKeyMode = false;
        DeckKeyService.setCaptureListener(null);
        modalOverlay.removeAllViews();
        modalOverlay.setVisibility(View.VISIBLE);

        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(22), dp(18), dp(22), dp(18));
        card.setBackground(UiFactory.roundedRect(this, Color.parseColor("#0F172A"), UiFactory.COLOR_FOCUS, 1.5f, 16f));

        TextView title = new TextView(this);
        title.setText("ASSIGN ACTION:  " + ButtonMapStore.friendlyKeyName(keyCode));
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f);
        title.setTextColor(UiFactory.COLOR_FOCUS);
        title.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        title.setSingleLine(true);
        card.addView(title);

        TextView sub = new TextView(this);
        String current = buttonMapStore.getAction(keyCode);
        sub.setText(ButtonMapStore.rawKeyTag(keyCode)
                + "   •   Current: " + buttonMapStore.describeAction(current, allApps));
        sub.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f);
        sub.setTextColor(UiFactory.COLOR_TEXT_SECONDARY);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        slp.topMargin = dp(3);
        card.addView(sub, slp);

        View div = new View(this);
        div.setBackgroundColor(UiFactory.COLOR_BORDER);
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(1));
        dlp.topMargin = dp(10);
        dlp.bottomMargin = dp(10);
        card.addView(div, dlp);

        ScrollView optScroll = new ScrollView(this);
        optScroll.setVerticalScrollBarEnabled(true);
        optScroll.setClipChildren(false);
        optScroll.setClipToPadding(false);
        LinearLayout optList = new LinearLayout(this);
        optList.setOrientation(LinearLayout.VERTICAL);
        optList.setClipChildren(false);
        optList.setClipToPadding(false);
        optList.setPadding(dp(4), dp(4), dp(4), dp(4));

        View firstFocus = null;
        if (current != null) {
            TextView clearBtn = UiFactory.createModalButton(this, "✕  Clear / Disable This Button Mapping", false, new Runnable() {
                @Override public void run() {
                    buttonMapStore.removeMapping(keyCode);
                    flashFooter("Cleared " + ButtonMapStore.friendlyKeyName(keyCode));
                    showRemoteKeysModal();
                }
            });
            clearBtn.setTextColor(UiFactory.COLOR_CORAL);
            optList.addView(clearBtn, new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
            firstFocus = clearBtn;
        }

        List<ButtonMapStore.ActionOption> options = buttonMapStore.getAvailableActions(allApps);
        for (int i = 0; i < options.size(); i++) {
            final ButtonMapStore.ActionOption opt = options.get(i);
            boolean isCurrent = opt.id.equals(current);
            String prefix = isCurrent ? "✓  " : "";
            String tag = "   [" + opt.category + "]";
            TextView btn = UiFactory.createModalButton(this, prefix + opt.label + tag, isCurrent, new Runnable() {
                @Override public void run() {
                    buttonMapStore.setMapping(keyCode, opt.id);
                    flashFooter(ButtonMapStore.friendlyKeyName(keyCode) + " → " + opt.label);
                    showRemoteKeysModal();
                }
            });
            LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            blp.topMargin = dp(6);
            optList.addView(btn, blp);
            if (isCurrent) {
                firstFocus = btn;
            } else if (firstFocus == null) {
                firstFocus = btn;
            }
        }

        optScroll.addView(optList);
        card.addView(optScroll, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(290)));

        TextView btnBack = UiFactory.createModalButton(this, "Back to Remote Keys", false, new Runnable() {
            @Override public void run() { showRemoteKeysModal(); }
        });
        btnBack.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams backLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        backLp.topMargin = dp(10);
        card.addView(btnBack, backLp);

        FrameLayout.LayoutParams clp = new FrameLayout.LayoutParams(dp(540), FrameLayout.LayoutParams.WRAP_CONTENT);
        clp.gravity = Gravity.CENTER;
        modalOverlay.addView(card, clp);

        if (firstFocus != null) {
            firstFocus.requestFocus();
        } else {
            btnBack.requestFocus();
        }
    }

    private void showWebPortalModal() {
        if (returnFocusView == null) {
            returnFocusView = getCurrentFocus();
        }
        webPortalModalOpen = true;
        if (mainPage != null) {
            mainPage.setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS);
        }
        modalOverlay.removeAllViews();
        modalOverlay.setVisibility(View.VISIBLE);

        final WebPortalServer srv = WebPortalServer.get(this);
        final boolean running = srv.isRunning();
        TelemetryCollector.Snapshot snap = TelemetryCollector.collect(this);

        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(24), dp(20), dp(24), dp(20));
        card.setBackground(UiFactory.roundedRect(this, Color.parseColor("#0F172A"), UiFactory.COLOR_FOCUS, 1.5f, 16f));

        LinearLayout hdr = new LinearLayout(this);
        hdr.setOrientation(LinearLayout.HORIZONTAL);
        hdr.setGravity(Gravity.CENTER_VERTICAL);

        TextView title = new TextView(this);
        title.setText("DECKTV WEB PORTAL");
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f);
        title.setTextColor(UiFactory.COLOR_FOCUS);
        title.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        title.setLetterSpacing(0.1f);
        hdr.addView(title, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        TextView badge = new TextView(this);
        badge.setText(running ? ("● RUNNING ON :" + WebPortalServer.PORT) : "○ STOPPED");
        badge.setTextSize(TypedValue.COMPLEX_UNIT_SP, 9.5f);
        badge.setTextColor(running ? UiFactory.COLOR_EMERALD : UiFactory.COLOR_TEXT_MUTED);
        badge.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        badge.setPadding(dp(9), dp(4), dp(9), dp(4));
        badge.setBackground(UiFactory.roundedRect(this, Color.parseColor("#111B2E"),
                running ? UiFactory.COLOR_EMERALD : UiFactory.COLOR_BORDER, 1f, 12f));
        hdr.addView(badge);
        card.addView(hdr);

        View div = new View(this);
        div.setBackgroundColor(UiFactory.COLOR_BORDER);
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(1));
        dlp.topMargin = dp(10);
        dlp.bottomMargin = dp(12);
        card.addView(div, dlp);

        TextView primaryFocus;
        if (running) {
            LinearLayout infoRow = new LinearLayout(this);
            infoRow.setOrientation(LinearLayout.HORIZONTAL);

            LinearLayout urlBox = new LinearLayout(this);
            urlBox.setOrientation(LinearLayout.VERTICAL);
            urlBox.setPadding(dp(14), dp(12), dp(14), dp(12));
            urlBox.setBackground(UiFactory.roundedRect(this, Color.parseColor("#131E33"), UiFactory.COLOR_BORDER, 1f, 10f));

            TextView uLbl = new TextView(this);
            uLbl.setText("OPEN IN ANY BROWSER ON YOUR WI-FI");
            uLbl.setTextSize(TypedValue.COMPLEX_UNIT_SP, 9f);
            uLbl.setTextColor(UiFactory.COLOR_TEXT_MUTED);
            uLbl.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
            uLbl.setLetterSpacing(0.08f);
            urlBox.addView(uLbl);

            TextView uVal = new TextView(this);
            uVal.setText("http://" + snap.ipAddress + ":" + WebPortalServer.PORT);
            uVal.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16.5f);
            uVal.setTextColor(UiFactory.COLOR_TEXT_PRIMARY);
            uVal.setTypeface(Typeface.create("monospace", Typeface.BOLD));
            LinearLayout.LayoutParams uvlp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            uvlp.topMargin = dp(4);
            urlBox.addView(uVal, uvlp);

            LinearLayout.LayoutParams ubLp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1.55f);
            ubLp.rightMargin = dp(10);
            infoRow.addView(urlBox, ubLp);

            LinearLayout pinBox = new LinearLayout(this);
            pinBox.setOrientation(LinearLayout.VERTICAL);
            pinBox.setGravity(Gravity.CENTER_HORIZONTAL);
            pinBox.setPadding(dp(14), dp(12), dp(14), dp(12));
            pinBox.setBackground(UiFactory.roundedRect(this, Color.parseColor("#131E33"), UiFactory.COLOR_EMERALD, 1.2f, 10f));

            TextView pLbl = new TextView(this);
            pLbl.setText("SESSION PIN");
            pLbl.setTextSize(TypedValue.COMPLEX_UNIT_SP, 9f);
            pLbl.setTextColor(UiFactory.COLOR_EMERALD);
            pLbl.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
            pLbl.setLetterSpacing(0.1f);
            pinBox.addView(pLbl);

            String pin = srv.getSessionPin();
            StringBuilder spacedPin = new StringBuilder();
            for (int i = 0; i < pin.length(); i++) {
                if (i > 0) spacedPin.append(' ');
                spacedPin.append(pin.charAt(i));
            }
            TextView pVal = new TextView(this);
            pVal.setText(spacedPin.toString());
            pVal.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f);
            pVal.setTextColor(UiFactory.COLOR_EMERALD);
            pVal.setTypeface(Typeface.create("monospace", Typeface.BOLD));
            LinearLayout.LayoutParams pvlp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            pvlp.topMargin = dp(3);
            pinBox.addView(pVal, pvlp);

            infoRow.addView(pinBox, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 0.85f));
            card.addView(infoRow);

            TextView actLine = new TextView(this);
            actLine.setText("Status: " + srv.getLastActivity());
            actLine.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f);
            actLine.setTextColor(UiFactory.COLOR_TEXT_SECONDARY);
            LinearLayout.LayoutParams alLp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            alLp.topMargin = dp(10);
            alLp.bottomMargin = dp(14);
            card.addView(actLine, alLp);

            TextView btnStop = UiFactory.createModalButton(this, "Stop Web Portal", false, new Runnable() {
                @Override public void run() {
                    srv.stop();
                    updateWebPortalPill();
                    showWebPortalModal();
                }
            });
            btnStop.setTextColor(UiFactory.COLOR_CORAL);

            TextView btnNewPin = UiFactory.createModalButton(this, "Generate New Session PIN", false, new Runnable() {
                @Override public void run() {
                    srv.regeneratePin();
                    showWebPortalModal();
                }
            });

            TextView btnClose = UiFactory.createModalButton(this, "Close (Keep Running in Background)", true, new Runnable() {
                @Override public void run() { closeModal(); }
            });

            card.addView(btnClose);
            LinearLayout.LayoutParams spLp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            spLp.topMargin = dp(7);
            card.addView(btnNewPin, spLp);
            card.addView(btnStop, new LinearLayout.LayoutParams(spLp));

            if (DeckThemeStore.hasCustomWallpaper(this)) {
                TextView btnResetWp = UiFactory.createModalButton(this, "Reset Background to Default Gradient", false, new Runnable() {
                    @Override public void run() {
                        DeckThemeStore.clearWallpaper(MainActivity.this);
                        applyThemeFromStore(false);
                        flashFooter("Background reset to default gradient");
                        showWebPortalModal();
                    }
                });
                card.addView(btnResetWp, new LinearLayout.LayoutParams(spLp));
            }
            primaryFocus = btnClose;
        } else {
            TextView desc = new TextView(this);
            desc.setText("Start a local webpage right on your TV to upload custom background wallpapers, change accent colors, or sideload .apk files directly from any phone or PC browser on your Wi-Fi — no ADB or USB drive needed.\n\nProtected by a fresh random 4-digit Session PIN every time you turn it on.");
            desc.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
            desc.setTextColor(UiFactory.COLOR_TEXT_SECONDARY);
            LinearLayout.LayoutParams descLp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            descLp.bottomMargin = dp(16);
            card.addView(desc, descLp);

            TextView btnStart = UiFactory.createModalButton(this, "Start Web Portal  (Port " + WebPortalServer.PORT + ")", true, new Runnable() {
                @Override public void run() {
                    if (srv.start()) {
                        updateWebPortalPill();
                        showWebPortalModal();
                    } else {
                        Toast.makeText(MainActivity.this, "Could not start Web Portal", Toast.LENGTH_LONG).show();
                    }
                }
            });
            card.addView(btnStart);

            if (DeckThemeStore.hasCustomWallpaper(this)) {
                TextView btnResetWp = UiFactory.createModalButton(this, "Reset Background to Default Gradient", false, new Runnable() {
                    @Override public void run() {
                        DeckThemeStore.clearWallpaper(MainActivity.this);
                        applyThemeFromStore(false);
                        flashFooter("Background reset to default gradient");
                        showWebPortalModal();
                    }
                });
                LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
                rlp.topMargin = dp(7);
                card.addView(btnResetWp, rlp);
            }

            TextView btnClose = UiFactory.createModalButton(this, "Close", false, new Runnable() {
                @Override public void run() { closeModal(); }
            });
            LinearLayout.LayoutParams clpBtn = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            clpBtn.topMargin = dp(7);
            card.addView(btnClose, clpBtn);
            primaryFocus = btnStart;
        }

        FrameLayout.LayoutParams flp = new FrameLayout.LayoutParams(dp(590), FrameLayout.LayoutParams.WRAP_CONTENT);
        flp.gravity = Gravity.CENTER;
        modalOverlay.addView(card, flp);
        primaryFocus.requestFocus();
    }

    private void addDiagRow(LinearLayout parent, String key, String val) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        rlp.topMargin = dp(5);

        TextView k = new TextView(this);
        k.setText(key);
        k.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
        k.setTextColor(UiFactory.COLOR_TEXT_MUTED);
        k.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        row.addView(k, new LinearLayout.LayoutParams(dp(105), LinearLayout.LayoutParams.WRAP_CONTENT));

        TextView v = new TextView(this);
        v.setText(val);
        v.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
        v.setTextColor(UiFactory.COLOR_TEXT_PRIMARY);
        v.setSingleLine(true);
        v.setEllipsize(android.text.TextUtils.TruncateAt.END);
        row.addView(v, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        parent.addView(row, rlp);
    }

    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        if (recordingKeyMode) {
            if (keyCode == KeyEvent.KEYCODE_BACK) {
                recordingKeyMode = false;
                DeckKeyService.setCaptureListener(null);
                showRemoteKeysModal();
                return true;
            }
            if (!ButtonMapStore.isReservedKey(keyCode)) {
                recordingKeyMode = false;
                DeckKeyService.setCaptureListener(null);
                showActionPickerModal(keyCode);
                return true;
            }
            return super.onKeyDown(keyCode, event);
        }
        if (keyCode == KeyEvent.KEYCODE_BACK) {
            if (isModalOpen()) {
                closeModal();
                return true;
            }
            jumpToTopAndFocus();
            return true;
        }
        if (keyCode == KeyEvent.KEYCODE_MENU || keyCode == KeyEvent.KEYCODE_INFO) {
            if (isModalOpen()) {
                closeModal();
                return true;
            }
            View focused = getCurrentFocus();
            if (focused != null && focused.getTag() instanceof AppRepository.AppEntry) {
                showAppOptionsModal((AppRepository.AppEntry) focused.getTag(), focused);
                return true;
            }
            showSystemInfoModal();
            return true;
        }
        if (!isModalOpen() && !DeckKeyService.isServiceActive() && !ButtonMapStore.isReservedKey(keyCode)) {
            String act = buttonMapStore.getAction(keyCode);
            if (act != null && buttonMapStore.executeAction(this, act)) {
                return true;
            }
        }
        return super.onKeyDown(keyCode, event);
    }

    private int dp(float v) {
        return UiFactory.dp(this, v);
    }
}
