package com.decktv.launcher;

import android.app.Activity;
import android.os.Bundle;

public class NotificationPanelBridgeActivity extends Activity {
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        ButtonMapStore store = new ButtonMapStore(this);
        String action = store.getAction(ButtonMapStore.KEY_NOTIFICATION);
        if (action == null) {
            action = ButtonMapStore.ACT_SETTINGS;
        }
        store.executeAction(this, action);
        finish();
    }
}
