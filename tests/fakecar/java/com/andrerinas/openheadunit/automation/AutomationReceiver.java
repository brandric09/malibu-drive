package com.andrerinas.openheadunit.automation;

import android.content.*;

/** Test only: answers the state question the way Open Headunit 4.2.2 does. */
public final class AutomationReceiver extends BroadcastReceiver {
    @Override public void onReceive(Context c, Intent i) {
        if (isOrderedBroadcast()) setResultData("{\"action\":\"q\",\"connected\":" + test.nonda.fakecar.Main.connected + ",\"ok\":true}");
    }
}
