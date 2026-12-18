package com.decktv.launcher;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.AccessibilityServiceInfo;
import android.os.Handler;
import android.os.Looper;
import android.view.KeyEvent;
import android.view.accessibility.AccessibilityEvent;

public class DeckKeyService extends AccessibilityService {

    public interface KeyCaptureListener {
        void onKeyCaptured(int keyCode);
    }

    private static volatile boolean serviceConnected = false;
    private static volatile KeyCaptureListener captureListener = null;

    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private ButtonMapStore store;
    private int lastConsumedKeyCode = -1;

    public static boolean isServiceActive() {
        return serviceConnected;
    }

    public static void setCaptureListener(KeyCaptureListener listener) {
        captureListener = listener;
    }

    @Override
    public void onServiceConnected() {
        super.onServiceConnected();
        store = new ButtonMapStore(this);
        serviceConnected = true;

        AccessibilityServiceInfo info = getServiceInfo();
        if (info == null) info = new AccessibilityServiceInfo();
        info.eventTypes = AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED;
        info.feedbackType = AccessibilityServiceInfo.FEEDBACK_GENERIC;
        info.flags |= AccessibilityServiceInfo.FLAG_REQUEST_FILTER_KEY_EVENTS;
        info.notificationTimeout = 50;
        setServiceInfo(info);
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        // Not needed; we only filter key events
    }

    @Override
    public void onInterrupt() {
    }

    @Override
    public void onDestroy() {
        serviceConnected = false;
        super.onDestroy();
    }

    @Override
    protected boolean onKeyEvent(KeyEvent event) {
        if (event == null) return false;
        int code = event.getKeyCode();
        int action = event.getAction();

        // 1. Live recording mode inside DeckTV Remote Keys modal
        final KeyCaptureListener listener = captureListener;
        if (listener != null) {
            if (code == KeyEvent.KEYCODE_BACK) {
                return false; // let Back cancel recording
            }
            if (ButtonMapStore.isReservedKey(code)) {
                return false; // never capture navigation/volume/power
            }
            if (action == KeyEvent.ACTION_DOWN) {
                lastConsumedKeyCode = code;
                captureListener = null;
                mainHandler.post(new Runnable() {
                    @Override
                    public void run() {
                        listener.onKeyCaptured(code);
                    }
                });
                return true;
            }
            if (action == KeyEvent.ACTION_UP && code == lastConsumedKeyCode) {
                lastConsumedKeyCode = -1;
                return true;
            }
            return true;
        }

        // 2. Normal global remapping
        if (ButtonMapStore.isReservedKey(code)) {
            return false;
        }
        if (store == null) {
            store = new ButtonMapStore(this);
        }

        String mappedAction = store.getAction(code);
        if (mappedAction == null) {
            return false;
        }

        if (action == KeyEvent.ACTION_DOWN) {
            if (event.getRepeatCount() == 0) {
                lastConsumedKeyCode = code;
                store.executeAction(this, mappedAction);
            }
            return true;
        }

        if (action == KeyEvent.ACTION_UP && code == lastConsumedKeyCode) {
            lastConsumedKeyCode = -1;
            return true;
        }

        return true;
    }
}
