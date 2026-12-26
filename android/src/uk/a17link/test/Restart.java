package uk.a17link.test;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** Brings the link back after an update, which stops the app. */
public class Restart extends BroadcastReceiver {
    @Override public void onReceive(Context c, Intent i) {
        Results.log(c, "Updated to " + Update.version(c));
        try {
            c.startForegroundService(new Intent(c, LinkService.class));
        } catch (RuntimeException e) {
            Results.log(c, "Open the app to start the link again");
        }
    }
}
